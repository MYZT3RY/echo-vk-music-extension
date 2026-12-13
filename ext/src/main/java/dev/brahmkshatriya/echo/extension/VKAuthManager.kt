package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.ContinuationCallback.Companion.await
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.NetworkRequestImageHolder
import dev.brahmkshatriya.echo.common.models.User
import dev.brahmkshatriya.echo.common.settings.Settings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.atomic.AtomicReference

/** Ключи, под которыми сессия хранится в настройках Echo. */
internal object VKAuthKeys {
    const val TOKEN = "access_token"
    const val USER_ID = "user_id"
    const val USER_NAME = "user_name"
    const val USER_AGENT = "user_agent"
    const val LOGGED_OUT = "logged_out"
    const val MUSIC_DEVICE_ID = "music_device_id"
}

/** Профиль пользователя, полученный через `users.get`. */
data class VKProfile(
    val id: String,
    val name: String,
    val cover: String?
)

/**
 * Состояние авторизации VK.
 *
 * Поля `validation*` и `captcha*` хранят информацию о незавершённом входе:
 * VK просит код 2FA или капчу, а Echo не позволяет запросить ввод
 * посреди одного вызова `onLogin`. Поэтому менеджер запоминает,
 * что именно требуется, и следующий вызов `onLogin` с заполненным
 * полем «Код 2FA/SMS» или «Капча» завершает вход.
 */
data class VKAuthState(
    val token: String = "",
    val userId: String = "",
    val userName: String = "",
    val userCover: String? = null,
    val userAgent: String = VKConfig.DEFAULT_USER_AGENT,
    val validationSid: String = "",
    val validationType: String = "",
    val captchaSid: String = "",
    val captchaImg: String = "",
    val captchaSuccessTokenRequired: Boolean = false,
    val musicDeviceId: String = "",
    val musicAnonToken: String = "",
    val musicSid: String = "",
    val musicPhone: String = "",
    val musicValidationType: String = ""
) {
    fun toUser(): User = User(
        id = userId.ifBlank { "0" },
        name = userName.ifBlank { "VK Music" },
        cover = userCover?.toImageHolder(),
        extras = mapOf(
            VKAuthKeys.TOKEN to token,
            VKAuthKeys.USER_AGENT to userAgent,
            VKAuthKeys.USER_ID to userId
        )
    )
}


/**
 * Портированная на Kotlin логика `TokenReceiver`/`Service` из `vkpymusic`.
 *
 * Отвечает за:
 * - вход по логину и паролю через `https://oauth.vk.com/token`;
 * - обработку `need_validation` (2FA/SMS) и `need_captcha`;
 * - вход по готовому токену и через WebView;
 * - хранение `access_token`, `user_id` и `user_agent` в настройках Echo;
 * - выход из аккаунта и сброс сессии при ошибке VK API 5.
 */
