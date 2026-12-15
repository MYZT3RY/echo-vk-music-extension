package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.extension.clients.VKTrackClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VKTrackClientTest {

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
    fun testResolveUsesAccessKeyAndReturnsFreshUrl() = runBlocking {
        val server = FakeVKServer()
        server.handler = { request ->
            if (request.url.encodedPath.endsWith("/audio.getById")) {
                """{"response":[{"id":456,"owner_id":123,"artist":"Artist","title":"Track","duration":120,"is_hq":1,"access_key":"ak","url":"https://cdn/fresh.mp3"}]}"""
            } else {
                """{"response":[]}"""
            }
        }
        val auth = auth(server)
        val api = service(server, auth)
        val settings = MockedSettings()
        val client = VKTrackClient(api, auth) { settings }
        val json = Json.parseToJsonElement(
            """{"id":456,"owner_id":123,"artist":"Artist","title":"Track","duration":120,"access_key":"ak","url":""}"""
        ).jsonObject
        val original = VKParser.toTrack(json)

        val loaded = client.loadTrack(original, false)

        val request = server.requests.single()
        assertEquals("123_456_ak", request.query["audios"])
        assertEquals("https://cdn/fresh.mp3", loaded.streamables.first().extras["url"])
        assertEquals("320 kbps", loaded.extras["quality"])
        assertEquals(original.id, loaded.id)
    }

    @Test
    fun testStreamMediaUsesStreamTypeAndSourceTitle() = runBlocking {
        val server = FakeVKServer()
        server.handler = {
            """{"response":[{"id":456,"owner_id":123,"title":"Track","audio_streams":[{"type":"hls_ts","url":"https://cdn/track.m3u8"},{"type":"mp3","url":"https://cdn/track.mp3"}]}]}"""
        }
        val auth = auth(server)
        val api = service(server, auth)
        val client = VKTrackClient(api, auth) { MockedSettings() }
        val streamable = Streamable.server(
            id = "vk:123_456:hls_ts",
            quality = 320,
            title = "HLS 320 kbps",
            extras = mapOf(
                "owner_id" to "123",
                "audio_id" to "456",
                "access_key" to "ak",
                "stream_type" to "hls_ts",
                "url" to ""
            )
        )

        val media = client.loadStreamableMedia(streamable, false)

        assertEquals("123_456_ak", server.requests.single().query["audios"])
        val source = (media as Streamable.Media.Server).sources.single() as Streamable.Source.Http
        assertEquals("HLS 320 kbps", source.title)
        assertEquals(320, source.quality)
        assertEquals(Streamable.SourceType.HLS, source.type)
        assertEquals("https://cdn/track.m3u8", source.request.url)
        assertTrue(source.request.headers.containsKey("User-Agent"))
    }
}
