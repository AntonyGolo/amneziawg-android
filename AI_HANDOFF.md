# GOLOAi Android Handoff

Документ предназначен для следующих ИИ-агентов, продолжающих работу над Android-приложением.

## Проект

- Репозиторий: `https://github.com/AntonyGolo/amneziawg-android.git`
- Ветка: `master`
- Локальный путь: `D:\OSPanel\OSPanel_6.5.1\OSPanel\home\amneziawg-android`
- Приложение: GOLOAi Android, fork AmneziaWG Android
- Основной backend: `http://157.22.205.217:32766`
- Основной production URL backend: `https://gup.goloai.ru` (nginx reverse proxy на сервере → `127.0.0.1:32766`)
- `DEFAULT_SERVER` в `GoloAiAccount.kt` указывает на `https://gup.goloai.ru`; `getServerUrl()` всегда возвращает его, поле URL в экране аккаунта скрыто (заголовок — «Аккаунт GOLOAi / VPN»)
- Production VPN panel работает за прокси GOLOAi на `/vpn`

## Последнее состояние

Последний commit на момент создания документа:

```text
79e8717 fix(ui): improve account entry and GOLOAi settings labels
```

Последние важные commits:

```text
79e8717 fix(ui): improve account entry and GOLOAi settings labels
78f26a3 feat(branding): add GOLOAi logos and description
e72564c fix(account): match production auth response
ee57836 fix(account): build screen without data binding layout
b03084e fix(account): expose last used tunnel update
7974706 fix(account): use server URL and bearer token
```

Рабочая директория должна быть чистой после последнего commit. Перед изменениями всегда выполнять:

```powershell
git status --short
git fetch origin master
git log -5 --oneline --decorate
```

## Реализованный функционал

### Авторизация

Файл:

```text
ui/src/main/java/org/amnezia/awg/util/GoloAiAccount.kt
```

Реализовано:

- сохранение server URL, token и username в `SharedPreferences`;
- POST `/api/auth/login`;
- Bearer token для последующих запросов;
- GET `/api/subscription/vpn-key`;
- GET `/api/subscription/entitlements`;
- поддержка production-ответа вида:

```json
{
  "success": true,
  "data": {
    "token": "...",
    "id": "...",
    "username": "...",
    "role": "user"
  }
}
```

APK поддерживает также старый формат ответа, где `token` находится на верхнем уровне.

### 2FA

`GoloAiAccount.login()` возвращает `LoginOutcome`:

- `LoginOutcome.Success(result)` — вход завершён, токен сохранён;
- `LoginOutcome.TwoFactorRequired(challenge, username, methods)` — сервер вернул `twoFactorRequired: true`, `challenge`, `twoFactorMethods`.

Подтверждение кода:

```kotlin
GoloAiAccount.verifyTwoFactor(context, serverUrl, challenge, code, useBackupCode = false)
```

Endpoints:

```http
POST /api/auth/2fa/verify
POST /api/auth/2fa/verify-backup-code
```

Body: `{ "challenge": "...", "code": "..." }`. Ответ `{ success: true, data: { token, username, role, ... } }`, токен сохраняется в `SharedPreferences`.

В `AccountActivity` после ответа `TwoFactorRequired` показываются поле кода, чекбокс «Использовать резервный код» и кнопка «Подтвердить код». После успешного подтверждения Activity закрывается так же, как при обычном входе.

`trustDevice` / `trustToken` в APK пока не используются.

### Экран аккаунта

Файл:

```text
ui/src/main/java/org/amnezia/awg/activity/AccountActivity.kt
```

Экран создаётся программно через `createContentView()`. XML layout для него намеренно удалён.

Причина: в проекте глобально включён Android Data Binding, а новый обычный layout вызывал ошибки AGP 8.13:

```text
Cannot read field "elmName" because "root" is null
layout file should've changed
```

Не возвращать `account_activity.xml` или `account_screen.xml` без отдельной проверки Data Binding.

Экран содержит:

- server URL;
- username;
- password;
- кнопку входа;
- кнопку получения и импорта VPN-ключа;
- кнопку выхода;
- статус авторизации.

После успешного входа:

- token сохраняется;
- показывается Toast;
- устанавливается `RESULT_OK`;
- вызывается `finish()`;
- пользователь возвращается в основное приложение.

### Импорт VPN

После получения конфига:

- конфиг парсится через `Config.parse`;
- создаётся tunnel;
- если tunnel уже существует, его конфиг обновляется;
- tunnel назначается последним использованным через:

```kotlin
Application.getTunnelManager().setLastUsedTunnel(tunnel)
```

В `TunnelManager.kt` добавлен публичный suspend-метод:

```kotlin
suspend fun setLastUsedTunnel(tunnel: ObservableTunnel?)
```

