package dev.brahmkshatriya.echo.extension

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LoginClient
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.SaveClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.SettingsChangeListenerClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.WebViewRequest
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.models.User
import dev.brahmkshatriya.echo.common.providers.MessageFlowProvider
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.SettingCategory
import dev.brahmkshatriya.echo.common.settings.SettingItem
import dev.brahmkshatriya.echo.common.settings.SettingList
import dev.brahmkshatriya.echo.common.settings.SettingOnClick
import dev.brahmkshatriya.echo.common.settings.SettingSwitch
import dev.brahmkshatriya.echo.common.settings.SettingTextInput
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.brahmkshatriya.echo.extension.clients.VKHomeFeedClient
import dev.brahmkshatriya.echo.extension.clients.VKLibraryFeedClient
import dev.brahmkshatriya.echo.extension.clients.VKMediaClient
import dev.brahmkshatriya.echo.extension.clients.VKSearchFeedClient
import dev.brahmkshatriya.echo.extension.clients.VKTrackClient
import kotlinx.coroutines.flow.MutableSharedFlow
import okhttp3.OkHttpClient

/**
 * Расширение «VK Music» для плеера Echo.
 *
 * Возможности:
 * - вход по логину и паролю (OAuth Kate Mobile), WebView и готовому токену;
 * - главная страница: моя музыка, популярное, рекомендации;
 * - поиск треков, плейлистов и альбомов с пагинацией;
 * - медиатека: мои треки и плейлисты, добавление/удаление треков;
 * - воспроизведение MP3 и HLS с актуальным URL и нужными заголовками;
 * - тексты песен, плейлисты и альбомы.
 */
