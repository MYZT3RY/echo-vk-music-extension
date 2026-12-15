package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.ContinuationCallback.Companion.await
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Сетевой слой VK API.
 *
 * Все запросы проходят через [RateLimiter] (не более 3 запросов в секунду)
 * и содержат корректный `User-Agent`, версию API `5.131` и токен доступа.
 */
class VKApiService(
    private val auth: VKAuthManager,
    private val httpClient: OkHttpClient,
    private val rateLimiter: RateLimiter = RateLimiter(),
    private val retryDelay: suspend (Long) -> Unit = { delay(it) },
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
) {

    suspend fun getMyAudio(offset: Int, count: Int = 100): VKPage {
        val params = mutableMapOf<String, Any?>("count" to count, "offset" to offset)
        auth.userId.takeIf { it.isNotBlank() }?.let { params["owner_id"] = it }
        return callPage("audio.get", params)
    }

    suspend fun getPopular(offset: Int, count: Int = 100): VKPage =
        callPage("audio.getPopular", mapOf("count" to count, "offset" to offset))

    suspend fun getRecommendations(offset: Int, count: Int = 100): VKPage {
        val params = mutableMapOf<String, Any?>("count" to count, "offset" to offset)
        auth.userId.takeIf { it.isNotBlank() }?.let { params["user_id"] = it }
        return callPage("audio.getRecommendations", params)
    }

    suspend fun searchAudio(query: String, offset: Int, count: Int = 50): VKPage =
        callPage(
            "audio.search",
            mapOf(
                "q" to query,
                "count" to count,
                "offset" to offset,
                "sort" to 0,
                "autocomplete" to 1
            )
        )

    suspend fun searchPlaylists(query: String, offset: Int, count: Int = 50): VKPage =
        callPage(
            "audio.searchPlaylists",
            mapOf("q" to query, "count" to count, "offset" to offset)
        )

    suspend fun searchAlbums(query: String, offset: Int, count: Int = 50): VKPage =
        callPage(
            "audio.searchAlbums",
            mapOf("q" to query, "count" to count, "offset" to offset)
        )

    suspend fun getUserPlaylists(offset: Int, count: Int = 50): VKPage {
        val params = mutableMapOf<String, Any?>("count" to count, "offset" to offset)
        auth.userId.takeIf { it.isNotBlank() }?.let { params["owner_id"] = it }
        return callPage("audio.getPlaylists", params)
    }

    suspend fun getPlaylistTracks(
        ownerId: String,
        albumId: String,
        accessKey: String?,
        offset: Int,
        count: Int = 100
    ): VKPage {
        val params = mutableMapOf<String, Any?>(
            "owner_id" to ownerId,
            "album_id" to albumId,
            "count" to count,
            "offset" to offset
        )
        accessKey?.takeIf { it.isNotBlank() }?.let { params["access_key"] = it }
        return callPage("audio.get", params)
    }

    suspend fun getAudioById(
        ownerId: String,
        audioId: String,
        accessKey: String? = null
    ): JsonObject? {
        val requested = audioSpec(ownerId, audioId, accessKey) ?: return null
        val page = callPage("audio.getById", mapOf("audios" to requested))
        if (page.items.isEmpty()) return null
        return page.items.firstOrNull { item ->
            val itemOwner = item.long("owner_id")?.toString()
            val itemId = item.long("id")?.toString()
            (itemOwner == null || itemOwner == ownerId) &&
                (itemId == null || itemId == audioId)
        }
    }

    suspend fun searchArtists(query: String, offset: Int, count: Int = 50): VKPage =
        callPage(
            "audio.searchArtists",
            mapOf("q" to query, "count" to count, "offset" to offset)
        )

    suspend fun getArtistById(artistId: String): JsonObject? =
        call(
            "audio.getArtistById",
            mapOf("artist_id" to artistId, "extended" to 1)
        ) as? JsonObject

    suspend fun getAudiosByArtist(artistId: String, offset: Int, count: Int = 100): VKPage =
        callPage(
            "audio.getAudiosByArtist",
            mapOf("artist_id" to artistId, "count" to count, "offset" to offset)
        )

    suspend fun getAlbumsByArtist(artistId: String, offset: Int, count: Int = 50): VKPage =
        callPage(
            "audio.getAlbumsByArtist",
            mapOf("artist_id" to artistId, "count" to count, "offset" to offset)
        )

    suspend fun addAudio(ownerId: String, audioId: String) {
        call("audio.add", mapOf("audio_id" to audioId, "owner_id" to ownerId), post = true)
    }

    suspend fun deleteAudio(ownerId: String, audioId: String) {
        call("audio.delete", mapOf("audio_id" to audioId, "owner_id" to ownerId), post = true)
    }

    suspend fun getLyrics(
        lyricsId: String?,
        ownerId: String? = null,
        audioId: String? = null,
        accessKey: String? = null
    ): JsonElement? {
        val audioSpec = audioSpec(ownerId, audioId, accessKey)
        val attempts = buildList {
            if (audioSpec != null) add(mapOf<String, Any?>("audio_id" to audioSpec))
            if (!lyricsId.isNullOrBlank()) add(mapOf<String, Any?>("lyrics_id" to lyricsId))
        }
        if (attempts.isEmpty()) return null
        for (params in attempts) {
            tryLyrics(params)?.let { return it }
        }
        return null
    }

    private suspend fun tryLyrics(params: Map<String, Any?>): JsonElement? {
        for (post in listOf(false, true)) {
            try {
                val response = call("audio.getLyrics", params, post = post)
                if (VKParser.parseLyricsResponse(response) != null) return response
            } catch (error: ClientException) {
                throw error
            } catch (_: VKApiException) {
                // старый/новый формат или GET/POST: пробуем следующий вариант
            }
        }
        return null
    }

    private fun audioSpec(ownerId: String?, audioId: String?, accessKey: String?): String? {
        if (ownerId.isNullOrBlank() || audioId.isNullOrBlank()) return null
        return buildString {
            append(ownerId).append('_').append(audioId)
            accessKey?.takeIf { it.isNotBlank() }?.let { append('_').append(it) }
        }
    }

    suspend fun callPage(method: String, params: Map<String, Any?>): VKPage =
        call(method, params).asPage()

    suspend fun call(
        method: String,
        params: Map<String, Any?> = emptyMap(),
        post: Boolean = false
    ): JsonElement {
        auth.requireToken()
        var attempt = 0
        while (true) {
            rateLimiter.acquire()
            val root = execute(method, params, post)
            val error = root.objectOrNull("error")
            if (error != null) {
                val code = error.int("error_code") ?: 0
                if ((code == 6 || code == 9) && attempt < 2) {
                    attempt++
                    retryDelay(700L * attempt)
                    continue
                }
                handleError(error)
            }
            return root["response"] ?: throw VKApiException(-1, "VK не вернул поле response")
        }
    }

    private suspend fun execute(
        method: String,
        params: Map<String, Any?>,
        post: Boolean
    ): JsonObject {
        val allParams = linkedMapOf<String, Any?>(
            "access_token" to auth.token,
            "v" to VKConfig.API_VERSION,
            "lang" to VKConfig.LANG,
            "https" to 1
        )
        if (!post) allParams["extended"] = 1
        allParams.putAll(params)
        val request = if (post) {
            val form = FormBody.Builder()
                .apply {
                    allParams.forEach { (key, value) ->
                        if (value != null && value.toString().isNotBlank()) {
                            add(key, value.toString())
                        }
                    }
                }
                .build()
            Request.Builder()
                .url(VKConfig.API_BASE + method)
                .header("User-Agent", auth.userAgent)
                .header("Accept", "application/json")
                .apply {
                    if (auth.userAgent.contains("Mozilla")) {
                        header("Origin", "https://vk.com")
                        header("Referer", "https://vk.com/")
                    }
                }
                .post(form)
                .build()
        } else {
            val url = (VKConfig.API_BASE + method).toHttpUrl().newBuilder().apply {
                allParams.forEach { (key, value) ->
                    if (value != null && value.toString().isNotBlank()) {
                        addQueryParameter(key, value.toString())
                    }
                }
            }.build()
            Request.Builder()
                .url(url)
                .header("User-Agent", auth.userAgent)
                .header("Accept", "application/json")
                .apply {
                    if (auth.userAgent.contains("Mozilla")) {
                        header("Origin", "https://vk.com")
                        header("Referer", "https://vk.com/")
                    }
                }
                .get()
                .build()
        }

        val root = httpClient.newCall(request).await().use { response ->
            val body = response.body?.string().orEmpty()
            val parsed = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            if (parsed != null) return@use parsed
            if (!response.isSuccessful) {
                throw VKApiException(response.code, "HTTP ${response.code}: ${body.take(200)}")
            }
            throw VKApiException(-1, "Некорректный ответ VK: ${body.take(200)}")
        }
        return root
    }

    private fun handleError(error: JsonObject): Nothing {
        val code = error.int("error_code") ?: 0
        val message = error.string("error_msg") ?: "Ошибка VK API"
        when (code) {
            5 -> {
                val userId = auth.onUnauthorized()
                throw ClientException.Unauthorized(userId)
            }

            6 -> throw VKApiException(6, "Слишком много запросов к VK. Попробуйте чуть позже.")
            9 -> throw VKApiException(9, "VK ограничил частоту запросов (flood control). Попробуйте позже.")
            14 -> throw VKApiException(14, "VK требует капчу для этого запроса. Попробуйте позже.")
            3 -> throw VKApiException(
                3,
                "VK не поддерживает этот метод для текущего токена. " +
                    "Войдите через VK Android/Admin или используйте токен Kate Mobile.",
                error
            )
            15, 201 -> throw VKApiException(code, "Доступ запрещён: $message")
            else -> throw VKApiException(code, message, error)
        }
    }
}
