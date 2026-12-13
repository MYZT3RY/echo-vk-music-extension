package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.models.NetworkRequest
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
    fun testWebViewOnStopWithoutTokenThrowsInsteadOfNull() {
        val server = FakeVKServer()
        val extension = extension(server, MockedSettings())

        val error = runCatching {
            runBlocking {
                extension.webViewRequest.onStop(
                    NetworkRequest("https://oauth.vk.com/blank.html"),
                    null
                )
            }
        }.exceptionOrNull()

        assertTrue("Expected VKAuthException, got $error", error is VKAuthException)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun testWebViewOnStopWithErrorThrowsVkDescription() {
        val server = FakeVKServer()
        val extension = extension(server, MockedSettings())

        val error = runCatching {
            runBlocking {
                extension.webViewRequest.onStop(
                    NetworkRequest(
                        "https://oauth.vk.com/blank.html#error=access_denied" +
                            "&error_description=User+denied+access"
                    ),
                    null
                )
            }
        }.exceptionOrNull()

        assertTrue(error is VKAuthException)
        assertTrue(error!!.message!!.contains("User denied access"))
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