class VKMusicExtension internal constructor(
    private val httpClient: OkHttpClient
) : ExtensionClient, SettingsChangeListenerClient,
    LoginClient.CustomInput, LoginClient.WebView, HomeFeedClient,
    SearchFeedClient, LibraryFeedClient, TrackClient, PlaylistClient,
    AlbumClient, LyricsClient, SaveClient, ShareClient, MessageFlowProvider {

    constructor() : this(OkHttpClient())

    private lateinit var setting: Settings
    private var messageFlow: MutableSharedFlow<Message>? = null

    override fun setMessageFlow(messageFlow: MutableSharedFlow<Message>) {
        this.messageFlow = messageFlow
    }

    private suspend fun emitMessage(text: String) {
        messageFlow?.emit(Message(text))
    }

    internal val auth = VKAuthManager(httpClient)
    internal val api by lazy { VKApiService(auth, httpClient) }
    private val library by lazy { VKLibraryRepository(api, auth) }
    private val home by lazy { VKHomeFeedClient(api, auth) }
    private val search by lazy { VKSearchFeedClient(api, auth) }
    private val libraryFeed by lazy { VKLibraryFeedClient(api, auth, library) }
    private val trackClient by lazy { VKTrackClient(api, auth) { setting } }
    private val media by lazy { VKMediaClient(api) }

    override fun setSettings(settings: Settings) {
        setting = settings
        auth.applySettings(settings)
    }

    override suspend fun onInitialize() {
        auth.applySettings(setting)
    }

    override suspend fun onExtensionSelected() = Unit

    override suspend fun onSettingsChanged(settings: Settings, key: String?) {
        setting = settings
        if (key == VKAuthKeys.TOKEN &&
            settings.getString(VKAuthKeys.TOKEN).orEmpty().isNotBlank()
        ) {
            settings.putBoolean(VKAuthKeys.LOGGED_OUT, false)
        }
        auth.applySettings(settings)
    }

    override suspend fun getSettingItems(): List<Setting> {
        val account = mutableListOf<Setting>(
            SettingItem(
                title = "Аккаунт",
                key = "account_info",
                summary = when {
                    auth.token.isBlank() -> "Вы не вошли. Используйте экран входа или ручной токен ниже."
                    auth.userName.isNotBlank() -> "${auth.userName} (id ${auth.userId})"
                    else -> "Токен задан (id ${auth.userId.ifBlank { "неизвестен" }})"
                }
            )
        )
        if (auth.token.isNotBlank()) {
            account += SettingOnClick(
                title = "Выйти из аккаунта",
                key = "logout",
                summary = "Удалить сохранённые access_token, user_id и данные сессии"
            ) {
                auth.logout(setting)
                library.clear()
            }
        }
        account += SettingOnClick(
            title = "Проверить токен",
            key = "check_token",
            summary = "Проверить сохранённый токен через users.get"
        ) {
            val token = setting.getString(VKAuthKeys.TOKEN)?.trim().orEmpty()
            if (token.isBlank()) {
                throw VKAuthException("Укажите access_token в настройках или войдите заново.")
            }
            auth.loginWithToken(setting, token, setting.getString(VKAuthKeys.USER_AGENT))
        }
        if (auth.hasPendingValidation) {
            account += SettingItem(
                title = "Требуется код 2FA/SMS",
                key = "pending_validation",
                summary = "Откройте экран входа и заполните поле «Код 2FA/SMS»."
            )
        }
        if (auth.hasPendingCaptcha) {
            account += SettingItem(
                title = "Требуется капча",
                key = "pending_captcha",
                summary = auth.state.captchaImg.takeIf { it.isNotBlank() }
                    ?: "Откройте экран входа и заполните поле «Капча»."
            )
        }

        val agents = VKConfig.userAgents
        return listOf(
            SettingCategory(title = "Аккаунт", key = "account", items = account),
            SettingCategory(
                title = "Ручной токен",
                key = "manual_token",
                items = listOf(
                    SettingTextInput(
                        title = "Access token",
                        key = VKAuthKeys.TOKEN,
                        summary = "Альтернатива входу по паролю. Нужны права audio и offline."
                    ),
                    SettingList(
                        title = "User-Agent для токена",
                        key = VKAuthKeys.USER_AGENT,
                        summary = "Должен соответствовать клиенту, который выдал токен",
                        entryTitles = agents.map { it.first },
                        entryValues = agents.map { it.second },
                        defaultEntryIndex = 0
                    )
                )
            ),
            SettingCategory(
                title = "Воспроизведение",
                key = "playback",
                items = listOf(
                    SettingSwitch(
                        title = "Обновлять ссылку перед воспроизведением",
                        key = "refresh_url",
                        summary = "Запрашивать свежий url через audio.getById",
                        defaultValue = true
                    ),
                    SettingSwitch(
                        title = "Отправлять Referer в CDN",
                        key = "send_referer",
                        summary = "Некоторым CDN VK требуется заголовок Referer",
                        defaultValue = true
                    )
                )
            )
        )
    }

    private fun passwordForm(key: String, label: String) = LoginClient.Form(
        key = key,
        label = label,
        icon = LoginClient.InputField.Type.Username,
        inputFields = listOf(
            LoginClient.InputField(
                type = LoginClient.InputField.Type.Username,
                key = "login",
                label = "Логин, телефон или email",
                isRequired = true
            ),
            LoginClient.InputField(
                type = LoginClient.InputField.Type.Password,
                key = "password",
                label = "Пароль",
                isRequired = true
            ),
            LoginClient.InputField(
                type = LoginClient.InputField.Type.Number,
                key = "code",
                label = "Код 2FA/SMS (если требуется)",
                isRequired = false
            ),
            LoginClient.InputField(
                type = LoginClient.InputField.Type.Misc,
                key = "captcha",
                label = "Капча / success_token (если требуется)",
                isRequired = false
            )
        )
    )

    override val forms: List<LoginClient.Form> = listOf(
        passwordForm("password", "Логин и пароль (Kate Mobile)"),
        passwordForm("password_vk_admin", "Логин и пароль (VK Admin)"),
        passwordForm("password_vk_iphone", "Логин и пароль (VK iPhone)"),
        passwordForm("password_vk_android", "Логин и пароль (VK Android)"),
        LoginClient.Form(
            key = "music_phone",
            label = "VK Music: телефон и код",
            icon = LoginClient.InputField.Type.Number,
            inputFields = listOf(
                LoginClient.InputField(
                    type = LoginClient.InputField.Type.Misc,
                    key = "phone",
                    label = "Телефон (например +79991234567)",
                    isRequired = true
                ),
                LoginClient.InputField(
                    type = LoginClient.InputField.Type.Password,
                    key = "password",
                    label = "Пароль VK",
                    isRequired = true
                ),
                LoginClient.InputField(
                    type = LoginClient.InputField.Type.Number,
                    key = "code",
                    label = "Код из VK/почты (если уже запрошен)",
                    isRequired = false
                )
            )
        ),
        LoginClient.Form(
            key = "token",
            label = "Токен доступа",
            icon = LoginClient.InputField.Type.Misc,
            inputFields = listOf(
                LoginClient.InputField(
                    type = LoginClient.InputField.Type.Misc,
                    key = "token",
                    label = "access_token",
                    isRequired = true
                ),
                LoginClient.InputField(
                    type = LoginClient.InputField.Type.Misc,
                    key = "user_agent",
                    label = "User-Agent (необязательно)",
                    isRequired = false
                )
            )
        )
    )

    override suspend fun onLogin(key: String, data: Map<String, String?>): List<User> =
        when (key) {
            in setOf(
                "password",
                "password_vk_admin",
                "password_vk_iphone",
                "password_vk_android"
            ) -> {
                val client = VKConfig.passwordClients[key]
                    ?: VKConfig.passwordClients["password"]!!
                val login = data["login"]?.trim().orEmpty()
                val password = data["password"].orEmpty()
                if (login.isBlank() || password.isBlank()) {
                    throw VKAuthException("Укажите логин и пароль.")
                }
                listOf(
                    auth.loginWithPassword(
                        settings = setting,
                        login = login,
                        password = password,
                        code = data["code"],
                        captchaAnswer = data["captcha"],
                        clientId = client.id,
                        clientSecret = client.secret,
                        clientUserAgent = client.userAgent
                    )
                )
            }

            "token" -> {
                val token = data["token"]?.trim().orEmpty()
                if (token.isBlank()) throw VKAuthException("Укажите access_token.")
                val agent = data["user_agent"]?.trim()?.takeIf { it.isNotBlank() }
                if (agent != null) setting.putString(VKAuthKeys.USER_AGENT, agent)
                listOf(auth.loginWithToken(setting, token, agent))
            }

            "music_phone" -> {
                val phone = data["phone"]?.trim().orEmpty()
                val password = data["password"].orEmpty()
                val code = data["code"]?.trim()?.takeIf { it.isNotEmpty() }
                if (phone.isBlank()) throw VKAuthException("Укажите номер телефона.")
                if (password.isBlank()) throw VKAuthException("Укажите пароль VK.")
                if (code == null) {
                    throw VKAuthException(auth.startMusicPhoneLogin(setting, phone))
                }
                listOf(auth.finishMusicPhoneLogin(setting, phone, password, code))
            }

            else -> throw ClientException.NotSupported("login:$key")
        }

    override val webViewRequest = object : WebViewRequest.Headers<List<User>> {
        override val initialUrl = NetworkRequest(
            url = VKConfig.WEB_LOGIN_URL,
            headers = mapOf("User-Agent" to VKConfig.BROWSER_USER_AGENT)
        )

        // Web-клиент VK отдаёт access_token во фрагменте (#access_token=...).
        // Регексы привязаны к самому blank.html, чтобы не ловить
        // redirect_uri=https://oauth.vk.com/blank.html в URL VK ID.
        override val interceptUrlRegex =
            Regex("^https?://oauth\\.vk\\.(?:com|ru)/blank\\.html(?:[?#].*)?$")
        override val stopUrlRegex =
            Regex("^https?://oauth\\.vk\\.(?:com|ru)/blank\\.html[?#].*(?:access_token=|error=)")
        override val dontCache = true

        init {
            println("VKMUSIC-DIAG webview start url=${VKConfig.WEB_LOGIN_URL}")
        }

        override suspend fun onStop(requests: List<NetworkRequest>): List<User> {
            println("VKMUSIC-DIAG onStop total=${requests.size}")
            requests.map { it.url }
                .filter { it.contains("blank.html") || it.contains("oauth.vk.com") || it.contains("id.vk.com") }
                .forEach { println("VKMUSIC-DIAG req=${maskUrl(it)}") }
            val hrefs = requests.map { it.url }
            val href = hrefs.firstOrNull { it.contains("access_token=") }
                ?: hrefs.firstOrNull { it.contains("error=") }
            if (href == null) {
                emitMessage(
                    "VK не вернул access_token. Закройте WebView и войдите по токену."
                )
                return emptyList()
            }
            val token = ACCESS_TOKEN_REGEX.find(href)?.groupValues?.getOrNull(1)
            if (token.isNullOrBlank()) {
                val rawDescription = ERROR_DESCRIPTION_REGEX.find(href)
                    ?.groupValues?.getOrNull(1)
                val description = rawDescription?.let { decodeUrlPart(it) }
                val reason = description
                    ?: ERROR_REGEX.find(href)?.groupValues?.getOrNull(1)
                    ?: "неизвестная ошибка"
                emitMessage("VK отклонил вход через WebView: $reason")
                return emptyList()
            }
            val userId = USER_ID_REGEX.find(href)?.groupValues?.getOrNull(1).orEmpty()
            return try {
                listOf(auth.loginWithWebToken(setting, token, userId))
            } catch (error: Exception) {
                emitMessage(
                    "Не удалось войти через WebView: ${error.message ?: "неизвестная ошибка"}"
                )
                emptyList()
            }
        }

        private fun decodeUrlPart(value: String): String =
            runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }

    override fun setLoginUser(user: User?) {
        if (user != null) {
            auth.restoreFromUser(user, setting)
        } else {
            auth.applySettings(setting)
        }
    }

    override suspend fun getCurrentUser(): User? = auth.currentUser()

    override suspend fun loadHomeFeed(): Feed<Shelf> = home.loadHomeFeed()

    override suspend fun loadSearchFeed(query: String): Feed<Shelf> = search.loadSearchFeed(query)

    override suspend fun loadLibraryFeed(): Feed<Shelf> = libraryFeed.loadLibraryFeed()

    override suspend fun loadTrack(track: Track, isDownload: Boolean): Track =
        trackClient.loadTrack(track, isDownload)

    override suspend fun loadStreamableMedia(
        streamable: Streamable,
        isDownload: Boolean
    ): Streamable.Media = trackClient.loadStreamableMedia(streamable, isDownload)

    override suspend fun loadFeed(track: Track): Feed<Shelf>? = null

    override suspend fun loadPlaylist(playlist: Playlist): Playlist = media.loadPlaylist(playlist)

    override suspend fun loadTracks(playlist: Playlist): Feed<Track> = media.loadTracks(playlist)

    override suspend fun loadFeed(playlist: Playlist): Feed<Shelf>? = null

    override suspend fun loadAlbum(album: Album): Album = media.loadAlbum(album)

    override suspend fun loadTracks(album: Album): Feed<Track>? = media.loadTracks(album)

    override suspend fun loadFeed(album: Album): Feed<Shelf>? = null

    override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> =
        media.searchTrackLyrics(track)

    override suspend fun loadLyrics(lyrics: Lyrics): Lyrics = media.loadLyrics(lyrics)

    override suspend fun saveToLibrary(item: EchoMediaItem, shouldSave: Boolean) {
        val track = item as? Track
            ?: throw ClientException.NotSupported("save ${item::class.simpleName}")
        library.setSaved(track, shouldSave)
    }

    override suspend fun isItemSaved(item: EchoMediaItem): Boolean {
        val track = item as? Track ?: return false
        return library.isSaved(track)
    }

    override suspend fun onShare(item: EchoMediaItem): String = when (item) {
        is Track -> "https://vk.com/audio${item.id}"
        is Playlist -> playlistUrl(item)
        is Album -> albumUrl(item)
        else -> throw ClientException.NotSupported("share ${item::class.simpleName}")
    }

    private fun playlistUrl(playlist: Playlist): String {
        val ownerId = playlist.extras["owner_id"] ?: playlist.id.substringBefore('_')
        val playlistId = playlist.extras["playlist_id"] ?: playlist.id.substringAfterLast('_')
        val accessKey = playlist.extras["access_key"]?.takeIf { it.isNotBlank() }
        val suffix = accessKey?.let { "?access_key=$it" }.orEmpty()
        return "https://vk.com/music/playlist/${ownerId}_$playlistId$suffix"
    }

    private fun albumUrl(album: Album): String {
        val ownerId = album.extras["owner_id"] ?: album.id.substringBefore('_')
        val albumId = album.extras["album_id"] ?: album.id.substringAfterLast('_')
        return "https://vk.com/music/album/${ownerId}_$albumId"
    }

    companion object {
        private val ACCESS_TOKEN_REGEX = Regex("[#?&]access_token=([^&]+)")
        private val USER_ID_REGEX = Regex("[#?&]user_id=([^&]+)")
        private val ERROR_REGEX = Regex("[#?&]error=([^&]+)")
        private val ERROR_DESCRIPTION_REGEX = Regex("[#?&]error_description=([^&]+)")
        private val SECRET_REGEX = Regex("(access_token|code|success_token)=([^&]+)")

        private fun maskUrl(url: String): String =
            url.replace(SECRET_REGEX, "$1=***")
    }
}



