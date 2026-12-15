package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.extension.clients.VKMediaClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VKMediaClientTest {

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
    fun testSearchAndLoadLyricsByAudioId() = runBlocking {
        val server = FakeVKServer()
        server.handler = {
            """{"response":{"lyrics":{"timestamps":[{"begin":500,"end":1500,"line":"line"}]}}}"""
        }
        val auth = auth(server)
        val api = service(server, auth)
        val client = VKMediaClient(api)
        val track = VKParser.toTrack(
            Json.parseToJsonElement(
                """{"id":456,"owner_id":123,"title":"Song","artist":"Artist","access_key":"ak","has_lyrics":true}"""
            ).jsonObject
        )

        val feed = client.searchTrackLyrics(track)
        val lyrics = feed.getPagedData(null).pagedData.loadPage(null).data.single()
        val loaded = client.loadLyrics(lyrics)

        assertEquals("123_456", lyrics.id)
        val request = server.requests.single()
        assertEquals("123_456_ak", request.query["audio_id"])
        val timed = loaded.lyrics as Lyrics.Timed
        assertEquals("line", timed.list.single().text)
        assertEquals(500L, timed.list.single().startTime)
    }

    @Test
    fun testLyricsFallsBackToLegacyLyricsId() = runBlocking {
        val server = FakeVKServer()
        server.handler = { request ->
            if (request.query.containsKey("lyrics_id")) {
                """{"response":{"text":"legacy text"}}"""
            } else {
                """{"error":{"error_code":104,"error_msg":"Not found"}}"""
            }
        }
        val auth = auth(server)
        val api = service(server, auth)
        val client = VKMediaClient(api)
        val track = VKParser.toTrack(
            Json.parseToJsonElement(
                """{"id":456,"owner_id":123,"title":"Song","artist":"Artist","lyrics_id":777}"""
            ).jsonObject
        )
        val lyrics = client.searchTrackLyrics(track)
            .getPagedData(null).pagedData.loadPage(null).data.single()

        val loaded = client.loadLyrics(lyrics)

        assertEquals("777", lyrics.extras["lyrics_id"])
        assertTrue(server.requests.any { it.query["audio_id"] == "123_456" })
        assertTrue(server.requests.any { it.query["lyrics_id"] == "777" })
        assertEquals("legacy text", (loaded.lyrics as Lyrics.Simple).text)
    }

    @Test
    fun testHasLyricsFalseReturnsEmptyFeed() = runBlocking {
        val server = FakeVKServer()
        server.handler = { """{"response":[]}""" }
        val auth = auth(server)
        val api = service(server, auth)
        val client = VKMediaClient(api)
        val track = VKParser.toTrack(
            Json.parseToJsonElement(
                """{"id":456,"owner_id":123,"title":"Song","artist":"Artist","has_lyrics":false}"""
            ).jsonObject
        )

        val feed = client.searchTrackLyrics(track)
        val data = feed.getPagedData(null).pagedData.loadPage(null).data

        assertTrue(data.isEmpty())
    }
}
