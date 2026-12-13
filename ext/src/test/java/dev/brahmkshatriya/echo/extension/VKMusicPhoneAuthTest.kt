package dev.brahmkshatriya.echo.extension

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VKMusicPhoneAuthTest {

    private fun setup(handler: (FakeVKServer.Recorded) -> String): Pair<FakeVKServer, VKAuthManager> {
        val server = FakeVKServer()
        server.handler = handler
        return server to VKAuthManager(server.client())
    }

    private fun router(record: FakeVKServer.Recorded): String {
        val url = record.url.toString()
        return when {
            url.contains("get_anonym_token") ->
                """{"token":"ANON","expired_at":0}"""

            url.contains("auth.validatePhoneConfirm") ->
                """{"response":{"sid":"CONFIRM_SID","profile":{"first_name":"Ivan","last_name":"Petrov","has_2fa":false}}}"""

            url.contains("auth.validatePhone") ->
                """{"response":{"sid":"SID1","validation_type":"email","validation_resend":"push","code_length":6}}"""

            url.contains("api.vk.com/oauth/token") ->
                """{"silent_token":"ST","silent_token_uuid":"UUID1"}"""

            url.contains("check_silent_token") ->
                """{"silent_token":"ST2","silent_token_uuid":"UUID2"}"""

            url.contains("api.moosic.io") ->
                """{"access_token":"AUDIO_TOKEN","refresh_token":"R","expires_in":100}"""

            url.contains("users.get") ->
                """{"response":[{"id":42,"first_name":"Ivan","last_name":"Petrov"}]}"""

            else -> """{}"""
        }
    }

    @Test
    fun testPhoneFlowRequestsCodeAndGetsAudioToken() = runBlocking {
        val (server, auth) = setup(::router)
        val settings = MockedSettings()
        val phone = "+79991234567"

        val hint = auth.startMusicPhoneLogin(settings, phone)
        assertTrue(hint.contains("Код"))
        assertEquals("SID1", auth.state.musicSid)
        assertTrue(auth.state.musicDeviceId.isNotBlank())
        assertEquals("ANON", auth.state.musicAnonToken)

        val user = auth.finishMusicPhoneLogin(settings, phone, "pass", "1234")

        assertEquals("42", user.id)
        assertEquals("AUDIO_TOKEN", auth.token)
        assertEquals(VKConfig.MUSIC_USER_AGENT, auth.userAgent)
        assertEquals("AUDIO_TOKEN", settings.getString(VKAuthKeys.TOKEN))
        assertEquals(VKConfig.MUSIC_USER_AGENT, settings.getString(VKAuthKeys.USER_AGENT))

        val confirm = server.requests.last { it.url.toString().contains("validatePhoneConfirm") }
        assertTrue(confirm.body.contains("access_token=ANON"))
        assertTrue(confirm.body.contains("code=1234"))
        assertTrue(confirm.body.contains("sid=SID1"))

        val silent = server.requests.last { it.url.toString().contains("api.vk.com/oauth/token") }
        assertTrue(silent.body.contains("grant_type=phone_confirmation_sid"))
        assertTrue(silent.body.contains("password=pass"))
        assertTrue(silent.body.contains("anonymous_token=ANON"))

        val moosic = server.requests.last { it.url.toString().contains("api.moosic.io") }
        assertEquals("android", moosic.query["device_os"])
        assertEquals("ST2", moosic.query["silent_token"])
        assertEquals("UUID2", moosic.query["uuid"])
    }

    @Test
    fun testValidatePhoneErrorIsReported() = runBlocking {
        val (_, auth) = setup {
            if (it.url.toString().contains("get_anonym_token")) {
                """{"token":"ANON","expired_at":0}"""
            } else {
                """{"error":{"error_code":3,"error_msg":"Unknown method passed"}}"""
            }
        }

        val error = runCatching {
            auth.startMusicPhoneLogin(MockedSettings(), "+79991234567")
        }.exceptionOrNull()

        assertTrue(error is VKAuthException)
        assertTrue(error!!.message!!.contains("VK Music"))
        assertTrue(error.message!!.contains("Unknown method"))
    }
}
