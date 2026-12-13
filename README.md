# VK Music для Echo

Расширение музыкального плеера [Echo](https://github.com/brahmkshatriya/echo), которое
позволяет слушать музыку из ВКонтакте: медиатеку, поиск, рекомендации, плейлисты,
альбомы и тексты песен.

Расширение работает с официальными клиентскими методами `audio.*` VK API под
Android-клиентом Kate Mobile. Публичный доступ к этим методам для сторонних
приложений закрыт, поэтому используются клиентская OAuth-авторизация и подмена
`User-Agent`.

## Функции расширения

### Авторизация

- **Вход по логину и паролю** — OAuth-запрос к `https://oauth.vk.com/token`
  (логика `TokenReceiver` из `vkpymusic`, портированная на Kotlin).
- **Двухфакторная аутентификация (2FA/SMS)** — при ответе VK `need_validation`
  расширение вызывает `auth.validatePhone` и показывает подсказку: код нужно
  ввести в поле «Код 2FA/SMS» и отправить форму входа ещё раз.
- **Капча** — поддерживаются оба варианта VK:
  - классическая капча `captcha_sid` + `captcha_img`: ссылка на картинку
    показывается в сообщении, ответ вводится в поле «Капча»;
  - VK ID капча через `redirect_uri` + `success_token`.
- **Вход через WebView** — OAuth code-flow на странице VK ID. VK возвращает
  `?code=...` в query-строке, расширение обменивает его на `access_token`
  через `https://oauth.vk.com/access_token`. Капча и 2FA решаются средствами
  самой страницы VK.
- **Вход по готовому токену** — отдельная форма входа и поля в настройках
  (`access_token`, `user_agent`).
- **Хранение сессии** — `access_token`, `user_id`, `user_name` и `user_agent`
  сохраняются в настройках Echo и восстанавливаются при следующем запуске.
- **Выход из аккаунта** — очищает токен и сессию; флаг выхода сохраняется,
  поэтому после перезапуска приложения сессия не восстанавливается.
- **Проверка токена** — кнопка в настройках выполняет `users.get`.
- **Обработка ошибки 5** (`User authorization failed`) — сессия сбрасывается,
  Echo переводит пользователя на экран входа.

### Главная страница

- **«Моя музыка»** — первые треки пользователя (`audio.get`).
- **«Популярное»** — `audio.getPopular`.
- **«Рекомендации»** — `audio.getRecommendations`.

### Поиск

- Поиск треков по тексту (`audio.search`) с поддержкой `offset` и `count`.
- Поиск плейлистов (`audio.searchPlaylists`).
- Поиск альбомов (`audio.searchAlbums`).
- Секции «Треки», «Плейлисты» и «Альбомы» загружаются параллельно;
  кнопка «Ещё» продолжает выдачу с нужным offset.

### Медиатека пользователя

- Список треков пользователя (`audio.get`).
- Список плейлистов пользователя (`audio.getPlaylists`).
- Добавление трека в медиатеку (`audio.add`).
- Удаление трека из медиатеки (`audio.delete`).
- Проверка, сохранён ли трек (кеш медиатеки + флаг `in_library`).

### Воспроизведение и метаданные

- Маппинг ответа VK в модель `Track` Echo: ID, название, артисты, длительность,
  обложка максимального разрешения, альбом, explicit-флаг, дата.
- Получение актуальной ссылки через `audio.getById` перед воспроизведением
  (можно отключить в настройках).
- Поддержка прямых MP3-ссылок (`Streamable.SourceType.Progressive`) и HLS
  (`.m3u8` → `Streamable.SourceType.HLS`).
- Передача `User-Agent` в заголовках запроса к CDN и опционально
  `Referer`/`Origin`.
- Если VK не вернул `url` или вернул ошибку `201`, трек помечается как
  недоступный / показывается понятное сообщение вместо краша.

### Плейлисты, альбомы и тексты

- Загрузка треков плейлиста (`audio.get` c `owner_id`, `album_id`, `access_key`).
- Загрузка треков альбома.
- Получение текста песни по `lyrics_id` (`audio.getLyrics`).
- Ссылки для «Поделиться» на трек, плейлист и альбом VK.

### Настройки расширения

| Настройка | Ключ | Описание |
|---|---|---|
| Информация об аккаунте | `account_info` | Текущий пользователь или «не выполнен вход» |
| Выйти из аккаунта | `logout` | Очищает токен и сессию |
| Проверить токен | `check_token` | Проверка через `users.get` |
| Access token | `access_token` | Ручной токен (fallback) |
| User-Agent для токена | `user_agent` | Kate Mobile / VK Android / Browser |
| Обновлять ссылку перед воспроизведением | `refresh_url` | `audio.getById` перед запуском |
| Отправлять Referer в CDN | `send_referer` | Заголовки `Referer`/`Origin` |

Если VK запросил 2FA или капчу, в настройках также появляется информационный
пункт с подсказкой, что нужно заполнить на экране входа.

## Реализованные клиенты Echo

- `ExtensionClient` — базовый клиент расширения.
- `LoginClient.WebView` — вход через OAuth-страницу VK.
- `LoginClient.CustomInput` — вход по логину/паролю и по токену.
- `HomeFeedClient` — главная лента.
- `SearchFeedClient` — поиск.
- `LibraryFeedClient` — медиатека.
- `TrackClient` — загрузка трека и аудиопотока.
- `PlaylistClient` — плейлисты и их треки.
- `AlbumClient` — альбомы и их треки.
- `LyricsClient` — тексты песен.
- `SaveClient` — добавление/удаление трека в медиатеку.
- `ShareClient` — ссылки на элементы VK.
- `SettingsChangeListenerClient` — применение настроек и ручного токена.
- `MessageFlowProvider` — сообщения о причинах неудачного входа через WebView.

## Структура проекта

```text
ext/src/main/java/dev/brahmkshatriya/echo/extension/
├── VKMusicExtension.kt      # главный класс, интерфейсы Echo, настройки и вход
├── VKConfig.kt              # client_id/secret, User-Agent, версия API, OAuth URL
├── VKAuthManager.kt         # сессия, логин/пароль, 2FA, капча, токен, WebView, logout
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
    └── VKMediaClient.kt
```

## Сборка и проверка

Требования: JDK 17, Gradle Wrapper (уже в репозитории). Для сборки `.eapk`
нужен Android SDK (compileSdk 36).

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

Перед публикацией замените `extAuthor`, `extRepoUrl` и `extUpdateUrl` на свои.
`extUpdateUrl` должен указывать на GitHub Releases API — тогда Echo сможет
проверять обновления.

## Релизы

В репозитории есть workflow [`build.yml`](.github/workflows/build.yml). Он
собирает подписанный `.eapk` и создаёт GitHub Release при пуше в `main` или
`master`.

Для работы workflow в настройках репозитория нужно:

1. Разрешить `Read & write permissions` для Actions.
2. Сгенерировать keystore.
3. Добавить секреты:
   - `KEYSTORE_B64` — keystore в base64;
   - `PASSWORD` — пароль keystore.

Релиз создаётся с тегом `v<короткий-хеш-коммита>`, а в описании релиза
указывается сообщение коммита. Артефакт лежит по пути
`vkmusic-<хеш>.eapk`.

## Ограничения и предостережения

- VK API `audio.*` не является публичным для сторонних приложений. Расширение
  использует клиентскую авторизацию под Kate Mobile; аккаунт может быть
  ограничен со стороны VK.
- VK может временно заблокировать вход **по паролю** (`9;Flood control`,
  часто с HTTP 401). В этом случае используйте вход через WebView или ручной
  `access_token`: VK сам рекомендует другой способ входа.
- В стандартном `LoginClient.CustomInput` Echo нельзя показать картинку капчи
  внутри формы. Расширение показывает ссылку на изображение в сообщении и
  принимает ответ в поле «Капча». Надёжнее входить через WebView — там капча
  и 2FA решаются на странице VK.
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


