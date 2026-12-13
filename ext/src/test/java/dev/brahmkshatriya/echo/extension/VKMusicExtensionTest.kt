package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VKMusicExtensionTest {

    private fun extension(server: FakeVKServer, settings: MockedSettings): VKMusicExtension {
        val extension = VKMusicExtension(server.client())
        extension.setSettings(settings)
        return extension
    }

    @Test
    fun testWebViewStopRegexRequiresTokenOrError() {
        val server = FakeVKServer()
        val extension = extension(server, MockedSettings())
        val regex = extension.webViewRequest.stopUrlRegex

        assertTrue(
            regex.containsMatchIn(
                "https://oauth.vk.com/blank.html#access_token=TOKEN&user_id=1"
            )
        )
        assertTrue(
            regex.containsMatchIn(
                "https://oauth.vk.com/blank.html#error=access_denied"
            )
        )
        assertFalse(regex.containsMatchIn("https://oauth.vk.com/blank.html"))
    }

    @Test
    fun testWebViewOnStopWithoutTokenReturnsEmptyAndMessage() {
        val server = FakeVKServer()
        val extension = extension(server, MockedSettings())
        val messages = MutableSharedFlow<Message>(replay = 1, extraBufferCapacity = 1)
        extension.setMessageFlow(messages)

        val users = runCatching {
            runBlocking {
                extension.webViewRequest.onStop(
                    NetworkRequest("https://oauth.vk.com/blank.html"),
                    null
                )
            }
        }.getOrNull()

        assertTrue(users.isNullOrEmpty())
        assertTrue(server.requests.isEmpty())
        assertTrue(messages.replayCache.single().message.contains("access_token"))
    }

    @Test
    fun testWebViewOnStopWithErrorReturnsEmptyAndMessage() {
        val server = FakeVKServer()
        val extension = extension(server, MockedSettings())
        val messages = MutableSharedFlow<Message>(replay = 1, extraBufferCapacity = 1)
        extension.setMessageFlow(messages)

        val users = runCatching {
            runBlocking {
                extension.webViewRequest.onStop(
                    NetworkRequest(
                        "https://oauth.vk.com/blank.html#error=access_denied" +
                            "&error_description=User+denied+access"
                    ),
                    null
                )
            }
        }.getOrNull()

        assertTrue(users.isNullOrEmpty())
        assertTrue(messages.replayCache.single().message.contains("User denied access"))
    }

    @Test
    fun testWebViewOnStopExchangesToken() {
        val server = FakeVKServer()
        server.handler = {
            """{"response":[{"id":42,"first_name":"Ivan","last_name":"Petrov"}]}"""
        }
        val settings = MockedSettings(
            mapOf(VKAuthKeys.USER_AGENT to VKConfig.DEFAULT_USER_AGENT)
        )
        val extension = extension(server, settings)

        val users = runBlocking {
            extension.webViewRequest.onStop(
                NetworkRequest(
                    "https://oauth.vk.com/blank.html#access_token=WEBTOKEN&user_id=42"
                ),
                null
            )
        }!!

        assertEquals(1, users.size)
        assertEquals("42", users.single().id)
        assertEquals("WEBTOKEN", settings.getString(VKAuthKeys.TOKEN))
        assertEquals("42", runBlocking { extension.getCurrentUser()!!.id })
    }
}
