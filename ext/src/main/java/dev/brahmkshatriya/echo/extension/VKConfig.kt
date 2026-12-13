package dev.brahmkshatriya.echo.extension

/**
 * Константы для авторизации и VK API.
 *
 * Для входа используются официальные мобильные клиенты VK. VK ограничивает
 * flood control по паре «аккаунт + client_id», поэтому при блокировке одного
 * клиента можно войти через другой.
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

    const val VK_ADMIN_CLIENT_ID = "6121396"
    const val VK_ADMIN_CLIENT_SECRET = "0p70HD16QQYM3HMc9QQM"
    const val VK_ADMIN_USER_AGENT =
        "VKAndroidApp/7.7-12206 (Android 11; SDK 30; arm64-v8a; samsung SM-G960F; ru; 1280x720)"

    const val VK_IPHONE_CLIENT_ID = "3140623"
    const val VK_IPHONE_CLIENT_SECRET = "VeWdmVclDCtn6ihuP1nt"
    const val VK_IPHONE_USER_AGENT = "VKAndroidApp/8.78 (iPhone; iOS 16.7.2; Scale/3.00)"

    const val VK_ANDROID_CLIENT_ID = "2274003"
    const val VK_ANDROID_CLIENT_SECRET = "hHbZxrka2uZ6jB1inYsH"
    const val VK_ANDROID_USER_AGENT =
        "VKAndroidApp/9.10-13456 (Android 13; SDK 33; arm64-v8a; google Pixel 6; ru; 2400x1080)"

    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** Пары «название в настройках» — «значение User-Agent». */
    val userAgents: List<Pair<String, String>> = listOf(
        "Kate Mobile" to DEFAULT_USER_AGENT,
        "VK Admin" to VK_ADMIN_USER_AGENT,
        "VK iPhone" to VK_IPHONE_USER_AGENT,
        "VK Android" to VK_ANDROID_USER_AGENT,
        "Браузер (Chrome)" to BROWSER_USER_AGENT
    )

    data class PasswordClient(
        val id: String,
        val secret: String,
        val userAgent: String
    )

    val passwordClients: Map<String, PasswordClient> = mapOf(
        "password" to PasswordClient(CLIENT_ID, CLIENT_SECRET, DEFAULT_USER_AGENT),
        "password_vk_admin" to PasswordClient(
            VK_ADMIN_CLIENT_ID, VK_ADMIN_CLIENT_SECRET, VK_ADMIN_USER_AGENT
        ),
        "password_vk_iphone" to PasswordClient(
            VK_IPHONE_CLIENT_ID, VK_IPHONE_CLIENT_SECRET, VK_IPHONE_USER_AGENT
        ),
        "password_vk_android" to PasswordClient(
            VK_ANDROID_CLIENT_ID, VK_ANDROID_CLIENT_SECRET, VK_ANDROID_USER_AGENT
        )
    )
}
