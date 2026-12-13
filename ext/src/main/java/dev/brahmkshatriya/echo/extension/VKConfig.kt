package dev.brahmkshatriya.echo.extension

/**
 * Константы, общие для авторизации и работы с VK API.
 *
 * Авторизация выполняется под официальный Android-клиент (Kate Mobile),
 * так как методы `audio.*` недоступны сторонним приложениям.
 */
object VKConfig {
    const val API_BASE = "https://api.vk.com/method/"
    const val AUTH_URL = "https://oauth.vk.com/token"
    const val API_VERSION = "5.131"
    const val LANG = "ru"

    const val CLIENT_ID = "2685278"
    const val CLIENT_SECRET = "lxhD8OD7dMsqtXIm5IUY"

    const val DEFAULT_USER_AGENT =
        "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)"

    const val VK_ANDROID_USER_AGENT =
        "VKAndroidApp/4.13.1-1206 (Android 4.4.3; SDK 19; armeabi; ; ru)"

    const val VK_ADMIN_CLIENT_ID = "6121396"
    const val VK_ADMIN_CLIENT_SECRET = "0p70HD16QQYM3HMc9QQM"
    const val VK_ADMIN_USER_AGENT =
        "VKAndroidApp/7.7-12206 (Android 11; SDK 30; arm64-v8a; samsung SM-G960F; ru; 1280x720)"

    const val VK_IPHONE_CLIENT_ID = "3140623"
    const val VK_IPHONE_CLIENT_SECRET = "VeWdmVclDCtn6ihuP1nt"
    const val VK_IPHONE_USER_AGENT = "VKAndroidApp/8.78 (iPhone; iOS 16.7.2; Scale/3.00)"

    const val VK_ANDROID_CLIENT_ID = "2274003"
    const val VK_ANDROID_CLIENT_SECRET = "hHbZxrka2uZ6jB1inYsH"
    const val VK_ANDROID9_USER_AGENT =
        "VKAndroidApp/9.10-13456 (Android 13; SDK 33; arm64-v8a; google Pixel 6; ru; 2400x1080)"

    data class PasswordClient(
        val id: String,
        val secret: String,
        val userAgent: String,
        val title: String
    )

    val passwordClients: Map<String, PasswordClient> = mapOf(
        "password" to PasswordClient(
            CLIENT_ID, CLIENT_SECRET, DEFAULT_USER_AGENT, "Kate Mobile"
        ),
        "password_vk_admin" to PasswordClient(
            VK_ADMIN_CLIENT_ID, VK_ADMIN_CLIENT_SECRET, VK_ADMIN_USER_AGENT, "VK Admin"
        ),
        "password_vk_iphone" to PasswordClient(
            VK_IPHONE_CLIENT_ID, VK_IPHONE_CLIENT_SECRET, VK_IPHONE_USER_AGENT, "VK iPhone"
        ),
        "password_vk_android" to PasswordClient(
            VK_ANDROID_CLIENT_ID, VK_ANDROID_CLIENT_SECRET, VK_ANDROID9_USER_AGENT, "VK Android"
        )
    )

    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    const val REDIRECT_URI = "https://oauth.vk.com/blank.html"
    const val REDIRECT_URI_RU = "https://oauth.vk.ru/blank.html"
    const val ACCESS_TOKEN_URL = "https://oauth.vk.com/access_token"
    const val ACCESS_TOKEN_URL_RU = "https://oauth.vk.ru/access_token"

    // Web-клиент VK. По данным сторонних VK Music клиентов (2026)
    // только его implicit-flow токен сохраняет доступ к audio.*.
    const val WEB_CLIENT_ID = "6287487"
    const val WEB_SCOPE = "1073737727"

    // VK Music (moosic) client — даёт аудио-токен через телефон+код.
    const val MUSIC_CLIENT_ID = "6767438"
    const val MUSIC_CLIENT_SECRET = "ppBOmwQYYOMGulmaiPyK"
    const val MUSIC_API_ID = "6767438"
    const val MUSIC_API_VERSION = "5.209"
    const val MUSIC_SAK_VERSION = "1.107"
    const val MUSIC_USER_AGENT = "SAK_1.107(com.uma.musicvk)/6.1.229-10477"

    const val ANON_TOKEN_URL = "https://api.vk.com/oauth/get_anonym_token"
    const val MUSIC_OAUTH_TOKEN_URL = "https://api.vk.com/oauth/token"
    const val MUSIC_CHECK_SILENT_TOKEN_URL = "https://api.vk.com/oauth/check_silent_token"
    const val MOOSIC_TOKEN_URL = "https://api.moosic.io/oauth/vkconnect/vk/token"

    /**
     * OAuth implicit-flow web-клиента VK.
     * Токен приходит во фрагменте (`#access_token=...`), который Echo
     * получает из URL навигации WebView.
     */
    const val WEB_LOGIN_URL =
        "https://oauth.vk.com/authorize?client_id=$WEB_CLIENT_ID&scope=$WEB_SCOPE" +
            "&redirect_uri=$REDIRECT_URI&display=mobile&response_type=token&revoke=1&v=$API_VERSION"

    /** Пары «название в настройках» — «значение User-Agent». */
    val userAgents: List<Pair<String, String>> = listOf(
        "Kate Mobile (рекомендуется)" to DEFAULT_USER_AGENT,
        "VK для Android" to VK_ANDROID_USER_AGENT,
        "Браузер (Chrome)" to BROWSER_USER_AGENT
    )
}
