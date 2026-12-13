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

    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    const val REDIRECT_URI = "https://oauth.vk.com/blank.html"
    const val REDIRECT_URI_RU = "https://oauth.vk.ru/blank.html"
    const val ACCESS_TOKEN_URL = "https://oauth.vk.com/access_token"
    const val ACCESS_TOKEN_URL_RU = "https://oauth.vk.ru/access_token"

    /**
     * OAuth-страница входа через WebView Echo.
     *
     * Используется code-flow: VK возвращает `?code=...` в query-строке,
     * которую Echo может перехватить. Implicit-flow кладёт токен во фрагмент
     * (`#access_token=...`), а фрагмент в HTTP-запросах не передаётся,
     * поэтому из WebView Echo его прочитать нельзя.
     */
    const val WEB_LOGIN_URL =
        "https://oauth.vk.com/authorize?client_id=$CLIENT_ID&scope=audio,offline" +
            "&redirect_uri=$REDIRECT_URI&display=mobile&response_type=code&revoke=1&v=$API_VERSION"

    /** Пары «название в настройках» — «значение User-Agent». */
    val userAgents: List<Pair<String, String>> = listOf(
        "Kate Mobile (рекомендуется)" to DEFAULT_USER_AGENT,
        "VK для Android" to VK_ANDROID_USER_AGENT,
        "Браузер (Chrome)" to BROWSER_USER_AGENT
    )
}
