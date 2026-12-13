# Техническое задание: Разработка расширения «VK Music» для плеера Echo

## 1. Контекст и стек проекта
* **База проекта:** Репозиторий инициализирован из официального шаблона `echo-extension-template` (Kotlin, Gradle Kotlin DSL, модули `:app` и `:ext`).
* **Целевой формат сборки:** `.eapk` (расширение для Android-плеера Echo).
* **Референсы для архитектуры Echo:**
  * Реализация клиентских интерфейсов, моделей и настроек: `LuftVerbot/echo-deezer-extension`, `ArjixWasTaken/echo-opensubsonic-extension`, `TheWinner02/echo-soundcloud-extension`.
* **Референс для логики VK API:**
  * `issamansur/vkpymusic` — портировать на Kotlin механизмы OAuth-авторизации (`TokenReceiver`), подмены `User-Agent` и вызова методов `audio.*` (`Service`).

## 2. Настройка конфигурации (`gradle.properties`)
Настроить метаданные расширения в файле `gradle.properties`:
* `extType=music`
* `extId=vkmusic` (без пробелов и спецсимволов)
* `extClass=<ваш_пакет>.VKMusicExtension`
* `extName=VK Music`
* `extDescription=Stream music from VKontakte`
* Настроить `extIcon`, `extAuthor`, `extRepoUrl` по аналогии с референсами.

## 3. Требования к авторизации (Портирование логики `TokenReceiver` из `vkpymusic`)
Поскольку публичный доступ к методам `audio.*` закрыт для сторонних приложений, необходимо реализовать клиентскую авторизацию в ВК под видом официального клиента (например, Kate Mobile или VK Android):

* **Способы входа (реализовать через интерфейсы `LoginClient` / `ExtensionClient` Echo):**
  1. **По логину и паролю:** Реализовать OAuth-запрос на `https://oauth.vk.com/token` (портировать логику `TokenReceiver` из `vkpymusic`). Обязательно предусмотреть обработку:
     * Двухфакторной аутентификации (2FA) — запрос кода подтверждения через UI Echo.
     * Капчи (`need_captcha`) — отображение картинки капчи и ввод текста пользователем.
  2. **По прямому токену (Fallback):** Добавить в настройки расширения (`Settings`) поле для ручного ввода `access_token` и выбора `User-Agent`, если пользователь получил токен сторонним способом.
* **Хранение сессии:** Использовать встроенное хранилище настроек/сессий Echo (`SharedPreferences` / `Settings` API из шаблона) для сохранения `access_token`, `user_id` и `user_agent`. Реализовать выход из аккаунта (Logout).

## 4. Реализация клиентских интерфейсов Echo (`:ext`)
Основной класс расширения (`VKMusicExtension`) должен реализовать стандартные интерфейсы `MusicClient` из SDK Echo (проверить доступные интерфейсы в модуле `ext` по аналогии с `echo-deezer-extension` и `echo-opensubsonic-extension`):

1. **`HomeFeedClient` (Главная страница):**
   * Секция «Моя музыка» (первые треки пользователя).
   * Секция «Популярное» (метод `audio.getPopular` — см. `service.get_popular` в `vkpymusic`).
   * Секция «Рекомендации» (метод `audio.getRecommendations`).
2. **`SearchClient` (Поиск):**
   * Поиск треков по текстовому запросу (`audio.search` — см. `service.search_songs_by_text` в `vkpymusic`) с поддержкой пагинации (`offset`, `count`).
   * Поиск плейлистов и альбомов (`audio.searchPlaylists` / `audio.searchAlbums`).
3. **`LibraryClient` (Медиатека пользователя):**
   * Получение списка аудиозаписей текущего пользователя (`audio.get` — см. `service.get_songs_by_userid` в `vkpymusic`).
   * Получение списка плейлистов пользователя (`audio.getPlaylists`).
   * Возможность добавления и удаления трека в медиатеку (`audio.add` / `audio.delete`).
4. **`TrackClient` / `StreamClient` (Воспроизведение и метаданные):**
   * Маппинг ответа VK API в модель `Track` плеера Echo (ID, название, артист, длительность, обложка из поля `album.thumb` максимального разрешения).
   * **Разрешение аудиопотока (`getStreamableAudio`):**
     * Получение актуального `url` трека (через `audio.getById` при необходимости).
     * Обработка форматов: VK отдает прямые `.mp3` или HLS-потоки (`.m3u8`). Убедиться, что ExoPlayer внутри Echo корректно воспроизводит переданный `Streamable` (указать правильный `Streamable.SourceType` — `Progressive` для MP3 или `HLS` для m3u8, а также передать `User-Agent` в заголовках запроса).
   * Загрузка текста песни (`LyricsClient`), если у трека присутствует `lyrics_id` (`audio.getLyrics`).

## 5. Сетевой слой и обработка ошибок
* **HTTP-клиент:** Использовать `OkHttp` или `Ktor` (в зависимости от того, что подключено в `build.gradle.kts` шаблона).
* **Заголовки:** Во всех запросах к `https://api.vk.com/method/*` передавать корректный `User-Agent` (соответствующий токену) и версию API (`v=5.131`).
* **Обработка ошибок VK API:**
  * Код `5` (`User authorization failed`) — сбрасывать состояние авторизации и просить пользователя войти заново.
  * Код `6` (`Too many requests per second`) — добавить простую задержку/троттлинг (не более 3 запросов в секунду).
  * Код `201` (`Access denied`) или пустой `url` у трека (изъят правообладателем) — корректно обрабатывать без краша приложения, отображая понятное сообщение об ошибке.

## 6. План действий для агента (Пошагово)
1. Изучить структуру файлов текущего шаблона (`ext/src/...`) и подключенные зависимости в `build.gradle.kts`.
2. Сверить точные названия интерфейсов и моделей (`Track`, `Playlist`, `Streamable`, `PagedData` и др.) с библиотекой Echo SDK, подключенной в проекте.
3. Реализовать `VKApiService` и `VKAuthManager` (портировав логику из `vkpymusic`).
4. Реализовать `VKMusicExtension`, подключив поиск, медиатеку, главную ленту и воспроизведение.
5. Написать или обновить базовые юнит-тесты в `ExtensionUnitTest` для проверки авторизации, поиска и получения ссылки на поток.
6. Проверить успешную сборку проекта командой `./gradlew build` (или сборку `.eapk`).
