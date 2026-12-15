package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.extension.clients.VKArtistClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VKArtistClientTest {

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
    fun testArtistInfoFeedTracksAndAlbums() = runBlocking {
        val server = FakeVKServer()
        server.handler = { request ->
            when {
                request.url.encodedPath.endsWith("/audio.getArtistById") ->
                    """{"response":{"id":"123","name":"Artist","domain":"artist_page","genres":[{"id":1,"name":"Rock"}]}}"""

                request.url.encodedPath.endsWith("/audio.getAudiosByArtist") ->
                    """{"response":{"count":1,"items":[{"id":456,"owner_id":2,"artist":"Artist","title":"Track","duration":120}]}}"""

                request.url.encodedPath.endsWith("/audio.getAlbumsByArtist") ->
                    """{"response":{"count":1,"items":[{"id":77,"owner_id":-2,"title":"Album","count":2,"year":2020,"main_artists":[{"id":"123","name":"Artist"}]}]}}"""

                else -> """{"response":[]}"""
            }
        }
        val auth = auth(server)
        val api = service(server, auth)
        val client = VKArtistClient(api, auth)

        val loaded = client.loadArtist(Artist(id = "123", name = "Artist"))
        assertEquals("Artist", loaded.name)
        assertEquals("@artist_page", loaded.subtitle)
        assertEquals("Rock", loaded.extras["genres"])

        val feed = client.loadFeed(loaded)
        val shelves = feed.getPagedData(null).pagedData.loadPage(null).data
        assertTrue(shelves.any { it is Shelf.Lists.Items })
        assertTrue(shelves.any { it is Shelf.Category && it.title == "Треки" })
        val trackItems = shelves.filterIsInstance<Shelf.Item>()
        assertEquals(1, trackItems.size)
        assertEquals("2_456", (trackItems.single().media as dev.brahmkshatriya.echo.common.models.Track).id)
        assertEquals(
            "123",
            server.lastRequestTo("audio.getAudiosByArtist")!!.query["artist_id"]
        )
    }
}
