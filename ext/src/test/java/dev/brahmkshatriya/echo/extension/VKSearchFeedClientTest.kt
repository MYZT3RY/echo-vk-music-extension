package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.extension.clients.VKSearchFeedClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VKSearchFeedClientTest {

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
    fun testSearchIncludesArtistsShelf() = runBlocking {
        val server = FakeVKServer()
        server.handler = { request ->
            when {
                request.url.encodedPath.endsWith("/audio.searchArtists") ->
                    """{"response":{"count":1,"items":[{"id":"123","name":"Artist","domain":"artist_page","photo":[{"url":"https://img/600.jpg","width":600,"height":600}]}]}}"""

                else -> """{"response":{"count":0,"items":[]}}"""
            }
        }
        val auth = auth(server)
        val api = service(server, auth)
        val client = VKSearchFeedClient(api, auth)

        val feed = client.loadSearchFeed("Artist")
        val shelves = feed.getPagedData(null).pagedData.loadPage(null).data

        assertEquals("Исполнители", shelves.first().title)
        assertTrue(shelves.first() is Shelf.Lists.Items)
        val artist = (shelves.first() as Shelf.Lists.Items).list.single()
        assertTrue(artist is dev.brahmkshatriya.echo.common.models.Artist)
        assertEquals("123", artist.id)
        assertEquals("Artist", artist.title)
    }
}
