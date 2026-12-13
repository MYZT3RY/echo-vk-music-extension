package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VKLibraryRepositoryTest {

    private fun setup(handler: (FakeVKServer.Recorded) -> String): Triple<FakeVKServer, VKApiService, VKLibraryRepository> {
        val server = FakeVKServer()
        server.handler = handler
        val settings = MockedSettings(
            mapOf(
                VKAuthKeys.TOKEN to "TOKEN",
                VKAuthKeys.USER_ID to "1",
                VKAuthKeys.USER_AGENT to VKConfig.DEFAULT_USER_AGENT
            )
        )
        val auth = VKAuthManager(server.client()).also { it.applySettings(settings) }
        val api = VKApiService(
            auth = auth,
            httpClient = server.client(),
            rateLimiter = RateLimiter(1_000, 1, now = { 0L }, sleep = {}),
            retryDelay = {}
        )
        return Triple(server, api, VKLibraryRepository(api, auth))
    }

    @Test
    fun testCacheLoadedOnlyOnce() = runBlocking {
        val page = """{"response":{"count":1,"items":[{"id":11,"owner_id":1}]}}"""
        val (server, _, repository) = setup { page }

        assertTrue(repository.isSaved(Track(id = "1_11", title = "Saved")))
        val requestsAfterFirst = server.requests.size
        assertFalse(repository.isSaved(Track(id = "1_99", title = "Not saved")))
        assertEquals(requestsAfterFirst, server.requests.size)
    }

    @Test
    fun testAddAndRemoveTrack() = runBlocking {
        var calls = 0
        val (server, _, repository) = setup {
            calls++
            if (calls <= 1) """{"response":{"count":0,"items":[]}}""" else """{"response":1}"""
        }
        val track = Track(
            id = "2_5",
            title = "Track",
            extras = mapOf("owner_id" to "2", "audio_id" to "5")
        )

        repository.setSaved(track, true)
        assertTrue(repository.isSaved(track))
        val add = server.requests.last()
        assertEquals("POST", add.method)
        assertTrue(add.body.contains("audio_id=5"))

        repository.setSaved(track, false)
        val delete = server.requests.last()
        assertTrue(delete.body.contains("audio_id=5"))
        assertFalse(repository.isSaved(track))
    }
}
