# VK Music для Echo

Расширение музыкального плеера [Echo](https://github.com/brahmkshatriya/echo), которое
позволяет слушать музыку из ВКонтакте: медиатеку, поиск, рекомендации, плейлисты,
альбомы и тексты песен.

Расширение работает с официальными клиентскими методами `audio.*` VK API.
Публичный доступ к этим методам для сторонних приложений закрыт, поэтому
используется клиентская OAuth-авторизация официальных мобильных приложений VK
(Kate Mobile, VK Admin, VK iPhone, VK Android) и подмена `User-Agent`.

## Функции расширения

### Авторизация

- **Вход по логину и паролю** — OAuth-запрос к `https://oauth.vk.com/token`
  (логика `TokenReceiver` из `vkpymusic`, портированная на Kotlin).
  Доступны четыре формы входа: **Kate Mobile**, **VK Admin**, **VK iPhone** и
  **VK Android**. Если VK ограничил вход для одного клиента
  (`9;Flood control`), попробуйте другую форму — ограничение действует на пару
  «аккаунт + client_id». На практике VK Android работает, когда Kate Mobile
  заблокирован.
- **Двухфакторная аутентификация (2FA/SMS)** — при ответе VK `need_validation`
  расширение вызывает `auth.validatePhone` и показывает подсказку: код нужно
  ввести в поле «Код 2FA/SMS» и отправить форму входа ещё раз.
- **Капча** — поддерживаются оба варианта VK:
  - классическая капча `captcha_sid` + `captcha_img`: ссылка на картинку
    показывается в сообщении, ответ вводится в поле «Капча»;
  - VK ID капча через `redirect_uri` + `success_token`.
- **Вход по готовому токену** — отдельная форма входа и поля в настройках
  (`access_token`, `user_agent`). Подходит токен Kate Mobile с правами
  `audio` и `offline`.
- **Хранение сессии** — `access_token`, `user_id`, `user_name` и `user_agent`
  сохраняются в настройках Echo и восстанавливаются при следующем запуске.
- **Выход из аккаунта** — очищает токен и сессию; флаг выхода сохраняется,
  поэтому после перезапуска приложения сессия не восстанавливается.
- **Проверка токена** — кнопка в настройках выполняет `users.get`.
- **Обработка ошибки 5** (`User authorization failed`) — сессия сбрасывается,
  Echo переводит пользователя на экран входа.

> Вход через WebView/VK ID и токен VK Music (`moosic`) не используются:
> VK отклоняет веб-клиент с ошибкой `Unknown method passed [3]`, а токен
> `api.moosic.io` не принимается `api.vk.com` (`invalid access_token [5]`).

### Главная страница

- **«Моя музыка»** — первые треки пользователя (`audio.get`).
- **«Популярное»** — `audio.getPopular`.
- **«Рекомендации»** — `audio.getRecommendations`.

### Поиск

- Поиск треков по тексту (`audio.search`) с поддержкой `offset` и `count`.
- Поиск исполнителей (`audio.searchArtists`) — карточки с фото и переходом на страницу артиста.
- Поиск плейлистов (`audio.searchPlaylists`).
- Поиск альбомов (`audio.searchAlbums`).
- Секции «Исполнители», «Треки», «Плейлисты» и «Альбомы» загружаются
  параллельно; кнопка «Ещё» продолжает выдачу с нужным offset.
- Страница исполнителя: `audio.getArtistById`, треки `audio.getAudiosByArtist`
  и альбомы `audio.getAlbumsByArtist`; треки показываются вертикальным списком.

### Медиатека пользователя

- Список треков пользователя (`audio.get`).
- Список плейлистов пользователя (`audio.getPlaylists`).
- На странице библиотеки сначала идут плейлисты, затем треки.
- Просмотр всех треков открывается единым вертикальным списком с подгрузкой
  страниц (без повторяющихся горизонтальных секций «Мои треки»).
- Добавление трека в медиатеку (`audio.add`).
- Удаление трека из медиатеки (`audio.delete`).
- Проверка, сохранён ли трек (кеш медиатеки + флаг `in_library`).

### Воспроизведение и метаданные

- Маппинг ответа VK в модель `Track` Echo: ID, название, артисты, длительность,
  обложка максимального разрешения, альбом, explicit-флаг, дата.
- Качество и битрейт трека отображаются в подзаголовке (например, `320 kbps`)
  и в выборе качества; учитываются `is_hq`, `bitrate` и варианты `audio_streams`
  (`flac`, `mp3`, `aac`, `aac_low`, `hls_ts`, `hls_range`, `dash`).
- Получение актуальной ссылки через `audio.getById` перед воспроизведением
  с передачей `access_key` и проверкой соответствия owner/audio id.
- Поддержка прямых MP3-ссылок (`Streamable.SourceType.Progressive`), FLAC и HLS
  (`.m3u8` → `Streamable.SourceType.HLS`).
- Передача `User-Agent` в заголовках запроса к CDN и опционально
  `Referer`/`Origin`.
- Если VK не вернул `url` или вернул ошибку `201`, трек помечается как
  недоступный / показывается понятное сообщение вместо краша.

### Плейлисты, альбомы и тексты

- Загрузка треков плейлиста (`audio.get` c `owner_id`, `album_id`, `access_key`).
- Загрузка треков альбома.
- Получение текста песни (`audio.getLyrics`) по `audio_id` с `access_key`
  (fallback на старый `lyrics_id`); поддерживаются `text`, `lyrics.text`
  (строка или массив строк) и синхронизированные `lyrics.timestamps`.
- Ссылки для «Поделиться» на трек, плейлист и альбом VK.

### Настройки расширения

| Настройка | Ключ | Описание |
|---|---|---|
| Информация об аккаунте | `account_info` | Текущий пользователь или «не выполнен вход» |
| Выйти из аккаунта | `logout` | Очищает токен и сессию |
| Проверить токен | `check_token` | Проверка через `users.get` |
| Access token | `access_token` | Ручной токен (fallback) |
| User-Agent для токена | `user_agent` | Kate Mobile / VK Admin / VK iPhone / VK Android / Browser |
| Обновлять ссылку перед воспроизведением | `refresh_url` | `audio.getById` перед запуском |
| Отправлять Referer в CDN | `send_referer` | Заголовки `Referer`/`Origin` |

Если VK запросил 2FA или капчу, в настройках также появляется информационный
пункт с подсказкой, что нужно заполнить на экране входа.

## Реализованные клиенты Echo

- `ExtensionClient` — базовый клиент расширения.
- `LoginClient.CustomInput` — вход по логину/паролю (4 клиента VK) и по токену.
- `HomeFeedClient` — главная лента.
- `SearchFeedClient` — поиск.
- `LibraryFeedClient` — медиатека.
- `TrackClient` — загрузка трека и аудиопотока.
- `PlaylistClient` — плейлисты и их треки.
- `AlbumClient` — альбомы и их треки.
- `ArtistClient` — карточки исполнителей, треки и альбомы артиста.
- `LyricsClient` — тексты песен.
- `SaveClient` — добавление/удаление трека в медиатеку.
- `ShareClient` — ссылки на элементы VK.
- `SettingsChangeListenerClient` — применение настроек и ручного токена.

## Структура проекта

```text
ext/src/main/java/dev/brahmkshatriya/echo/extension/
├── VKMusicExtension.kt      # главный класс, интерфейсы Echo, настройки и вход
├── VKConfig.kt              # client_id/secret, User-Agent, версия API, OAuth URL
├── VKAuthManager.kt         # сессия, логин/пароль, 2FA, капча, токен, logout
├── VKApiService.kt          # вызовы api.vk.com, троттлинг и обработка ошибок
├── VKParser.kt              # маппинг JSON VK → Track/Playlist/Album/Lyrics
├── VKJson.kt                # JSON-хелперы и VKPage
├── VKLibraryRepository.kt   # кеш медиатеки, добавление/удаление треков
├── RateLimiter.kt           # ≤ 3 запросов в секунду
├── VKExceptions.kt          # VKApiException / VKAuthException
└── clients/
    ├── VKHomeFeedClient.kt
    ├── VKSearchFeedClient.kt
    ├── VKLibraryFeedClient.kt
    ├── VKTrackClient.kt
    ├── VKArtistClient.kt
    └── VKMediaClient.kt
```

## Сборка и проверка

Требования: JDK 17, Gradle Wrapper (уже в репозитории), Android SDK
(compileSdk 36). Укажите путь к SDK в `local.properties` (файл не коммитится):

```properties
sdk.dir=C:/Users/<user>/AppData/Local/Android/Sdk
```

Либо задайте переменную окружения `ANDROID_HOME`.

```bash
# Юнит-тесты расширения
./gradlew :ext:test

# Тень-JAR расширения (тот же код, что попадает в .eapk)
./gradlew :ext:shadowJar

# Полная сборка (нужен Android SDK)
./gradlew build
```

### Живые тесты VK

Тесты в `ExtensionUnitTest`, которым нужен реальный аккаунт, пропускаются,
если не задан токен:

```bash
# Windows (PowerShell)
$env:VK_ACCESS_TOKEN="ваш_токен"
./gradlew :ext:test
```

Токен должен иметь права `audio` и `offline`. Тесты проверяют поиск, главную
ленту, медиатеку, получение трека и аудиопотока.

## Метаданные расширения

Настраиваются в [`gradle.properties`](gradle.properties):

```properties
extType=music
extId=vkmusic
extClass=VKMusicExtension
extIconUrl=https://commons.wikimedia.org/wiki/Special:FilePath/VK.com-logo.svg?width=512
extName=VK Music
extDescription=Слушайте музыку из ВКонтакте...
extAuthor=MYZT3RY
extRepoUrl=https://github.com/MYZT3RY/echo-vk-music-extension
extUpdateUrl=https://api.github.com/repos/MYZT3RY/echo-vk-music-extension/releases
```

`extDescription` хранится в виде Unicode-escape (`\u...`): Gradle читает
`gradle.properties` как ISO-8859-1, поэтому обычная кириллица превращается в
«кракозябры» в манифесте расширения.

Перед публикацией замените `extAuthor`, `extRepoUrl` и `extUpdateUrl` на свои.
`extUpdateUrl` должен указывать на GitHub Releases API — тогда Echo сможет
проверять обновления.

## Релизы

В репозитории есть workflow [`build.yml`](.github/workflows/build.yml). Он
собирает подписанный `.eapk` и создаёт GitHub Release при пуше в `main` или
`master`.

Для работы workflow в настройках репозитория нужно:

1. Открыть **Settings → Actions → General → Workflow permissions** и выбрать
   **Read and write permissions** (workflow также запрашивает `contents: write`).
2. Сгенерировать keystore для подписи релизов. Файл не коммитится — он уже
   исключён в `.gitignore`:
   ```bash
   keytool -genkeypair -v \
     -keystore release-key.jks \
     -alias key0 \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -storepass <PASSWORD> -keypass <PASSWORD> \
     -dname "CN=MYZT3RY, OU=Echo, O=VK Music, C=RU"
   ```
3. Получить base64 keystore. Windows PowerShell:
   ```powershell
   [Convert]::ToBase64String(
     [IO.File]::ReadAllBytes("release-key.jks")
   ) | Set-Content KEYSTORE_B64.txt
   ```
   Linux/macOS: `base64 -w0 release-key.jks > KEYSTORE_B64.txt`.
4. Добавить в **Settings → Secrets and variables → Actions** два секрета:
   - `KEYSTORE_B64` — содержимое `KEYSTORE_B64.txt`;
   - `PASSWORD` — пароль keystore и ключа (`<PASSWORD>` из команды выше).
5. Сохранить пароль в надёжном месте: без него нельзя выпускать обновления
   поверх уже установленного расширения.

После пуша в `main`/`master` workflow соберёт подписанный `.eapk` и создаст
GitHub Release. Тег — `v<короткий-хеш-коммита>`, описание — сообщение коммита,
артефакт — `vkmusic-<хеш>.eapk`.

## Ограничения и предостережения

- VK API `audio.*` не является публичным для сторонних приложений. Расширение
  использует клиентскую авторизацию официальных мобильных приложений VK;
  аккаунт может быть ограничен со стороны VK.
- VK может временно заблокировать вход **по паролю** (`9;Flood control`,
  часто с HTTP 401). Ограничение действует на пару «аккаунт + client_id»:
  переключитесь на другую форму входа (VK Android/VK Admin/VK iPhone) или
  используйте ручной `access_token` от Kate Mobile.
- Вход через WebView/VK ID не используется: VK отклоняет веб-клиент с ошибкой
  `Unknown method passed [3]`. Токен VK Music (`api.moosic.io`) также не
  подходит для `api.vk.com` (`invalid access_token [5]`).
- В стандартном `LoginClient.CustomInput` Echo нельзя показать картинку капчи
  внутри формы. Расширение показывает ссылку на изображение в сообщении и
  принимает ответ в поле «Капча»; 2FA-код вводится в поле «Код 2FA/SMS».
- Пароль не сохраняется. В настройках сохраняются только токен, user id,
  имя и User-Agent.
- Ручной токен хранится в настройках Echo. Используйте его на свой риск и
  не публикуйте логи с токеном.
- VK может вернуть ошибку `201`, пустой `url` или `need_captcha` для отдельных
  методов. Такие случаи обрабатываются сообщением, без падения приложения.
- Часть треков недоступна по регионам/правам; кнопка сохранения работает
  только для треков (`audio.add`/`audio.delete`), не для плейлистов.

## Лицензия и благодарности

Проект использует шаблон `echo-extension-template` и Echo SDK. Логика VK API
портирована по мотивам [`issamansur/vkpymusic`](https://github.com/issamansur/vkpymusic).


