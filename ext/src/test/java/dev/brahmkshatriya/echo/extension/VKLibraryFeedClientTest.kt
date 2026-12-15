package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.extension.clients.VKLibraryFeedClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VKLibraryFeedClientTest {

    private fun auth(server: FakeVKServer): VKAuthManager {
        val settings = MockedSettings(
            mapOf(
                VKAuthKeys.TOKEN to "TOKEN",
                VKAuthKeys.USER_ID to "1",
                VKAuthKeys.USER_AGENT to VKConfig.DEFAULT_USER_AGENT
            )
        )
        return VKAuthManager(server.client()).also { it.applySettings(settings) }
    }

    private fun service(server: FakeVKServer, auth: VKAuthManager): VKApiService =
        VKApiService(
            auth = auth,
            httpClient = server.client(),
            rateLimiter = RateLimiter(limit = 1_000, windowMillis = 1, now = { 0L }, sleep = {}),
            retryDelay = {}
        )

    @Test
    fun testPlaylistsBeforeTracksAndVerticalTracksMore() = runBlocking {
        val server = FakeVKServer()
        server.handler = { request ->
            when {
                request.url.encodedPath.endsWith("/audio.getPlaylists") ->
                    """{"response":{"count":1,"items":[{"id":55,"owner_id":1,"title":"Playlist","count":3}]}}"""

                request.url.encodedPath.endsWith("/audio.get") -> {
                    val offset = request.query["offset"]?.toIntOrNull() ?: 0
                    val id = if (offset == 0) 1 else 2
                    """{"response":{"count":150,"items":[{"id":$id,"owner_id":1,"artist":"Artist","title":"Track $id","duration":10}]}}"""
                }

                else -> """{"response":[]}"""
            }
        }
        val auth = auth(server)
        val api = service(server, auth)
        val client = VKLibraryFeedClient(api, auth, VKLibraryRepository(api, auth))

        val feed = client.loadLibraryFeed()
        val shelves = feed.getPagedData(null).pagedData.loadPage(null).data

        assertEquals(2, shelves.size)
        assertTrue(shelves[0] is Shelf.Lists.Items)
        assertEquals("Мои плейлисты", shelves[0].title)
        assertTrue(shelves[1] is Shelf.Lists.Tracks)
        assertEquals("Мои треки", shelves[1].title)

        val tracksShelf = shelves[1] as Shelf.Lists.Tracks
        assertEquals(Shelf.Lists.Type.Grid, tracksShelf.type)
        val moreFeed = tracksShelf.more!!
        val morePage = moreFeed.getPagedData(null).pagedData.loadPage(null)
        assertEquals(1, morePage.data.size)
        assertTrue(morePage.data.single() is Shelf.Item)
        val moreTrack = (morePage.data.single() as Shelf.Item).media as dev.brahmkshatriya.echo.common.models.Track
        assertEquals("1_1", moreTrack.id)
    }
}
