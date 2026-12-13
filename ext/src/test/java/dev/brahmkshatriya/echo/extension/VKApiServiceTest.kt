package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.helpers.ClientException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VKApiServiceTest {

    private fun auth(server: FakeVKServer, token: String = "TOKEN"): VKAuthManager {
        val settings = MockedSettings(
            mapOf(
                VKAuthKeys.TOKEN to token,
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
    fun testSearchParsesPageAndParams() {
        val server = FakeVKServer()
        server.handler = {
            """{"response":{"count":101,"items":[{"id":1,"owner_id":2,"title":"Track","artist":"Artist","duration":10,"url":"https://cdn/track.mp3"}]}}"""
        }
        val auth = auth(server)
        val api = service(server, auth)

        val page = runBlocking { api.searchAudio("hello", 50, 50) }

        assertEquals(1, page.items.size)
        assertEquals(101L, page.total)
        assertEquals("51", page.nextOffset(50, 50))

        val request = server.requests.single()
        assertEquals("hello", request.query["q"])
        assertEquals("50", request.query["offset"])
        assertEquals("50", request.query["count"])
        assertEquals("TOKEN", request.query["access_token"])
        assertEquals("5.131", request.query["v"])
        assertEquals("1", request.query["extended"])
    }

    @Test
    fun testAuthorizationErrorResetsSession() {
        val server = FakeVKServer()
        server.handler = {
            """{"error":{"error_code":5,"error_msg":"User authorization failed"}}"""
        }
        val auth = auth(server)
        val api = service(server, auth)

        val error = runCatching {
            runBlocking { api.getMyAudio(0, 100) }
        }.exceptionOrNull()

        assertTrue(error is ClientException.Unauthorized)
        assertTrue(auth.token.isBlank())
    }

    @Test
    fun testAuthorizationErrorWithHttp401ResetsSession() {
        val server = FakeVKServer()
        server.statusCode = { 401 }
        server.handler = {
            """{"error":{"error_code":5,"error_msg":"User authorization failed"}}"""
        }
        val auth = auth(server)
        val api = service(server, auth)

        val error = runCatching {
            runBlocking { api.getMyAudio(0, 100) }
        }.exceptionOrNull()

        assertTrue(error is ClientException.Unauthorized)
        assertTrue(auth.token.isBlank())
    }

    @Test
    fun testTooManyRequestsIsRetried() {
        val server = FakeVKServer()
        var calls = 0
        server.handler = {
            calls++
            if (calls == 1) {
                """{"error":{"error_code":6,"error_msg":"Too many requests per second"}}"""
            } else {
                """{"response":{"count":1,"items":[{"id":1,"owner_id":2,"title":"Track","artist":"Artist"}]}}"""
            }
        }
        val api = service(server, auth(server))

        val page = runBlocking { api.getMyAudio(0, 100) }

        assertEquals(2, server.requests.size)
        assertEquals(1, page.items.size)
    }

    @Test
    fun testAccessDeniedError() {
        val server = FakeVKServer()
        server.handler = {
            """{"error":{"error_code":201,"error_msg":"Access denied"}}"""
        }
        val api = service(server, auth(server))

        val error = runCatching {
            runBlocking { api.getAudioById("2", "1") }
        }.exceptionOrNull()

        assertTrue(error is VKApiException)
        assertEquals(201, (error as VKApiException).code)
    }

    @Test
    fun testAddAudioUsesPost() {
        val server = FakeVKServer()
        server.handler = { """{"response":1}""" }
        val api = service(server, auth(server))

        runBlocking { api.addAudio("2", "1") }

        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertTrue(request.body.contains("audio_id=1"))
        assertTrue(request.body.contains("owner_id=2"))
        assertTrue(request.body.contains("access_token=TOKEN"))
    }

    @Test
    fun testLyricsParsing() {
        val server = FakeVKServer()
        server.handler = { """{"response":{"lyrics_id":1,"text":"line 1\nline 2"}}""" }
        val api = service(server, auth(server))

        val lyrics = runBlocking { api.getLyrics("1") }

        assertEquals("line 1\nline 2", lyrics)
    }
}
