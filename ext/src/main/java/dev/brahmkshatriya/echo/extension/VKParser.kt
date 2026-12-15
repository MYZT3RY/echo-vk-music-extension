package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Date
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

/** Возвращает true для HLS-потоков VK (`.m3u8`, в том числе с query-параметрами). */
internal fun String.isHlsStream(): Boolean = contains(".m3u8", ignoreCase = true)

/**
 * Преобразование JSON-ответов VK API в модели Echo.
 */
object VKParser {

    private val artistSplit =
        Regex("\\s*(?:,|&|;| feat\\.? | ft\\.? )\\s*", RegexOption.IGNORE_CASE)

    private data class AudioStream(val type: String, val url: String)

    private data class AudioQuality(val bitrate: Int?, val label: String?)

    fun toTrack(item: JsonObject, inLibrary: Boolean = false): Track {
        val albumJson = item.objectOrNull("album")
        val ownerId = item.long("owner_id") ?: albumJson?.long("owner_id") ?: 0L
        val audioId = item.long("id") ?: 0L
        val trackId = "${ownerId}_$audioId"
        val title = item.string("title")?.takeIf { it.isNotBlank() } ?: "Без названия"
        val artists = item.toArtists()
        val coverUrl = albumJson?.preferredImageUrl() ?: item.preferredImageUrl()
        val cover = coverUrl?.toImageHolder()
        val album = albumJson?.toAlbumFromAudio(ownerId, cover, artists)
        val url = item.string("url").orEmpty()
        val accessKey = item.string("access_key")?.takeIf { it.isNotBlank() }
        val lyricsId = item.string("lyrics_id")?.takeIf { it.isNotBlank() }
        val hasLyrics = item.boolean("has_lyrics")
        val isHq = item.boolean("is_hq")
        val bitrate = item.int("bitrate") ?: item.int("bitrate_kbps") ?: item.int("bit_rate")
        val streams = item.audioStreams()
        val quality = resolveQuality(url, streams, isHq, bitrate)
        val streamables = buildStreamables(
            trackId = trackId,
            ownerId = ownerId,
            audioId = audioId,
            accessKey = accessKey,
            url = url,
            streams = streams,
            quality = quality
        )
        val extras = buildMap {
            put("owner_id", ownerId.toString())
            put("audio_id", audioId.toString())
            accessKey?.let { put("access_key", it) }
            lyricsId?.let { put("lyrics_id", it) }
            hasLyrics?.let { put("has_lyrics", it.toString()) }
            isHq?.let { put("is_hq", it.toString()) }
            quality.bitrate?.let { put("bitrate", it.toString()) }
            quality.label?.let { put("quality", it) }
            put("url", url)
            item.string("artist")?.let { put("artist", it) }
            item.string("subtitle")?.let { put("subtitle", it) }
            item.string("track_code")?.let { put("track_code", it) }
            item.string("genre_id")?.let { put("genre_id", it) }
            albumJson?.let { albumObject ->
                albumObject.long("id")?.let { put("album_id", it.toString()) }
                put("album_owner_id", (albumObject.long("owner_id") ?: ownerId).toString())
                albumObject.string("access_key")?.let { put("album_access_key", it) }
            }
            if (inLibrary) put("in_library", "true")
        }
        val duration = item.long("duration")?.takeIf { it > 0 }?.times(1000)
        return Track(
            id = trackId,
            title = title,
            cover = cover,
            artists = artists,
            album = album,
            duration = duration,
            plays = item.long("plays"),
            releaseDate = item.long("date")?.takeIf { it > 0 }?.let { Date(it * 1000) },
            description = item.string("description")?.takeIf { it.isNotBlank() },
            subtitle = trackSubtitle(duration, artists, quality.label),
            isExplicit = item.boolean("is_explicit") ?: false,
            extras = extras,
            streamables = streamables,
            isRadioSupported = false,
            isFollowable = false,
            isSaveable = true,
            isLikeable = false,
            isHideable = false,
            isShareable = true
        )
    }

