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
                "https://oauth.vk.ru/blank.html#access_token=ABC"
            )
        )
        assertTrue(
            regex.containsMatchIn(
                "https://oauth.vk.com/blank.html?access_token=ABC&user_id=1"
            )
        )
        assertTrue(
            regex.containsMatchIn(
                "https://oauth.vk.ru/blank.html#error=access_denied"
            )
        )
        assertFalse(regex.containsMatchIn("https://oauth.vk.ru/blank.html"))
        assertFalse(
            regex.containsMatchIn(
                "https://id.vk.com/auth?redirect_uri=https://oauth.vk.com/blank.html&app_id=1"
            )
        )
    }

    @Test
    fun testWebViewInterceptRegexMatchesRedirect() {
        val server = FakeVKServer()
        val extension = extension(server, MockedSettings())
        val regex = extension.webViewRequest.interceptUrlRegex

        assertTrue(
            regex.matches("https://oauth.vk.ru/blank.html#access_token=ABC&user_id=1")
        )
        assertFalse(regex.matches("https://id.vk.com/auth?app_id=1"))
        assertFalse(
            regex.matches(
                "https://id.vk.com/auth?redirect_uri=https://oauth.vk.com/blank.html"
            )
        )
    }

    @Test
    fun testWebViewOnStopWithoutCodeReturnsEmptyAndMessage() {
        val server = FakeVKServer()
        val extension = extension(server, MockedSettings())
        val messages = MutableSharedFlow<Message>(replay = 1, extraBufferCapacity = 1)
        extension.setMessageFlow(messages)

        val users = runCatching {
            runBlocking {
                extension.webViewRequest.onStop(
                    listOf(NetworkRequest("https://oauth.vk.com/blank.html"))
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
                    listOf(
                        NetworkRequest(
                            "https://oauth.vk.com/blank.html?error=access_denied" +
                                "&error_description=User+denied+access"
                        )
                    )
                )
            }
        }.getOrNull()

        assertTrue(users.isNullOrEmpty())
        assertTrue(messages.replayCache.single().message.contains("User denied access"))
    }

    @Test
    fun testWebViewOnStopExchangesCode() {
        val server = FakeVKServer()
        server.handler = { request ->
            if (request.url.toString().contains("/access_token")) {
                """{"access_token":"WEBTOKEN","user_id":42}"""
            } else {
                """{"response":[{"id":42,"first_name":"Ivan","last_name":"Petrov"}]}"""
            }
        }
        val settings = MockedSettings(
            mapOf(VKAuthKeys.USER_AGENT to VKConfig.DEFAULT_USER_AGENT)
        )
        val extension = extension(server, settings)

        val users = runBlocking {
            extension.webViewRequest.onStop(
                listOf(
                    NetworkRequest(
                        "https://oauth.vk.ru/blank.html#access_token=WEBTOKEN&user_id=42"
                    )
                )
            )
        }!!

        assertEquals(1, users.size)
        assertEquals("42", users.single().id)
        assertEquals("WEBTOKEN", settings.getString(VKAuthKeys.TOKEN))
        assertEquals(VKConfig.BROWSER_USER_AGENT, settings.getString(VKAuthKeys.USER_AGENT))
        assertEquals("42", runBlocking { extension.getCurrentUser()!!.id })
    }
}
