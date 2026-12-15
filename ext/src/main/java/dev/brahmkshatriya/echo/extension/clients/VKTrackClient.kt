package dev.brahmkshatriya.echo.extension.clients

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Source.Companion.toSource
import dev.brahmkshatriya.echo.common.models.Streamable.SourceType
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.brahmkshatriya.echo.extension.VKApiException
import dev.brahmkshatriya.echo.extension.VKApiService
import dev.brahmkshatriya.echo.extension.VKAuthManager
import dev.brahmkshatriya.echo.extension.VKParser
import dev.brahmkshatriya.echo.extension.arrayOrNull
import dev.brahmkshatriya.echo.extension.isHlsStream
import dev.brahmkshatriya.echo.extension.string
import kotlinx.serialization.json.JsonObject

/**
 * Воспроизведение треков VK.
 *
 * VK отдаёт как прямые MP3-ссылки, так и HLS (`.m3u8`). Для обоих случаев
 * в заголовки запроса передаётся `User-Agent`, соответствующий токену,
 * а также (по настройке) `Referer`/`Origin` CDN.
 */
class VKTrackClient(
    private val api: VKApiService,
    private val auth: VKAuthManager,
    private val settings: () -> Settings
) {
    suspend fun loadTrack(track: Track, isDownload: Boolean): Track {
        auth.requireToken()
        if (settings().getBoolean("refresh_url") == false) return track
        return try {
            val fresh = resolve(track)
            val hasUrl = fresh.streamables.any { it.extras["url"].orEmpty().isNotBlank() } ||
                fresh.extras["url"].orEmpty().isNotBlank()
            fresh.copy(
                isPlayable = if (hasUrl) {
                    Track.Playable.Yes
                } else {
                    Track.Playable.No("VK не вернул ссылку на аудио: трек изъят правообладателем или недоступен.")
                }
            )
        } catch (error: ClientException) {
            throw error
        } catch (error: Exception) {
            val originalUrl = track.streamables
                .firstOrNull { it.extras["url"].orEmpty().isNotBlank() }
                ?.extras?.get("url")
                ?: track.extras["url"]?.takeIf { it.isNotBlank() }
            if (!originalUrl.isNullOrBlank()) {
                track.copy(isPlayable = Track.Playable.Yes)
            } else {
                track.copy(
                    isPlayable = Track.Playable.No(
                        error.message ?: "Трек недоступен для воспроизведения."
                    )
                )
            }
        }
    }

    suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media {
        auth.requireToken()
        var url = streamable.extras["url"].orEmpty()
        if (url.isBlank()) {
            url = resolveUrl(streamable)
        }
        if (url.isBlank()) {
            throw VKApiException(
                201,
                "Поток недоступен: трек изъят правообладателем или доступ к нему запрещён."
            )
        }
        val headers = buildMap {
            put("User-Agent", auth.userAgent)
            if (settings().getBoolean("send_referer") != false) {
                put("Referer", "https://vk.com/")
                put("Origin", "https://vk.com")
            }
        }
        val type = if (url.isHlsStream()) SourceType.HLS else SourceType.Progressive
        val source = url.toSource(headers = headers, type = type).copy(
            quality = streamable.quality,
            title = streamable.title
        )
        return Streamable.Media.Server(listOf(source), merged = false)
    }

    fun loadFeed(track: Track): Feed<Shelf>? = null

    private suspend fun resolve(track: Track): Track {
        val ownerId = track.extras["owner_id"] ?: track.id.substringBefore('_')
        val audioId = track.extras["audio_id"] ?: track.id.substringAfterLast('_')
        val accessKey = track.extras["access_key"]?.takeIf { it.isNotBlank() }
        if (ownerId.isBlank() || audioId.isBlank() || ownerId == "0" || audioId == "0") {
            throw VKApiException(-2, "В треке нет корректных идентификаторов VK.")
        }
        val item = api.getAudioById(ownerId, audioId, accessKey)
            ?: throw VKApiException(201, "Трек не найден или доступ к нему запрещён.")
        val parsed = VKParser.toTrack(item)
        val streamables = parsed.streamables.takeIf { list ->
            list.any { it.extras["url"].orEmpty().isNotBlank() }
        } ?: track.streamables
        return parsed.copy(
            id = track.id,
            extras = track.extras + parsed.extras,
            streamables = streamables,
            isPlayable = Track.Playable.Yes
        )
    }

    private suspend fun resolveUrl(streamable: Streamable): String {
        val ownerId = streamable.extras["owner_id"]
            ?: streamable.id.substringAfter(':').substringBefore('_')
        val audioId = streamable.extras["audio_id"] ?: streamable.id.substringAfterLast('_')
        val accessKey = streamable.extras["access_key"]?.takeIf { it.isNotBlank() }
        val item = api.getAudioById(ownerId, audioId, accessKey)
            ?: throw VKApiException(201, "Аудио недоступно: трек изъят правообладателем.")
        val streamType = streamable.extras["stream_type"]?.takeIf { it.isNotBlank() }
        return item.stringUrl(streamType)
    }

    private fun JsonObject.stringUrl(preferredType: String? = null): String {
        if (!preferredType.isNullOrBlank()) {
            val streams = arrayOrNull("audio_streams").orEmpty()
            for (element in streams) {
                val stream = element as? JsonObject ?: continue
                if (stream.string("type") == preferredType) {
                    stream.string("url")?.takeIf { it.isNotBlank() }?.let { return it }
                    stream.string("fallback_url")?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        }
        return string("url").orEmpty()
    }
}