    private fun JsonObject.audioStreams(): List<AudioStream> =
        arrayOrNull("audio_streams").orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val type = obj.string("type")?.takeIf { it.isNotBlank() } ?: "unknown"
            val url = obj.string("url")?.takeIf { it.isNotBlank() }
                ?: obj.string("fallback_url")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            AudioStream(type, url)
        }.distinctBy { it.type to it.url }

    private fun resolveQuality(
        url: String,
        streams: List<AudioStream>,
        isHq: Boolean?,
        explicitBitrate: Int?
    ): AudioQuality {
        if (explicitBitrate != null && explicitBitrate > 0) {
            return AudioQuality(explicitBitrate, "$explicitBitrate kbps")
        }
        val types = streams.map { it.type }.toSet()
        val bitrate = when {
            "flac" in types -> 1000
            isHq == true -> 320
            "aac" in types -> 256
            "aac_low" in types -> 128
            isHq == false -> 128
            "mp3" in types -> 320
            else -> null
        }
        val label = when {
            bitrate == 1000 -> "FLAC"
            bitrate != null -> "$bitrate kbps"
            url.isHlsStream() -> "HLS"
            url.isNotBlank() -> "MP3"
            else -> null
        }
        return AudioQuality(bitrate, label)
    }

    private fun streamQuality(type: String, quality: AudioQuality): Int = when (type) {
        "flac" -> 1000
        "mp3" -> 320
        "aac" -> 256
        "aac_low" -> 128
        "hls_ts", "hls_range" -> quality.bitrate?.takeIf { it in 1..999 } ?: 0
        "dash" -> quality.bitrate?.takeIf { it in 1..999 } ?: 0
        else -> 0
    }

    private fun streamTitle(type: String, quality: AudioQuality): String {
        val numericBitrate = quality.label?.takeIf { it.endsWith(" kbps", ignoreCase = true) }
        return when (type) {
            "flac" -> "FLAC"
            "mp3" -> listOfNotNull("MP3", numericBitrate ?: "320 kbps").joinToString(" ")
            "aac" -> listOfNotNull("AAC", numericBitrate ?: "256 kbps").joinToString(" ")
            "aac_low" -> "AAC 128 kbps"
            "hls_ts", "hls_range" -> listOfNotNull("HLS", numericBitrate).joinToString(" ")
            "dash" -> listOfNotNull("DASH", numericBitrate).joinToString(" ")
            else -> listOfNotNull(type.uppercase(Locale.ROOT), numericBitrate).joinToString(" ")
        }
    }

    private fun buildStreamables(
        trackId: String,
        ownerId: Long,
        audioId: Long,
        accessKey: String?,
        url: String,
        streams: List<AudioStream>,
        quality: AudioQuality
    ): List<Streamable> {
        val result = mutableListOf<Streamable>()
        streams.forEach { stream ->
            result += Streamable.server(
                id = "vk:$trackId:${stream.type}:${stream.url.hashCode()}",
                quality = streamQuality(stream.type, quality),
                title = streamTitle(stream.type, quality),
                extras = streamExtras(ownerId, audioId, accessKey, stream.url, stream.type)
            )
        }
        if (url.isNotBlank() && result.none { it.extras["url"] == url }) {
            val type = if (url.isHlsStream()) "hls" else "direct"
            result += Streamable.server(
                id = "vk:$trackId:$type",
                quality = quality.bitrate ?: 0,
                title = quality.label ?: if (url.isHlsStream()) "HLS" else "MP3",
                extras = streamExtras(ownerId, audioId, accessKey, url, type)
            )
        }
        if (result.isEmpty()) {
            result += Streamable.server(
                id = "vk:$trackId",
                quality = quality.bitrate ?: 0,
                title = quality.label ?: if (url.isHlsStream()) "HLS" else "MP3",
                extras = streamExtras(ownerId, audioId, accessKey, url, "direct")
            )
        }
        return result.sortedByDescending { it.quality }
    }

    private fun streamExtras(
        ownerId: Long,
        audioId: Long,
        accessKey: String?,
        url: String,
        type: String
    ): Map<String, String> = buildMap {
        put("owner_id", ownerId.toString())
        put("audio_id", audioId.toString())
        accessKey?.takeIf { it.isNotBlank() }?.let { put("access_key", it) }
        put("url", url)
        put("stream_type", type)
    }

    private fun trackSubtitle(
        duration: Long?,
        artists: List<Artist>,
        qualityLabel: String?
    ): String? = listOfNotNull(
        duration?.takeIf { it > 0 }?.let(::formatDuration),
        artists.joinToString(", ") { it.name }.takeIf { it.isNotBlank() },
        qualityLabel?.takeIf { it.isNotBlank() }
    ).joinToString(" • ").takeIf { it.isNotBlank() }

    private fun formatDuration(milliseconds: Long): String {
        val seconds = milliseconds / 1000
        val minutes = seconds / 60
        val hours = minutes / 60
        return buildString {
            if (hours > 0) append(String.format(Locale.getDefault(), "%02d:", hours))
            append(String.format(Locale.getDefault(), "%02d:%02d", minutes % 60, seconds % 60))
        }
    }

    private fun JsonObject.toArtists(): List<Artist> {
        val mainArtists = arrayOrNull("main_artists")
        if (!mainArtists.isNullOrEmpty()) {
            val parsed = mainArtists.mapNotNull { element ->
                val artist = element as? JsonObject ?: return@mapNotNull null
                val name = artist.string("name")?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                toArtist(artist, fallbackName = name)
            }
            if (parsed.isNotEmpty()) return parsed
        }
        val raw = string("artist")?.takeIf { it.isNotBlank() } ?: return emptyList()
        return raw.split(artistSplit).mapNotNull { name ->
            name.trim().takeIf { it.isNotEmpty() }?.let { toArtist(name) }
        }
    }

    private fun toArtist(name: String, id: String? = null) = Artist(
        id = id?.takeIf { it.isNotBlank() } ?: name.trim().lowercase(),
        name = name.trim(),
        isRadioSupported = false,
        isFollowable = false,
        isSaveable = false,
        isLikeable = false,
        isHideable = false,
        isShareable = false
    )

    private fun toArtist(item: JsonObject, fallbackName: String? = null): Artist {
        val name = item.string("name")?.takeIf { it.isNotBlank() }
            ?: item.string("title")?.takeIf { it.isNotBlank() }
            ?: item.string("artist")?.takeIf { it.isNotBlank() }
            ?: fallbackName
            ?: "Исполнитель"
        val id = item.string("id")?.takeIf { it.isNotBlank() }
            ?: item.string("domain")?.takeIf { it.isNotBlank() }
            ?: name.trim().lowercase()
        val domain = item.string("domain")?.takeIf { it.isNotBlank() }
        val genres = item.arrayOrNull("genres")
            ?.mapNotNull { (it as? JsonObject)?.string("name")?.takeIf { value -> value.isNotBlank() } }
            .orEmpty()
        val extras = buildMap {
            domain?.let { put("domain", it) }
            if (genres.isNotEmpty()) put("genres", genres.joinToString(", "))
            item.boolean("is_followed")?.let { put("is_followed", it.toString()) }
            item.boolean("can_follow")?.let { put("can_follow", it.toString()) }
        }
        return Artist(
            id = id,
            name = name,
            cover = item.artistPhotoUrl()?.toImageHolder(),
            bio = item.string("description")?.takeIf { it.isNotBlank() }
                ?: item.string("bio")?.takeIf { it.isNotBlank() },
            subtitle = item.string("subtitle")?.takeIf { it.isNotBlank() }
                ?: domain?.takeIf { value ->
                    value != id && !value.all(Char::isDigit)
                }?.let { "@$it" },
            extras = extras,
            isRadioSupported = false,
            isFollowable = false,
            isSaveable = false,
            isLikeable = false,
            isHideable = false,
            isShareable = false
        )
    }

    fun toArtist(item: JsonObject): Artist = toArtist(item, fallbackName = null)

    private fun JsonObject.artistPhotoUrl(): String? {
        fun parseArray(array: JsonArray?): String? = array?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val url = obj.string("url")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val width = obj.long("width") ?: 0L
            val height = obj.long("height") ?: 0L
            val score = if (width > 0 && height > 0) width * height else 1L
            score to url
        }?.maxByOrNull { it.first }?.second

        parseArray(arrayOrNull("photo"))?.let { return it }
        val photos = arrayOrNull("photos")
        if (photos != null) {
            for (element in photos) {
                val obj = element as? JsonObject ?: continue
                parseArray(obj.arrayOrNull("photo"))?.let { return it }
            }
        }
        return preferredImageUrl()
    }

    private fun JsonObject.toAlbumFromAudio(
        itemOwnerId: Long,
        cover: dev.brahmkshatriya.echo.common.models.ImageHolder?,
        artists: List<Artist>
    ): Album? {
        val albumId = long("id")?.takeIf { it > 0 } ?: return null
        val ownerId = long("owner_id") ?: itemOwnerId
        return Album(
            id = "${ownerId}_$albumId",
            title = string("title")?.takeIf { it.isNotBlank() } ?: "Без альбома",
            cover = cover,
            artists = artists,
            trackCount = long("count"),
            description = string("description")?.takeIf { it.isNotBlank() },
            extras = buildMap {
                put("owner_id", ownerId.toString())
                put("album_id", albumId.toString())
                string("access_key")?.takeIf { it.isNotBlank() }?.let { put("access_key", it) }
            },
            isRadioSupported = false,
            isFollowable = false,
            isSaveable = false,
            isLikeable = false,
            isHideable = false,
            isShareable = true
        )
    }

    fun toPlaylist(item: JsonObject, currentUserId: String?): Playlist {
        val ownerId = item.long("owner_id") ?: 0L
        val playlistId = item.long("id") ?: 0L
        val accessKey = item.string("access_key")?.takeIf { it.isNotBlank() }
        val trackCount = item.long("count")
        val followers = item.long("followers")
        val subtitle = buildString {
            if (trackCount != null) append("$trackCount треков")
            if (followers != null) {
                if (isNotEmpty()) append(" • ")
                append("$followers подписчиков")
            }
        }.takeIf { it.isNotBlank() }
        return Playlist(
            id = "${ownerId}_$playlistId",
            title = item.string("title")?.takeIf { it.isNotBlank() } ?: "Плейлист",
            isEditable = currentUserId != null && ownerId.toString() == currentUserId,
            isPrivate = false,
            cover = item.preferredImageUrl()?.toImageHolder(),
            authors = emptyList(),
            trackCount = trackCount,
            creationDate = item.long("create_time")?.takeIf { it > 0 }?.let { Date(it * 1000) },
            description = item.string("description")?.takeIf { it.isNotBlank() },
            subtitle = subtitle,
            extras = buildMap {
                put("owner_id", ownerId.toString())
                put("playlist_id", playlistId.toString())
                accessKey?.let { put("access_key", it) }
            },
            isRadioSupported = false,
            isFollowable = false,
            isSaveable = false,
            isLikeable = false,
            isHideable = false,
            isShareable = true
        )
    }

    fun toAlbum(item: JsonObject): Album {
        val ownerId = item.long("owner_id") ?: 0L
        val albumId = item.long("id") ?: 0L
        val accessKey = item.string("access_key")?.takeIf { it.isNotBlank() }
        return Album(
            id = "${ownerId}_$albumId",
            title = item.string("title")?.takeIf { it.isNotBlank() } ?: "Альбом",
            cover = item.preferredImageUrl()?.toImageHolder(),
            artists = item.toArtists(),
            trackCount = item.long("count"),
            releaseDate = item.long("year")?.takeIf { it > 0 }?.let { Date(it.toInt()) },
            description = item.string("description")?.takeIf { it.isNotBlank() },
            isExplicit = item.boolean("is_explicit") ?: false,
            extras = buildMap {
                put("owner_id", ownerId.toString())
                put("album_id", albumId.toString())
                accessKey?.let { put("access_key", it) }
            },
            isRadioSupported = false,
            isFollowable = false,
            isSaveable = false,
            isLikeable = false,
            isHideable = false,
            isShareable = true
        )
    }

    fun toLyrics(track: Track, lyricsId: String? = null): Lyrics {
        val ownerId = track.extras["owner_id"]
        val audioId = track.extras["audio_id"]
        val fallbackId = if (!ownerId.isNullOrBlank() && !audioId.isNullOrBlank()) {
            "${ownerId}_$audioId"
        } else null
        return Lyrics(
            id = lyricsId?.takeIf { it.isNotBlank() } ?: fallbackId ?: track.id,
            title = track.title,
            subtitle = track.artists.joinToString(", ") { it.name }.takeIf { it.isNotBlank() },
            extras = buildMap {
                ownerId?.let { put("owner_id", it) }
                audioId?.let { put("audio_id", it) }
                lyricsId?.takeIf { it.isNotBlank() }?.let { put("lyrics_id", it) }
                track.extras["access_key"]?.let { put("access_key", it) }
                track.extras["has_lyrics"]?.let { put("has_lyrics", it) }
            }
        )
    }

    /**
     * Разбирает ответ `audio.getLyrics` в старом и новом формате VK:
     * - `text` строкой;
     * - `lyrics.text` строкой или массивом строк;
     * - `lyrics.timestamps` с `begin`/`end` в миллисекундах.
     */
    fun parseLyricsResponse(response: JsonElement?): Lyrics.Lyric? {
        val root = response as? JsonObject ?: return null
        val lyricsObj = root.objectOrNull("lyrics")
        val text = parseLyricsText(root["text"])
            ?: parseLyricsText(lyricsObj?.get("text"))
            ?: parseLyricsText(root["lyrics"])
        if (!text.isNullOrBlank()) return Lyrics.Simple(text)

        val timestamps = lyricsObj?.arrayOrNull("timestamps") ?: return null
        if (timestamps.isEmpty()) return null
        val items = timestamps.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val line = obj.string("line")
                ?: if (obj.boolean("interlude") == true) "" else return@mapNotNull null
            val begin = obj.long("begin") ?: obj.double("begin")?.toLong() ?: 0L
            val end = obj.long("end") ?: obj.double("end")?.toLong() ?: begin
            Lyrics.Item(line, begin, maxOf(begin, end))
        }
        return items.takeIf { it.isNotEmpty() }?.let { Lyrics.Timed(it) }
    }

    private fun parseLyricsText(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotBlank() }
        is JsonArray -> element.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull
                is JsonObject -> item.string("line") ?: item.string("text")
                else -> null
            }
        }.joinToString("\n").takeIf { it.isNotBlank() }

        else -> null
    }
}
