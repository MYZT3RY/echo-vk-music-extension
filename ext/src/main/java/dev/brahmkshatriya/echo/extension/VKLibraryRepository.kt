package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Небольшой кеш медиатеки пользователя.
 *
 * Нужен для реализации [dev.brahmkshatriya.echo.common.clients.SaveClient]:
 * VK не отдаёт отдельный флаг «трек добавлен в мою музыку», поэтому
 * сохранённые треки запоминаются при загрузке медиатеки и обновляются
 * при вызове `audio.add` / `audio.delete`.
 */
class VKLibraryRepository(
    private val api: VKApiService,
    private val auth: VKAuthManager
) {
    private val savedIds = mutableSetOf<String>()
    private val cacheMutex = Mutex()
    private var cacheLoaded = false

    fun clear() {
        savedIds.clear()
        cacheLoaded = false
    }

    fun rememberTracks(tracks: List<Track>) {
        tracks.forEach { savedIds += it.id }
    }

    fun rememberPage(page: VKPage) {
        val ownerId = auth.userId
        page.items.forEach { item ->
            val itemOwner = item.long("owner_id")?.toString() ?: ownerId
            val audioId = item.long("id")?.toString() ?: return@forEach
            if (itemOwner.isNotBlank()) savedIds += "${itemOwner}_$audioId"
        }
    }

    fun markSaved(track: Track) {
        savedIds += track.id
    }

    fun markRemoved(track: Track) {
        savedIds -= track.id
    }

    suspend fun isSaved(track: Track): Boolean {
        if (track.extras["in_library"] == "true") return true
        if (track.id in savedIds) return true
        ensureCacheLoaded()
        return track.id in savedIds
    }

    /**
     * Один раз догружает медиатеку (до [MAX_PAGES] страниц), чтобы
     * проверки [isSaved] не делали запрос на каждый трек.
     */
    private suspend fun ensureCacheLoaded() {
        if (cacheLoaded) return
        cacheMutex.withLock {
            if (cacheLoaded) return
            var offset = 0
            repeat(MAX_PAGES) {
                val page = api.getMyAudio(offset, PAGE_SIZE)
                rememberPage(page)
                val hasMore = page.total?.let { offset + page.items.size < it }
                    ?: (page.items.size >= PAGE_SIZE)
                if (!hasMore || page.items.isEmpty()) {
                    cacheLoaded = true
                    return
                }
                offset += page.items.size
            }
            cacheLoaded = true
        }
    }

    suspend fun setSaved(track: Track, shouldSave: Boolean) {
        val ownerId = track.extras["owner_id"] ?: track.id.substringBefore('_')
        val audioId = track.extras["audio_id"] ?: track.id.substringAfterLast('_')
        if (ownerId.isBlank() || audioId.isBlank() || ownerId == track.id) {
            throw VKApiException(-2, "В треке нет идентификаторов VK, невозможно изменить медиатеку.")
        }
        if (shouldSave) {
            api.addAudio(ownerId, audioId)
            markSaved(track)
        } else {
            api.deleteAudio(ownerId, audioId)
            markRemoved(track)
        }
    }

    companion object {
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 30
    }
}
