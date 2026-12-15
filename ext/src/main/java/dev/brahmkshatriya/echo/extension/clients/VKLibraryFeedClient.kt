package dev.brahmkshatriya.echo.extension.clients

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.Page
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.extension.VKApiService
import dev.brahmkshatriya.echo.extension.VKAuthManager
import dev.brahmkshatriya.echo.extension.VKLibraryRepository
import dev.brahmkshatriya.echo.extension.VKParser

/**
 * Медиатека пользователя: «Мои треки» и «Мои плейлисты».
 */
class VKLibraryFeedClient(
    private val api: VKApiService,
    private val auth: VKAuthManager,
    private val repository: VKLibraryRepository
) {
    suspend fun loadLibraryFeed(): Feed<Shelf> {
        auth.requireToken()
        return Feed(emptyList()) {
            val shelves = mutableListOf<Shelf>()
            playlistsShelf()?.let { shelves += it }
            tracksShelf()?.let { shelves += it }
            Feed.Data(
                pagedData = PagedData.Single { shelves },
                buttons = Feed.Buttons(showSearch = false, showSort = false, showPlayAndShuffle = true)
            )
        }
    }

    private suspend fun tracksShelf(): Shelf.Lists.Tracks? {
        val page = safe { api.getMyAudio(0, PAGE_SIZE) } ?: return null
        if (page.items.isEmpty()) return null
        repository.rememberPage(page)
        val tracks = page.items.map { VKParser.toTrack(it, inLibrary = true) }
        val preview = tracks.take(PREVIEW_SIZE)
        val hasMore = page.total?.let { it > preview.size } ?: (tracks.size > preview.size)
        return Shelf.Lists.Tracks(
            id = "library_tracks",
            title = "Мои треки",
            list = preview,
            subtitle = page.total?.let { "$it треков" },
            type = Shelf.Lists.Type.Grid,
            more = if (hasMore) tracksMore(0) else null
        )
    }

    private fun tracksMore(startOffset: Int): Feed<Shelf> =
        PagedData.Continuous<Shelf> { continuation ->
            val offset = continuation?.toIntOrNull() ?: startOffset
            val page = api.getMyAudio(offset, PAGE_SIZE)
            repository.rememberPage(page)
            val next = page.nextOffset(offset, PAGE_SIZE)
            Page(
                page.items.map { item ->
                    Shelf.Item(VKParser.toTrack(item, inLibrary = true))
                },
                next
            )
        }.toFeed(
            Feed.Buttons(showSearch = false, showSort = false, showPlayAndShuffle = true)
        )

    private suspend fun playlistsShelf(): Shelf.Lists.Items? {
        val page = safe { api.getUserPlaylists(0, PAGE_SIZE) } ?: return null
        if (page.items.isEmpty()) return null
        val continuation = page.nextOffset(0, PAGE_SIZE)
        return Shelf.Lists.Items(
            id = "library_playlists",
            title = "Мои плейлисты",
            list = page.items.map { VKParser.toPlaylist(it, auth.userId) },
            subtitle = page.total?.let { "$it плейлистов" },
            more = continuation?.toIntOrNull()?.let { playlistsMore(it) }
        )
    }

    private fun playlistsMore(startOffset: Int): Feed<Shelf> =
        PagedData.Continuous<Shelf> { continuation ->
            val offset = continuation?.toIntOrNull() ?: startOffset
            val page = api.getUserPlaylists(offset, PAGE_SIZE)
            val next = page.nextOffset(offset, PAGE_SIZE)
            Page(
                listOf(
                    Shelf.Lists.Items(
                        id = "library_playlists_$offset",
                        title = "Мои плейлисты",
                        list = page.items.map { VKParser.toPlaylist(it, auth.userId) }
                    )
                ),
                next
            )
        }.toFeed(Feed.Buttons.EMPTY)

    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (error: ClientException) {
        throw error
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val PAGE_SIZE = 100
        private const val PREVIEW_SIZE = 12
    }
}