class VKAuthManager(
    private val httpClient: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
) {
    private val stateRef = AtomicReference(VKAuthState())

    val state: VKAuthState get() = stateRef.get()
    val token: String get() = state.token
    val userId: String get() = state.userId
    val userName: String get() = state.userName
    val userAgent: String get() = state.userAgent
    val hasPendingValidation: Boolean get() = state.validationSid.isNotBlank()
    val hasPendingCaptcha: Boolean
        get() = state.captchaSid.isNotBlank() || state.captchaSuccessTokenRequired

    fun applySettings(settings: Settings) {
        val current = state
        val loggedOut = settings.getBoolean(VKAuthKeys.LOGGED_OUT) == true
        val storedToken = if (loggedOut) "" else settings.getString(VKAuthKeys.TOKEN).orEmpty()
        val storedAgent = settings.getString(VKAuthKeys.USER_AGENT)?.takeIf { it.isNotBlank() }
            ?: current.userAgent
        if (storedToken == current.token && storedAgent == current.userAgent) return
        stateRef.set(
            current.copy(
                token = storedToken,
                userAgent = storedAgent,
                userId = if (storedToken.isBlank()) "" else settings.getString(VKAuthKeys.USER_ID).orEmpty(),
                userName = if (storedToken.isBlank()) "" else settings.getString(VKAuthKeys.USER_NAME).orEmpty(),
                musicDeviceId = settings.getString(VKAuthKeys.MUSIC_DEVICE_ID).orEmpty()
            )
        )
    }

    fun restoreFromUser(user: User, settings: Settings) {
        if (settings.getBoolean(VKAuthKeys.LOGGED_OUT) == true) {
            stateRef.set(VKAuthState(userAgent = state.userAgent))
            return
        }
        val current = state
        val extras = user.extras
        val restoredToken = extras[VKAuthKeys.TOKEN]?.takeIf { it.isNotBlank() }
            ?: settings.getString(VKAuthKeys.TOKEN).orEmpty()
        val restoredAgent = extras[VKAuthKeys.USER_AGENT]?.takeIf { it.isNotBlank() }
            ?: settings.getString(VKAuthKeys.USER_AGENT)?.takeIf { it.isNotBlank() }
            ?: current.userAgent
        val restored = current.copy(
            token = restoredToken,
            userAgent = restoredAgent,
            userId = user.id,
            userName = user.name,
            userCover = (user.cover as? NetworkRequestImageHolder)?.request?.url,
            validationSid = "",
            validationType = "",
            captchaSid = "",
            captchaImg = "",
            captchaSuccessTokenRequired = false
        )
        stateRef.set(restored)
        if (restoredToken.isNotBlank()) persist(settings, restored)
    }

    fun logout(settings: Settings?) {
        val reset = VKAuthState(userAgent = state.userAgent)
        stateRef.set(reset)
        settings?.let {
            persist(it, reset)
            it.putBoolean(VKAuthKeys.LOGGED_OUT, true)
        }
    }

    fun requireToken(): String {
        val value = state.token
        if (value.isBlank()) throw ClientException.LoginRequired()
        return value
    }

    /** Сбрасывает токен и возвращает id пользователя для [ClientException.Unauthorized]. */
    fun onUnauthorized(): String {
        val id = state.userId
        stateRef.set(state.copy(token = "", userId = "", userName = "", userCover = null))
        return id
    }

    fun currentUser(): User? {
        val current = state
        if (current.token.isBlank()) return null
        return User(
            id = current.userId.ifBlank { "0" },
            name = current.userName.ifBlank { "VK Music" },
            cover = current.userCover?.toImageHolder()
        )
    }

    private fun persist(settings: Settings, state: VKAuthState) {
        settings.putString(VKAuthKeys.TOKEN, state.token.takeIf { it.isNotBlank() })
        settings.putString(VKAuthKeys.USER_ID, state.userId.takeIf { it.isNotBlank() })
        settings.putString(VKAuthKeys.USER_NAME, state.userName.takeIf { it.isNotBlank() })
        settings.putString(VKAuthKeys.USER_AGENT, state.userAgent)
        settings.putString(VKAuthKeys.MUSIC_DEVICE_ID, state.musicDeviceId.takeIf { it.isNotBlank() })
        settings.putBoolean(VKAuthKeys.LOGGED_OUT, false)
    }

    suspend fun loginWithPassword(
        settings: Settings,
        login: String,
        password: String,
        code: String?,
        captchaAnswer: String?,
        clientId: String = VKConfig.CLIENT_ID,
        clientSecret: String = VKConfig.CLIENT_SECRET,
        clientUserAgent: String? = null
    ): User {
        val trimmedCode = code?.trim()?.takeIf { it.isNotEmpty() }
        val trimmedCaptcha = captchaAnswer?.trim()?.takeIf { it.isNotEmpty() }
        val agent = clientUserAgent?.takeIf { it.isNotBlank() } ?: state.userAgent
        if (agent != state.userAgent) stateRef.set(state.copy(userAgent = agent))
        val body = FormBody.Builder()
            .add("grant_type", "password")
            .add("client_id", clientId)
            .add("client_secret", clientSecret)
            .add("username", login.trim())
            .add("password", password)
            .add("scope", "audio,offline")
            .add("2fa_supported", "1")
            .add("force_sms", "1")
            .add("v", VKConfig.API_VERSION)
            .apply {
                if (trimmedCode != null) add("code", trimmedCode)
                if (trimmedCaptcha != null) {
                    val current = state
                    when {
                        current.captchaSid.isNotBlank() -> {
                            add("captcha_sid", current.captchaSid)
                            add("captcha_key", trimmedCaptcha)
                        }
                        current.captchaSuccessTokenRequired -> add("success_token", trimmedCaptcha)
                    }
                }
            }
            .build()
        val request = Request.Builder()
            .url(VKConfig.AUTH_URL)
            .header("User-Agent", state.userAgent)
            .post(body)
            .build()
        val result = executeJson(request)
        val root = result.first
            ?: throw VKAuthException(result.second ?: "Не удалось выполнить запрос авторизации.")

        val accessToken = root.string("access_token")
        if (!accessToken.isNullOrBlank()) {
            return completeLogin(settings, accessToken, root.string("user_id").orEmpty())
        }

        when (root.string("error")) {
            "need_validation" -> {
                val sid = root.string("validation_sid").orEmpty()
                val type = root.string("validation_type").orEmpty()
                stateRef.set(
                    state.copy(
                        validationSid = sid,
                        validationType = type,
                        captchaSid = "",
                        captchaImg = "",
                        captchaSuccessTokenRequired = false
                    )
                )
                if (sid.isNotBlank()) runCatching { requestValidationCode(sid) }
                if (trimmedCode != null) {
                    throw VKAuthException("VK не принял код. Введите новый код в поле «Код 2FA/SMS».")
                }
                val hint = when (type) {
                    "2fa_app" -> "код из приложения-аутентификатора"
                    "2fa_callreset" -> "последние 4 цифры входящего звонка"
                    else -> "код из SMS"
                }
                throw VKAuthException("VK требует подтверждение. Введите $hint в поле «Код 2FA/SMS» и войдите снова.")
            }

            "invalid_request" -> throw VKAuthException("Неверный код подтверждения. Попробуйте снова.")

            "need_captcha" -> {
                val sid = root.string("captcha_sid").orEmpty()
                val img = root.string("captcha_img").orEmpty()
                val redirect = root.string("redirect_uri").orEmpty()
                stateRef.set(
                    state.copy(
                        validationSid = "",
                        validationType = "",
                        captchaSid = sid,
                        captchaImg = img,
                        captchaSuccessTokenRequired = redirect.isNotBlank()
                    )
                )
                val hint = when {
                    trimmedCaptcha != null && img.isNotBlank() ->
                        "VK не принял капчу. Откройте $img и введите текст заново."
                    trimmedCaptcha != null && redirect.isNotBlank() ->
                        "VK не принял капчу. Откройте $redirect и вставьте новый success_token."
                    img.isNotBlank() ->
                        "Откройте изображение капчи: $img и введите текст в поле «Капча», затем войдите снова."
                    redirect.isNotBlank() ->
                        "Откройте $redirect, решите капчу и вставьте success_token в поле «Капча»."
                    else -> "Попробуйте войти через WebView — там капча решается на странице VK."
                }
                throw VKAuthException(
                    "Требуется капча. $hint",
                    img.takeIf { it.isNotBlank() } ?: redirect.takeIf { it.isNotBlank() }
                )
            }

            "invalid_client" -> throw VKAuthException("Неверный логин или пароль.")

            "9;Flood control" -> {
                val description = root.string("error_description")
                throw VKAuthException(
                    description?.let { "VK ограничил вход по паролю: $it" }
                        ?: "Слишком много попыток входа по паролю. Войдите через WebView или по токену."
                )
            }

            else -> {
                if (root.string("error_type") == "password_bruteforce_attempt") {
                    throw VKAuthException("Слишком много неудачных попыток входа.")
                }
                val message = root.string("error_description") ?: root.string("error") ?: "неизвестная ошибка"
                throw VKAuthException("Не удалось войти: $message")
            }
        }
    }

    suspend fun loginWithToken(settings: Settings, token: String, userAgent: String?): User {
        val cleanToken = token.trim()
        if (cleanToken.isBlank()) throw VKAuthException("Укажите access_token.")
        val agent = userAgent?.trim()?.takeIf { it.isNotBlank() } ?: state.userAgent
        stateRef.set(
            state.copy(
                token = cleanToken,
                userAgent = agent,
                validationSid = "",
                captchaSid = "",
                captchaSuccessTokenRequired = false
            )
        )
        val profile = fetchProfile(cleanToken, agent)
        if (profile == null) {
            stateRef.set(state.copy(token = "", userId = "", userName = "", userCover = null))
            throw VKAuthException(
                "Не удалось проверить токен: VK отклонил авторизацию (код 5) или нет соединения с API."
            )
        }
        val completed = state.copy(
            token = cleanToken,
            userAgent = agent,
            userId = profile.id,
            userName = profile.name,
            userCover = profile.cover
        )
        stateRef.set(completed)
        persist(settings, completed)
        return completed.toUser()
    }

    suspend fun loginWithOAuthCode(
        settings: Settings,
        code: String,
        host: String = "oauth.vk.com"
    ): User {
        val cleanCode = code.trim()
        if (cleanCode.isBlank()) throw VKAuthException("VK не вернул код авторизации.")
        println("VKMUSIC-DIAG exchange code length=${cleanCode.length} host=$host")
        val primary = if (host.contains("vk.ru")) {
            VKConfig.ACCESS_TOKEN_URL_RU
        } else {
            VKConfig.ACCESS_TOKEN_URL
        }
        val secondary = if (primary == VKConfig.ACCESS_TOKEN_URL_RU) {
            VKConfig.ACCESS_TOKEN_URL
        } else {
            VKConfig.ACCESS_TOKEN_URL_RU
        }
        var lastError: VKAuthException? = null
        for (endpoint in listOf(primary, secondary).distinct()) {
            val redirectUri = if (endpoint == VKConfig.ACCESS_TOKEN_URL_RU) {
                VKConfig.REDIRECT_URI_RU
            } else {
                VKConfig.REDIRECT_URI
            }
            try {
                return exchangeOAuthCode(settings, cleanCode, endpoint, redirectUri)
            } catch (error: VKAuthException) {
                lastError = error
                println("VKMUSIC-DIAG exchange endpoint failed: $endpoint ${error.message}")
            }
        }
        throw lastError ?: VKAuthException("Не удалось обменять код на токен.")
    }

    private suspend fun exchangeOAuthCode(
        settings: Settings,
        code: String,
        endpoint: String,
        redirectUri: String
    ): User {
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", VKConfig.CLIENT_ID)
            .addQueryParameter("client_secret", VKConfig.CLIENT_SECRET)
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("code", code)
            .addQueryParameter("v", VKConfig.API_VERSION)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", state.userAgent)
            .get()
            .build()
        val result = executeJson(request)
        val root = result.first
            ?: throw VKAuthException(result.second ?: "Не удалось обменять код на токен.")
        val accessToken = root.string("access_token")
        if (accessToken.isNullOrBlank()) {
            val description = root.string("error_description") ?: root.string("error")
            println("VKMUSIC-DIAG exchange failed: ${root.string("error") ?: description}")
            throw VKAuthException(
                "VK не выдал токен: ${description ?: "неизвестная ошибка"}"
            )
        }
        println("VKMUSIC-DIAG exchange ok")
        return completeLogin(settings, accessToken, root.string("user_id").orEmpty())
    }

    suspend fun startMusicPhoneLogin(settings: Settings, phone: String): String {
        val normalized = phone.trim()
        if (normalized.isBlank()) throw VKAuthException("Укажите номер телефона.")
        val current = state
        if (current.musicSid.isNotBlank() && current.musicPhone == normalized) {
            return "Введите код из ${validationPlace(current.musicValidationType)} " +
                "в поле «Код» и отправьте форму входа ещё раз."
        }
        val deviceId = java.util.UUID.randomUUID().toString()
        val anonRoot = postMusicForm(
            VKConfig.ANON_TOKEN_URL,
            mapOf(
                "client_id" to VKConfig.MUSIC_CLIENT_ID,
                "client_secret" to VKConfig.MUSIC_CLIENT_SECRET,
                "device_id" to deviceId,
                "api_id" to VKConfig.MUSIC_API_ID
            )
        ).checkMusic("анонимный токен")
        val anonToken = anonRoot.string("token")
            ?: throw VKAuthException("VK Music не выдал анонимный токен.")
        val validateRoot = postMusicForm(
            "https://api.vk.com/method/auth.validatePhone",
            mapOf(
                "access_token" to anonToken,
                "device_id" to deviceId,
                "phone" to normalized,
                "supported_ways" to "push,email",
                "sak_version" to VKConfig.MUSIC_SAK_VERSION,
                "v" to VKConfig.MUSIC_API_VERSION,
                "api_id" to VKConfig.MUSIC_API_ID
            )
        ).checkMusic("отправка кода")
        val response = validateRoot.objectOrNull("response")
            ?: throw VKAuthException("VK Music не подтвердил отправку кода.")
        val sid = response.string("sid")
            ?: throw VKAuthException("VK Music не вернул sid подтверждения.")
        val validationType = response.string("validation_type").orEmpty()
        stateRef.set(
            state.copy(
                musicDeviceId = deviceId,
                musicAnonToken = anonToken,
                musicSid = sid,
                musicPhone = normalized,
                musicValidationType = validationType
            )
        )
        return "Код отправлен ${validationPlace(validationType)}. " +
            "Введите его в поле «Код» и отправьте форму входа ещё раз."
    }

    private fun validationPlace(type: String): String = when (type) {
        "push" -> "в приложение VK"
        "email" -> "на почту"
        "sms" -> "по SMS"
        else -> "в VK"
    }

    private suspend fun postMusicForm(url: String, fields: Map<String, String>): JsonObject {
        val form = FormBody.Builder()
            .apply { fields.forEach { (key, value) -> add(key, value) } }
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", VKConfig.MUSIC_USER_AGENT)
            .post(form)
            .build()
        val (root, error) = executeJson(request)
        return root ?: throw VKAuthException(error ?: "Ошибка запроса VK Music.")
    }

    private fun JsonObject.checkMusic(action: String): JsonObject {
        val error = objectOrNull("error")
        if (error != null) {
            val code = error.int("error_code") ?: 0
            val message = error.string("error_msg") ?: "неизвестная ошибка"
            throw VKAuthException("VK Music ($action): $message (код $code)")
        }
        return this
    }

    suspend fun finishMusicPhoneLogin(
        settings: Settings,
        phone: String,
        password: String,
        code: String
    ): User {
        val normalized = phone.trim()
        val current = state
        if (current.musicSid.isBlank() || current.musicPhone != normalized) {
            throw VKAuthException("Сначала запросите код: отправьте форму без поля «Код».")
        }
        val confirmRoot = postMusicForm(
            "https://api.vk.com/method/auth.validatePhoneConfirm",
            mapOf(
                "access_token" to current.musicAnonToken,
                "code" to code.trim(),
                "phone" to normalized,
                "device_id" to current.musicDeviceId,
                "sak_version" to VKConfig.MUSIC_SAK_VERSION,
                "can_skip_password" to "0",
                "v" to VKConfig.MUSIC_API_VERSION,
                "api_id" to VKConfig.MUSIC_API_ID,
                "sid" to current.musicSid
            )
        ).checkMusic("подтверждение кода")
        val confirm = confirmRoot.objectOrNull("response")
            ?: throw VKAuthException("VK Music не подтвердил код.")
        val confirmedSid = confirm.string("sid") ?: current.musicSid
        val profileObject = confirm.objectOrNull("profile")
        val confirmedUserId = profileObject?.long("id")?.toString()
        val confirmedName = listOfNotNull(
            profileObject?.string("first_name"),
            profileObject?.string("last_name")
        ).joinToString(" ").trim()
        val confirmedPhoto = profileObject?.string("photo_200")
        println("VKMUSIC-DIAG confirm profile keys=${profileObject?.keys}")
        val has2fa = profileObject?.boolean("has_2fa") == true
        val silentRoot = postMusicForm(
            VKConfig.MUSIC_OAUTH_TOKEN_URL,
            mapOf(
                "sid" to confirmedSid,
                "grant_type" to "phone_confirmation_sid",
                "username" to normalized,
                "password" to password,
                "2fa_supported" to if (has2fa) "1" else "0",
                "supported_ways" to "push,email",
                "anonymous_token" to current.musicAnonToken,
                "device_id" to current.musicDeviceId,
                "v" to VKConfig.MUSIC_API_VERSION,
                "api_id" to VKConfig.MUSIC_API_ID,
                "sak_version" to VKConfig.MUSIC_SAK_VERSION
            )
        ).checkMusic("получение silent_token")
        val silentToken = silentRoot.string("silent_token")
            ?: throw VKAuthException("VK Music не выдал silent_token.")
        val silentUuid = silentRoot.string("silent_token_uuid")
            ?: throw VKAuthException("VK Music не выдал silent_token_uuid.")
        val checkedRoot = postMusicForm(
            VKConfig.MUSIC_CHECK_SILENT_TOKEN_URL,
            mapOf(
                "token" to silentToken,
                "uuid" to silentUuid,
                "anonymous_token" to current.musicAnonToken,
                "v" to VKConfig.MUSIC_API_VERSION,
                "device_id" to current.musicDeviceId,
                "api_id" to VKConfig.MUSIC_API_ID,
                "sak_version" to VKConfig.MUSIC_SAK_VERSION
            )
        ).checkMusic("проверка silent_token")
        val finalSilent = checkedRoot.string("silent_token")
            ?: throw VKAuthException("VK Music не подтвердил silent_token.")
        val finalUuid = checkedRoot.string("silent_token_uuid") ?: silentUuid
        val tokenUrl = VKConfig.MOOSIC_TOKEN_URL.toHttpUrl().newBuilder()
            .addQueryParameter("device_id", current.musicDeviceId)
            .addQueryParameter("device_os", "android")
            .addQueryParameter("uuid", finalUuid)
            .addQueryParameter("silent_token", finalSilent)
            .build()
        val request = Request.Builder()
            .url(tokenUrl)
            .header("User-Agent", VKConfig.MUSIC_USER_AGENT)
            .get()
            .build()
        val (tokenRoot, tokenError) = executeJson(request)
        val root = tokenRoot ?: throw VKAuthException(tokenError ?: "Нет ответа VK Music.")
        root.checkMusic("получение аудио-токена")
        println("VKMUSIC-DIAG moosic token keys=${root.keys}")
        val accessToken = root.string("access_token")
            ?: throw VKAuthException("VK Music не выдал аудио-токен.")
        val tokenUserId = root.string("user_id") ?: confirmedUserId
        val audioUserId = probeMusicUserId(accessToken, current.musicDeviceId)
        val fetchedProfile = fetchProfile(accessToken, VKConfig.MUSIC_USER_AGENT)
        val fallbackId = audioUserId ?: tokenUserId
        val profile = fetchedProfile ?: if (!fallbackId.isNullOrBlank()) {
            VKProfile(
                id = fallbackId,
                name = confirmedName.ifBlank { "VK Music" },
                cover = confirmedPhoto
            )
        } else {
            null
        }
        if (profile == null) {
            stateRef.set(
                state.copy(
                    musicDeviceId = "",
                    musicAnonToken = "",
                    musicSid = "",
                    musicPhone = "",
                    musicValidationType = ""
                )
            )
            throw VKAuthException(
                "Аудио-токен получен, но VK не отдал профиль. Запросите новый код и попробуйте снова."
            )
        }
        val completed = state.copy(
            token = accessToken,
            userAgent = VKConfig.MUSIC_USER_AGENT,
            userId = profile.id,
            userName = profile.name,
            userCover = profile.cover,
            musicDeviceId = current.musicDeviceId,
            musicAnonToken = "",
            musicSid = "",
            musicPhone = "",
            musicValidationType = ""
        )
        stateRef.set(completed)
        persist(settings, completed)
        return completed.toUser()
    }

    suspend fun loginWithWebToken(settings: Settings, token: String, userIdFromUrl: String): User {
        val cleanToken = token.trim()
        if (cleanToken.isBlank()) throw VKAuthException("VK не вернул access_token.")
        // Web-клиент VK выдаёт токен для браузерного клиента.
        val agent = VKConfig.BROWSER_USER_AGENT
        stateRef.set(state.copy(token = cleanToken, userAgent = agent))
        val profile = fetchProfile(cleanToken, agent)
            ?: userIdFromUrl.takeIf { it.isNotBlank() }?.let { VKProfile(it, "VK $it", null) }
            ?: run {
                stateRef.set(state.copy(token = "", userId = "", userName = ""))
                throw VKAuthException("Не удалось получить профиль VK по выданному токену.")
            }
        val completed = state.copy(
            token = cleanToken,
            userAgent = agent,
            userId = profile.id,
            userName = profile.name,
            userCover = profile.cover
        )
        stateRef.set(completed)
        persist(settings, completed)
        return completed.toUser()
    }

    private suspend fun completeLogin(settings: Settings, accessToken: String, responseUserId: String): User {
        val agent = state.userAgent
        val profile = fetchProfile(accessToken, agent)
        val id = profile?.id?.takeIf { it.isNotBlank() } ?: responseUserId
        val completed = state.copy(
            token = accessToken,
            userId = id,
            userName = profile?.name ?: "VK Music",
            userCover = profile?.cover,
            validationSid = "",
            validationType = "",
            captchaSid = "",
            captchaImg = "",
            captchaSuccessTokenRequired = false
        )
        stateRef.set(completed)
        persist(settings, completed)
        return completed.toUser()
    }

    private suspend fun requestValidationCode(sid: String) {
        val url = (VKConfig.API_BASE + "auth.validatePhone").toHttpUrl().newBuilder()
            .addQueryParameter("sid", sid)
            .addQueryParameter("v", VKConfig.API_VERSION)
            .addQueryParameter("https", "1")
            .addQueryParameter("lang", VKConfig.LANG)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", state.userAgent)
            .get()
            .build()
        runCatching { httpClient.newCall(request).await().close() }
    }

    private suspend fun probeMusicUserId(token: String, deviceId: String): String? {
        for (method in listOf("audio.get", "audio.getPlaylists")) {
            val builder = (VKConfig.API_BASE + method).toHttpUrl().newBuilder()
                .addQueryParameter("access_token", token)
                .addQueryParameter("v", VKConfig.MUSIC_API_VERSION)
                .addQueryParameter("count", "1")
                .addQueryParameter("extended", "1")
                .addQueryParameter("api_id", VKConfig.MUSIC_API_ID)
            if (deviceId.isNotBlank()) builder.addQueryParameter("device_id", deviceId)
            val request = Request.Builder()
                .url(builder.build())
                .header("User-Agent", VKConfig.MUSIC_USER_AGENT)
                .get()
                .build()
            val (root, error) = executeJson(request)
            if (root == null) {
                println("VKMUSIC-DIAG $method probe error=$error")
                continue
            }
            val vkError = root.objectOrNull("error")
            if (vkError != null) {
                println(
                    "VKMUSIC-DIAG $method probe VK error=" +
                        "${vkError.int("error_code")}: ${vkError.string("error_msg")}"
                )
                continue
            }
            val items = root["response"]?.asJsonObjects().orEmpty()
            val ownerId = items.firstOrNull()?.long("owner_id")?.toString()
            if (!ownerId.isNullOrBlank()) {
                println("VKMUSIC-DIAG $method owner_id=$ownerId")
                return ownerId
            }
        }
        return null
    }

    private suspend fun fetchProfile(token: String, userAgent: String): VKProfile? {
        val url = (VKConfig.API_BASE + "users.get").toHttpUrl().newBuilder()
            .addQueryParameter("access_token", token)
            .addQueryParameter("v", VKConfig.API_VERSION)
            .addQueryParameter("fields", "photo_200")
            .addQueryParameter("https", "1")
            .addQueryParameter("lang", VKConfig.LANG)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .get()
            .build()
        val (root, error) = executeJson(request)
        if (root == null) {
            println("VKMUSIC-DIAG profile request error=$error")
            return null
        }
        val vkError = root.objectOrNull("error")
        if (vkError != null) {
            println(
                "VKMUSIC-DIAG profile VK error=" +
                    "${vkError.int("error_code")}: ${vkError.string("error_msg")}"
            )
            return null
        }
        val firstUser = root.arrayOrNull("response")?.firstOrNull() as? JsonObject
            ?: return null
        val id = firstUser.long("id")?.toString() ?: firstUser.string("id") ?: return null
        val name = listOfNotNull(firstUser.string("first_name"), firstUser.string("last_name"))
            .joinToString(" ")
            .trim()
            .ifBlank { firstUser.string("screen_name") ?: "VK $id" }
        return VKProfile(id, name, firstUser.string("photo_200"))
    }

    private suspend fun executeJson(request: Request): Pair<JsonObject?, String?> {
        return try {
            httpClient.newCall(request).await().use { response ->
                val bodyText = response.body?.string().orEmpty()
                val root = runCatching { json.parseToJsonElement(bodyText) as? JsonObject }.getOrNull()
                when {
                    root != null -> root to null
                    !response.isSuccessful -> null to "HTTP ${response.code}: ${bodyText.take(200)}"
                    else -> null to "Пустой ответ VK"
                }
            }
        } catch (error: Exception) {
            null to (error.message ?: "Сетевая ошибка")
        }
    }
}
