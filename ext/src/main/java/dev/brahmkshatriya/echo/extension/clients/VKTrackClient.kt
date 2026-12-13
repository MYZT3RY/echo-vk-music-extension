package dev.brahmkshatriya.echo.extension.clients

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Media.Companion.toServerMedia
import dev.brahmkshatriya.echo.common.models.Streamable.SourceType
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.brahmkshatriya.echo.extension.VKApiException
import dev.brahmkshatriya.echo.extension.VKApiService
import dev.brahmkshatriya.echo.extension.VKAuthManager
import dev.brahmkshatriya.echo.extension.VKParser
import dev.brahmkshatriya.echo.extension.isHlsStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
            val hasUrl = fresh.extras["url"].orEmpty().isNotBlank()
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
            track.copy(
                isPlayable = Track.Playable.No(
                    error.message ?: "Трек недоступен для воспроизведения."
                )
            )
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
        return url.toServerMedia(headers = headers, type = type)
    }

    fun loadFeed(track: Track): Feed<Shelf>? = null

    private suspend fun resolve(track: Track): Track {
        val ownerId = track.extras["owner_id"] ?: track.id.substringBefore('_')
        val audioId = track.extras["audio_id"] ?: track.id.substringAfterLast('_')
        val item = api.getAudioById(ownerId, audioId)
            ?: throw VKApiException(201, "Трек не найден или доступ к нему запрещён.")
        val parsed = VKParser.toTrack(item)
        return parsed.copy(
            id = track.id,
            extras = track.extras + parsed.extras,
            isPlayable = Track.Playable.Yes
        )
    }

    private suspend fun resolveUrl(streamable: Streamable): String {
        val ownerId = streamable.extras["owner_id"] ?: streamable.id.substringAfter(':').substringBefore('_')
        val audioId = streamable.extras["audio_id"] ?: streamable.id.substringAfterLast('_')
        val item = api.getAudioById(ownerId, audioId)
            ?: throw VKApiException(201, "Аудио недоступно: трек изъят правообладателем.")
        return item.stringUrl()
    }

    private fun JsonObject.stringUrl(): String =
        (this["url"] as? JsonPrimitive)?.content.orEmpty()
}
