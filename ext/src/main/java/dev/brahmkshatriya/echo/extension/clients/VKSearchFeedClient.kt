package dev.brahmkshatriya.echo.extension.clients

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.Page
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.extension.VKApiService
import dev.brahmkshatriya.echo.extension.VKAuthManager
import dev.brahmkshatriya.echo.extension.VKParser

/**
 * Поиск треков, плейлистов и альбомов.
 *
 * Первая страница каждой секции загружается сразу, а кнопка «Ещё»
 * использует [PagedData.Continuous] с параметрами `offset`/`count`.
 */
class VKSearchFeedClient(
    private val api: VKApiService,
    private val auth: VKAuthManager
) {
    suspend fun loadSearchFeed(query: String): Feed<Shelf> {
        if (query.isBlank()) {
            return emptyList<Shelf>().toFeed(Feed.Buttons.EMPTY)
        }
        auth.requireToken()
        return Feed(emptyList()) {
            val shelves = mutableListOf<Shelf>()
            artistsShelf(query)?.let { shelves += it }
            tracksShelf(query)?.let { shelves += it }
            playlistsShelf(query)?.let { shelves += it }
            albumsShelf(query)?.let { shelves += it }
            Feed.Data(
                pagedData = PagedData.Single { shelves },
                buttons = Feed.Buttons(showSearch = false, showSort = false, showPlayAndShuffle = true)
            )
        }
    }

    private suspend fun artistsShelf(query: String): Shelf.Lists.Items? {
        val page = safe { api.searchArtists(query, 0, PAGE_SIZE) } ?: return null
        if (page.items.isEmpty()) return null
        val continuation = page.nextOffset(0, PAGE_SIZE)
        return Shelf.Lists.Items(
            id = "search_artists_${query.hashCode()}",
            title = "Исполнители",
            list = page.items.map(VKParser::toArtist),
            subtitle = page.total?.let { "$it результатов" },
            more = continuation?.toIntOrNull()?.let { artistsMore(query, it) }
        )
    }

    private fun artistsMore(query: String, startOffset: Int): Feed<Shelf> =
        PagedData.Continuous<Shelf> { continuation ->
            val offset = continuation?.toIntOrNull() ?: startOffset
            val page = api.searchArtists(query, offset, PAGE_SIZE)
            val next = page.nextOffset(offset, PAGE_SIZE)
            Page(
                page.items.map { item -> Shelf.Item(VKParser.toArtist(item)) },
                next
            )
        }.toFeed(
            Feed.Buttons(showSearch = false, showSort = false, showPlayAndShuffle = false)
        )

    private suspend fun tracksShelf(query: String): Shelf.Lists.Tracks? {
        val page = safe { api.searchAudio(query, 0, PAGE_SIZE) } ?: return null
        if (page.items.isEmpty()) return null
        val continuation = page.nextOffset(0, PAGE_SIZE)
        return Shelf.Lists.Tracks(
            id = "search_tracks_${query.hashCode()}",
            title = "Треки",
            list = page.items.map(VKParser::toTrack),
            subtitle = page.total?.let { "$it результатов" },
            type = Shelf.Lists.Type.Grid,
            more = continuation?.toIntOrNull()?.let { tracksMore(query, it) }
        )
    }

    private fun tracksMore(query: String, startOffset: Int): Feed<Shelf> =
        PagedData.Continuous<Shelf> { continuation ->
            val offset = continuation?.toIntOrNull() ?: startOffset
            val page = api.searchAudio(query, offset, PAGE_SIZE)
            val next = page.nextOffset(offset, PAGE_SIZE)
            Page(
                page.items.map { item -> Shelf.Item(VKParser.toTrack(item)) },
                next
            )
        }.toFeed(
            Feed.Buttons(showSearch = false, showSort = false, showPlayAndShuffle = true)
        )

    private suspend fun playlistsShelf(query: String): Shelf.Lists.Items? {
        val page = safe { api.searchPlaylists(query, 0, PAGE_SIZE) } ?: return null
        if (page.items.isEmpty()) return null
        val continuation = page.nextOffset(0, PAGE_SIZE)
        return Shelf.Lists.Items(
            id = "search_playlists_${query.hashCode()}",
            title = "Плейлисты",
            list = page.items.map { VKParser.toPlaylist(it, auth.userId) },
            subtitle = page.total?.let { "$it результатов" },
            more = continuation?.toIntOrNull()?.let { playlistsMore(query, it) }
        )
    }

    private fun playlistsMore(query: String, startOffset: Int): Feed<Shelf> =
        PagedData.Continuous<Shelf> { continuation ->
            val offset = continuation?.toIntOrNull() ?: startOffset
            val page = api.searchPlaylists(query, offset, PAGE_SIZE)
            val next = page.nextOffset(offset, PAGE_SIZE)
            Page(
                listOf(
                    Shelf.Lists.Items(
                        id = "search_playlists_${query.hashCode()}_$offset",
                        title = "Плейлисты",
                        list = page.items.map { VKParser.toPlaylist(it, auth.userId) }
                    )
                ),
                next
            )
        }.toFeed(Feed.Buttons.EMPTY)

    private suspend fun albumsShelf(query: String): Shelf.Lists.Items? {
        val page = safe { api.searchAlbums(query, 0, PAGE_SIZE) } ?: return null
        if (page.items.isEmpty()) return null
        val continuation = page.nextOffset(0, PAGE_SIZE)
        return Shelf.Lists.Items(
            id = "search_albums_${query.hashCode()}",
            title = "Альбомы",
            list = page.items.map(VKParser::toAlbum),
            subtitle = page.total?.let { "$it результатов" },
            more = continuation?.toIntOrNull()?.let { albumsMore(query, it) }
        )
    }

    private fun albumsMore(query: String, startOffset: Int): Feed<Shelf> =
        PagedData.Continuous<Shelf> { continuation ->
            val offset = continuation?.toIntOrNull() ?: startOffset
            val page = api.searchAlbums(query, offset, PAGE_SIZE)
            val next = page.nextOffset(offset, PAGE_SIZE)
            Page(
                listOf(
                    Shelf.Lists.Items(
                        id = "search_albums_${query.hashCode()}_$offset",
                        title = "Альбомы",
                        list = page.items.map(VKParser::toAlbum)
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
        private const val PAGE_SIZE = 50
    }
}