Причина отдельного метода: свойство `lastUsedTunnel` имеет `private set`.

### Брендинг

Приложение переименовано в `GOLOAi`.

Изменено:

- `app_name` в базовой локали;
- `app_name` в русской локали;
- `app_name` в Hindi локали;
- `android:description` в AndroidManifest;
- launcher icon;
- round launcher icon;
- TV/banner logo;
- заголовки создания tunnel и версии приложения в базовой и русской локали.

Ресурсы:

```text
ui/src/main/res/mipmap-ldpi/ic_launcher.png
ui/src/main/res/mipmap-mdpi/ic_launcher.png
ui/src/main/res/mipmap-hdpi/ic_launcher.png
ui/src/main/res/mipmap-xhdpi/ic_launcher.png
ui/src/main/res/mipmap-xxhdpi/ic_launcher.png
ui/src/main/res/mipmap-xxxhdpi/ic_launcher.png
ui/src/main/res/drawable-xhdpi/banner.png
```

Логотип в настройках (`@drawable/ic_icon`) — PNG в `drawable-ldpi..xxxhdpi` (копии launcher-иконок из квадратного SVG); старый вектор `drawable/ic_icon.xml` удалён.

Текст импорта (`import_disclaimer`) в базовой и русской локали указывает на `goloai.ru`; `VersionPreference` открывает `https://goloai.ru/`.

Исходные SVG пользователя:

```text
C:\Users\GOLO\Downloads\deepseek_svg_20261221_00aa51.svg
C:\Users\GOLO\Downloads\deepseek_svg_20261221_fa3ef9 (1).svg
```

### Домен и reverse proxy

- `https://gup.goloai.ru` → nginx на `157.22.205.217` → `http://127.0.0.1:32766`
- Конфиг: `/etc/nginx/sites-available/gup.goloai.ru.conf`
- Сертификат: Let's Encrypt (`certbot`, автопродление `certbot.timer`, webroot `/var/www/gup.goloai.ru`)

SVG содержали web CSS animation и не используются напрямую в Android resources. Для APK были подготовлены статические PNG.

### Кнопка аккаунта

Файл меню:

```text
ui/src/main/res/menu/main_activity.xml
```

Пункт аккаунта теперь отображается в toolbar с иконкой профиля:

```xml
android:icon="@drawable/ic_account"
app:showAsAction="always"
```

Иконка:

```text
ui/src/main/res/drawable/ic_account.xml
```

## Android Manifest

В `ui/src/main/AndroidManifest.xml` присутствуют:

- `android.permission.INTERNET`;
- `android.permission.ACCESS_NETWORK_STATE`;
- `android.permission.CAMERA`;
- `android:usesCleartextTraffic="true"`.

Cleartext разрешён только потому, что текущий production backend использует HTTP. Для production желательно перейти на HTTPS и убрать `usesCleartextTraffic`.

## Backend API contract

### Login

```http
POST /api/auth/login
Content-Type: application/json
```

Body:

```json
{
  "username": "user",
  "password": "password"
}
```

Ответ успешной авторизации обёрнут в `data`.

### Current user VPN key

```http
GET /api/subscription/vpn-key
Authorization: Bearer <token>
```

Endpoint требует авторизацию и активную подписку. При отсутствии активной подписки ожидается ошибка, а не выдача конфига.

### Entitlements

```http
GET /api/subscription/entitlements
Authorization: Bearer <token>
```

### Device endpoints

Для Android device-agent в backend также существуют:

```http
GET /api/device/entitlements
GET /api/device/vpn-key
```

Они используют device-secret auth и не являются текущим способом авторизации экрана аккаунта.

## GitHub Actions

Workflow:

```text
.github/workflows/build.yml
```

Для тестового APK:

- workflow: `Android build (signed AAB / debug APK)`;
- `target`: `debug_apk`;
- `ref`: `master`.

Ожидаемый artifact:

```text
debug-apk
ui-debug.apk
```

Workflow также сохраняет Gradle diagnostic log:

```text
gradle-diagnostic-<run_id>
build.log
```

Для release AAB нужны signing secrets. Для debug APK keystore не нужен.

## История проблем сборки

### Data Binding layout

Новый экран аккаунта несколько раз ломал сборку из-за Data Binding parser. Финальное решение: XML layout полностью удалён, экран создаётся программно.

Не возвращать XML layout без необходимости.

### Last used tunnel

Нельзя делать:

```kotlin
Application.getTunnelManager().lastUsedTunnel = tunnel
```

Setter приватный. Использовать:

```kotlin
Application.getTunnelManager().setLastUsedTunnel(tunnel)
```

### Auth response

Нельзя искать token только так:

```kotlin
root.optString("token")
```

