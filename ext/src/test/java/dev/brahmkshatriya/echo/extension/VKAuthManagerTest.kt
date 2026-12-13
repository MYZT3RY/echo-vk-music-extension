package dev.brahmkshatriya.echo.extension

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VKAuthManagerTest {

    private class Router {
        val authResponses = ArrayDeque<String>()
        var profileResponse = PROFILE
        var validationResponse = """{"response":0}"""
        var codeResponse = """{"access_token":"CODE_TOKEN","user_id":42}"""

        fun handle(request: FakeVKServer.Recorded): String {
            val url = request.url.toString()
            return when {
                url.contains("oauth.vk.com/access_token") -> codeResponse
                url.contains("oauth.vk.com/token") ->
                    authResponses.removeFirstOrNull() ?: error("No auth response queued")

                url.contains("users.get") -> profileResponse
                url.contains("auth.validatePhone") -> validationResponse
                else -> """{"response":{}}"""
            }
        }
    }

    private fun setup(router: Router): Pair<FakeVKServer, VKAuthManager> {
        val server = FakeVKServer()
        server.handler = router::handle
        return server to VKAuthManager(server.client())
    }

    @Test
    fun testPasswordLoginStoresSession() = runBlocking {
        val router = Router()
        router.authResponses.add("""{"access_token":"TOKEN","user_id":42,"expires_in":0}""")
        val (server, auth) = setup(router)
        val settings = MockedSettings()

        val user = auth.loginWithPassword(settings, "user", "pass", null, null)

        assertEquals("42", user.id)
        assertEquals("Ivan Petrov", user.name)
        assertEquals("TOKEN", auth.token)
        assertEquals("42", auth.userId)
        assertEquals("TOKEN", settings.getString(VKAuthKeys.TOKEN))
        assertEquals("42", settings.getString(VKAuthKeys.USER_ID))
        assertEquals("Ivan Petrov", settings.getString(VKAuthKeys.USER_NAME))
        assertEquals(VKConfig.DEFAULT_USER_AGENT, settings.getString(VKAuthKeys.USER_AGENT))

        val tokenRequest = server.lastRequestTo("oauth.vk.com/token")!!
        assertEquals("POST", tokenRequest.method)
        assertTrue(tokenRequest.body.contains("grant_type=password"))
        assertTrue(tokenRequest.body.contains("username=user"))
        assertTrue(tokenRequest.body.contains("2fa_supported=1"))
    }

    @Test
    fun testCaptchaThenSuccessfulRetry() {
        val router = Router()
        router.authResponses.add(
            """{"error":"need_captcha","error_description":"Captcha needed","captcha_sid":"sid1","captcha_img":"https://vk.com/captcha.png"}"""
        )
        router.authResponses.add("""{"access_token":"TOKEN2","user_id":42}""")
        val (server, auth) = setup(router)
        val settings = MockedSettings()

        val error = runCatching {
            runBlocking { auth.loginWithPassword(settings, "user", "pass", null, null) }
        }.exceptionOrNull()
        assertTrue("Expected VKAuthException, got $error", error is VKAuthException)
        assertTrue(error!!.message!!.contains("капч", ignoreCase = true))
        assertEquals("sid1", auth.state.captchaSid)
        assertEquals("https://vk.com/captcha.png", auth.state.captchaImg)

        runBlocking { auth.loginWithPassword(settings, "user", "pass", null, "answer") }

        val retry = server.requests.last { it.url.toString().contains("oauth.vk.com/token") }
        assertTrue(retry.body.contains("captcha_sid=sid1"))
        assertTrue(retry.body.contains("captcha_key=answer"))
        assertEquals("TOKEN2", auth.token)
    }

    @Test
    fun testTwoFactorValidationThenCodeRetry() {
        val router = Router()
        router.authResponses.add(
            """{"error":"need_validation","validation_type":"2fa_app","validation_sid":"sid-2fa","error_description":"2FA needed"}"""
        )
        router.authResponses.add("""{"access_token":"TOKEN3","user_id":42}""")
        val (server, auth) = setup(router)
        val settings = MockedSettings()

        val error = runCatching {
            runBlocking { auth.loginWithPassword(settings, "user", "pass", null, null) }
        }.exceptionOrNull()
        assertTrue("Expected VKAuthException, got $error", error is VKAuthException)
        assertTrue(error!!.message!!.contains("код", ignoreCase = true))
        assertEquals("sid-2fa", auth.state.validationSid)
        assertTrue(auth.hasPendingValidation)

        val validationRequest = server.lastRequestTo("auth.validatePhone")!!
        assertEquals("sid-2fa", validationRequest.query["sid"])

        runBlocking { auth.loginWithPassword(settings, "user", "pass", "1234", null) }
        assertTrue(!auth.hasPendingValidation)

        val retry = server.requests.last { it.url.toString().contains("oauth.vk.com/token") }
        assertTrue(retry.body.contains("code=1234"))
        assertEquals("TOKEN3", auth.token)
    }

    @Test
    fun testFloodControlWithHttp401KeepsVkMessage() {
        val router = Router()
        router.authResponses.add(
            """{"error":"9;Flood control","error_description":"Too many password attempts. Use another login method.","error_type":"password_bruteforce_attempt"}"""
        )
        val server = FakeVKServer()
        server.handler = router::handle
        server.statusCode = { if (it.url.toString().contains("oauth.vk.com/token")) 401 else 200 }
        val auth = VKAuthManager(server.client())

        val error = runCatching {
            runBlocking { auth.loginWithPassword(MockedSettings(), "user", "pass", null, null) }
        }.exceptionOrNull()

        assertTrue("Expected VKAuthException, got $error", error is VKAuthException)
        assertTrue(error!!.message!!.contains("ограничил", ignoreCase = true))
        assertTrue(error.message!!.contains("Too many password attempts", ignoreCase = true))
    }

    @Test
    fun testInvalidPassword() {
        val router = Router()
        router.authResponses.add(
            """{"error":"invalid_client","error_description":"Invalid login or password"}"""
        )
        val (_, auth) = setup(router)

        val error = runCatching {
            runBlocking { auth.loginWithPassword(MockedSettings(), "user", "wrong", null, null) }
        }.exceptionOrNull()
        assertTrue(error is VKAuthException)
        assertTrue(error!!.message!!.contains("пароль", ignoreCase = true))
    }

    @Test
    fun testTokenLoginAndInvalidToken() {
        val router = Router()
        val (_, auth) = setup(router)
        val settings = MockedSettings()

        val user = runBlocking { auth.loginWithToken(settings, "TOKEN4", VKConfig.VK_ANDROID_USER_AGENT) }
        assertEquals("42", user.id)
        assertEquals("TOKEN4", settings.getString(VKAuthKeys.TOKEN))
        assertEquals(VKConfig.VK_ANDROID_USER_AGENT, settings.getString(VKAuthKeys.USER_AGENT))

        router.profileResponse =
            """{"error":{"error_code":5,"error_msg":"User authorization failed"}}"""
        val error = runCatching {
            runBlocking { auth.loginWithToken(settings, "BAD", null) }
        }.exceptionOrNull()
        assertTrue(error is VKAuthException)
        assertTrue(auth.token.isBlank())
    }

    @Test
    fun testOAuthCodeExchange() = runBlocking {
        val router = Router()
        val (server, auth) = setup(router)
        val settings = MockedSettings()

        val user = auth.loginWithOAuthCode(settings, "CODE123")

        assertEquals("42", user.id)
        assertEquals("CODE_TOKEN", auth.token)
        assertEquals("CODE_TOKEN", settings.getString(VKAuthKeys.TOKEN))

        val request = server.lastRequestTo("oauth.vk.com/access_token")!!
        assertEquals("CODE123", request.query["code"])
        assertEquals(VKConfig.CLIENT_ID, request.query["client_id"])
        assertEquals(VKConfig.CLIENT_SECRET, request.query["client_secret"])
        assertEquals(VKConfig.REDIRECT_URI, request.query["redirect_uri"])
    }

    @Test
    fun testOAuthCodeExchangeRuHost() = runBlocking {
        val router = Router()
        val (server, auth) = setup(router)
        val settings = MockedSettings()

        auth.loginWithOAuthCode(settings, "CODE456", "oauth.vk.ru")

        val request = server.lastRequestTo("oauth.vk.ru/access_token")!!
        assertEquals("CODE456", request.query["code"])
        assertEquals(VKConfig.REDIRECT_URI_RU, request.query["redirect_uri"])
    }

    @Test
    fun testLogoutClearsSettings() {
        val router = Router()
        router.authResponses.add("""{"access_token":"TOKEN","user_id":42}""")
        val (_, auth) = setup(router)
        val settings = MockedSettings()

        runBlocking { auth.loginWithPassword(settings, "user", "pass", null, null) }
        auth.logout(settings)

        assertTrue(auth.token.isBlank())
        assertNull(settings.getString(VKAuthKeys.TOKEN))
        assertNull(settings.getString(VKAuthKeys.USER_ID))
    }

    companion object {
        private const val PROFILE =
            """{"response":[{"id":42,"first_name":"Ivan","last_name":"Petrov","photo_200":"https://img/42.jpg"}]}"""
    }
}
