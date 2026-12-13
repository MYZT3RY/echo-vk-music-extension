package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Date
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.serialization.json.JsonObject

/** Возвращает true для HLS-потоков VK (`.m3u8`, в том числе с query-параметрами). */
internal fun String.isHlsStream(): Boolean = contains(".m3u8", ignoreCase = true)

/**
 * Преобразование JSON-ответов VK API в модели Echo.
 */
object VKParser {

    private val artistSplit = Regex("\\s*(?:,|&|;| feat\\.? | ft\\.? )\\s*", RegexOption.IGNORE_CASE)

    fun toTrack(item: JsonObject, inLibrary: Boolean = false): Track {
        val ownerId = item.long("owner_id") ?: 0L
        val audioId = item.long("id") ?: 0L
        val trackId = "${ownerId}_$audioId"
        val title = item.string("title")?.takeIf { it.isNotBlank() } ?: "Без названия"
        val artists = item.toArtists()
        val albumJson = item.objectOrNull("album")
        val coverUrl = albumJson?.preferredImageUrl() ?: item.preferredImageUrl()
        val cover = coverUrl?.toImageHolder()
        val album = albumJson?.toAlbumFromAudio(ownerId, cover, artists)
        val url = item.string("url").orEmpty()
        val accessKey = item.string("access_key")
        val lyricsId = item.string("lyrics_id")
        val extras = buildMap {
            put("owner_id", ownerId.toString())
            put("audio_id", audioId.toString())
            accessKey?.takeIf { it.isNotBlank() }?.let { put("access_key", it) }
            lyricsId?.takeIf { it.isNotBlank() }?.let { put("lyrics_id", it) }
            put("url", url)
            item.string("artist")?.let { put("artist", it) }
            item.string("track_code")?.let { put("track_code", it) }
            item.string("genre_id")?.let { put("genre_id", it) }
            albumJson?.let { albumObject ->
                albumObject.long("id")?.let { put("album_id", it.toString()) }
                put("album_owner_id", (albumObject.long("owner_id") ?: ownerId).toString())
                albumObject.string("access_key")?.let { put("album_access_key", it) }
            }
            if (inLibrary) put("in_library", "true")
        }
        val streamable = Streamable.server(
            id = "vk:$trackId",
            quality = 0,
            title = if (url.isHlsStream()) "HLS" else "MP3",
            extras = buildMap {
                put("owner_id", ownerId.toString())
                put("audio_id", audioId.toString())
                accessKey?.takeIf { it.isNotBlank() }?.let { put("access_key", it) }
                put("url", url)
            }
        )
        return Track(
            id = trackId,
            title = title,
            cover = cover,
            artists = artists,
            album = album,
            duration = item.long("duration")?.takeIf { it > 0 }?.times(1000),
            plays = item.long("plays"),
            releaseDate = item.long("date")?.takeIf { it > 0 }?.let { Date(it * 1000) },
            description = item.string("description")?.takeIf { it.isNotBlank() },
            isExplicit = item.boolean("is_explicit") ?: false,
            extras = extras,
            streamables = listOf(streamable),
            isRadioSupported = false,
            isFollowable = false,
            isSaveable = true,
            isLikeable = false,
            isHideable = false,
            isShareable = true
        )
    }

    private fun JsonObject.toArtists(): List<Artist> {
        val mainArtists = arrayOrNull("main_artists")
        if (!mainArtists.isNullOrEmpty()) {
            val parsed = mainArtists.mapNotNull { element ->
                val artist = element as? JsonObject ?: return@mapNotNull null
                val name = artist.string("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                toArtist(name, artist.string("id"))
            }
            if (parsed.isNotEmpty()) return parsed
        }
        val raw = string("artist")?.takeIf { it.isNotBlank() } ?: return emptyList()
        return raw.split(artistSplit).mapNotNull { name ->
            name.trim().takeIf { it.isNotEmpty() }?.let { toArtist(it) }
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
        val accessKey = item.string("access_key")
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
                accessKey?.takeIf { it.isNotBlank() }?.let { put("access_key", it) }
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
        val accessKey = item.string("access_key")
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
                accessKey?.takeIf { it.isNotBlank() }?.let { put("access_key", it) }
            },
            isRadioSupported = false,
            isFollowable = false,
            isSaveable = false,
            isLikeable = false,
            isHideable = false,
            isShareable = true
        )
    }

    fun toLyrics(track: Track, lyricsId: String): Lyrics = Lyrics(
        id = lyricsId,
        title = track.title,
        subtitle = track.artists.joinToString(", ") { it.name }.takeIf { it.isNotBlank() },
        extras = buildMap {
            track.extras["owner_id"]?.let { put("owner_id", it) }
            track.extras["audio_id"]?.let { put("audio_id", it) }
        }
    )
}