Production API возвращает token в `root.data.token`.

### HTTP

При использовании текущего URL `http://157.22.205.217:32766` Android должен иметь `android:usesCleartextTraffic="true"`. Предпочтительное будущее решение: HTTPS.

## Известные ограничения

- 2FA login flow реализован (TOTP-код и резервный код), но без запоминания устройства (`trustDevice`/`trustToken`).
- Ошибка camera encoder была сознательно отложена по запросу пользователя.
- SVG-анимации в launcher не работают как animation; используются статические PNG.
- В некоторых локалях старые переводы всё ещё содержат слово `AmneziaWG`. Базовая и русская локали для основного брендинга обновлены.
- APK использует HTTP production endpoint, что небезопасно для публичного релиза без TLS.
- После смены launcher icon Android может кешировать старую иконку. Требуется переустановка APK или пересоздание launcher shortcut.

## Рекомендуемый следующий порядок

1. Запустить `debug_apk` workflow на последнем `master`.
2. Установить APK на тестовый смартфон.
3. Проверить вход пользователем без 2FA.
4. Проверить получение VPN-конфига пользователем с активной подпиской.
5. Проверить отказ `/api/subscription/vpn-key` при истёкшей подписке.
6. Проверить вход пользователем с включённой 2FA (TOTP и резервный код); при необходимости добавить `trustDevice`.
7. Перевести backend на HTTPS.
8. После этого убрать `android:usesCleartextTraffic`.
9. Отдельно вернуться к ошибке camera encoder.

## Команды проверки

```powershell
cd D:\OSPanel\OSPanel_6.5.1\OSPanel\home\amneziawg-android
git status --short
```

Проверка XML в PowerShell:

```powershell
$files = @(
  'ui/src/main/AndroidManifest.xml',
  'ui/src/main/res/menu/main_activity.xml',
  'ui/src/main/res/drawable/ic_account.xml',
  'ui/src/main/res/values/strings.xml',
  'ui/src/main/res/values-ru/strings.xml'
)
foreach ($file in $files) {
  $xml = New-Object System.Xml.XmlDocument
  $xml.Load((Join-Path (Get-Location) $file))
  Write-Output "XML OK $file"
}
```

Запуск GitHub Actions выполняется вручную через:

```text
https://github.com/AntonyGolo/amneziawg-android/actions/workflows/build.yml
```

Не включать в handoff-файлы пароли, API keys, signing secrets или содержимое `.env`.

## Диагностика DPI (z2k-detect на устройстве)

Новый экран `ui/src/main/java/org/amnezia/awg/activity/DiagnosticsActivity.kt` (пункт меню
«Диагностика DPI» в `MenuItems.kt`) — проверяет с устройства (точка зрения мобильного
оператора), режет ли соединение и каким способом, и подбирает приём обхода.

- Бинарник `z2k-detect` (Go, pure Go, статический) лежит в
  `ui/src/main/jniLibs/arm64-v8a/libz2k_detect.so` и `…/armeabi-v7a/libz2k_detect.so`.
  Имя `lib*.so` нужно, чтобы Android распаковал его в `nativeLibraryDir`, откуда разрешён
  `exec`; из app-data на Android 10+ запуск заблокирован.
- В `ui/build.gradle.kts` включено `packaging.jniLibs.useLegacyPackaging = true`, чтобы
  нативные библиотеки распаковывались (а не читались из APK).
- Обёртка `ui/src/main/java/org/amnezia/awg/z2k/Z2kDetect.kt`: `classify(ctx, target, hello)`
  запускает `libz2k_detect.so classify -json -hello <modern|legacy|both> <host[:port]>`,
  парсит JSON-`Result` (`verdict`, `reason`, `strategy`, `duration`, `notes`, `response`).
  Цель валидируется regex `^[a-zA-Z0-9.-]+(:[0-9]{1,5})?$` (порт 1–65535).
- `DiagnosticsActivity` — экран в стиле `SiteBaseActivity` (программный UI, без Data Binding):
  поле домена (по умолчанию `www.youtube.com`), выбор `hello` (modern/legacy/both),
  кнопка «Проверить», вердикт-бейдж, приём обхода и сырой JSON.
- `DiagnosticsActivity` объявлена в `AndroidManifest.xml` (`exported="false"`,
  parent `MainActivity`).

Проверка: `./gradlew :ui:compileDebugKotlin` проходит; `mergeDebugJniLibFolders` кладёт
`libz2k_detect.so` для arm64-v8a и armeabi-v7a. Полный APK собирается в GitHub Actions
(`ubuntu-latest`); локально на Windows нативный билд `tunnel` падает из-за `flock`/`cc`
в Makefile — это ограничение Windows-окружения, не кода.

