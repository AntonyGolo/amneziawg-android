# Повторная аутентификация при входе в приложение (App Lock)

Реализовано для Android-приложения (`ui`), пакет `org.amnezia.awg`.

## Как работает

- **Холодный старт.** Если в `GoloAiAccount` сохранён токен сессии, при старте процесса
  (`Application.onCreate` → `AppLock.onProcessStart`) приложение считается заблокированным.
  `MainActivity` вместо списка туннелей открывает `LockActivity`. Без сессии поведение прежнее
  (обычный экран приложения, вход — в `AccountActivity`).
- **Возврат из фона.** `AppLockCallbacks` (регистрируется в `Application.onCreate`) считает
  запущенные Activity. Когда приложение уходит в фон, запоминается время; при возврате, если
  прошло больше 5 минут (`AppLockPolicy.BACKGROUND_TIMEOUT_MS`), приложение блокируется и
  `LockActivity` открывается поверх текущего экрана.
- **Явная блокировка.** Кнопка «Заблокировать приложение» в разделе «Безопасность входа» на
  экране «Аккаунт».
- **Разблокировка.**
  1. «Использовать биометрию» — системный `BiometricPrompt`
     (`Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL`): отпечаток/лицо либо
     PIN/графический ключ/пароль устройства. Приложение получает только результат
     «успех/ошибка», биометрические данные не хранятся и не передаются.
  2. PIN приложения (4–6 цифр) — вводится с экранной цифровой клавиатуры под рядом из 6
     точек; подтверждение — кнопкой с галочкой. Настраивается в разделе
     «Безопасность входа» на экране «Аккаунт» (кнопка «Установить PIN» / «Сменить PIN» /
     «Удалить PIN»).
  3. «Забыли PIN?» / «Войти заново» — выход из аккаунта и переход на экран входа
     (`AccountActivity`); PIN-хеш и состояние блокировки при этом очищаются.
- **Защищённый контент.** Пока приложение заблокировано, `LockActivity` перекрывает текущий
  экран и перехватывает кнопку «Назад» (сворачивает задачу). Никакие данные не показываются до
  успешного подтверждения.

## PIN приложения: правила и хранение

- 4–6 цифр; запрещены очевидные комбинации: одинаковые цифры (`0000`, `111111`), последовательности
  (`1234`, `4321`, `123456`), повтор блока (`1212`, `123123`), частые PIN (`2580`, `6969`, …),
  4-значные годы (`19xx`, `20xx`). Правила — `lock/PinPolicy.kt`.
- Хранится только соль (16 байт) и PBKDF2-хеш (120 000 итераций, 256 бит; HMAC-SHA256, на
  Android < 8.0 — HMAC-SHA1) в `EncryptedSharedPreferences` (AES-256-GCM, ключ в Android Keystore).
  Открытый PIN не сохраняется, не пишется в логи и не передаётся по сети.
- **Блокировка после ошибок** (`lock/PinLockout.kt`, состояние хранится вместе с PIN-хешем):
  5 неверных попыток → пауза 30 секунд, затем 1 минута, затем 5 минут (дальше — всегда 5 минут).
  На время паузы ввод PIN отключён и показывается обратный отсчёт; попытки не сбрасывают таймер.
  После успешного ввода сбрасываются только счётчик неудачных попыток; шкала пауз сбрасывается
  при выходе из аккаунта (или удалении PIN).
- **Выход из аккаунта** (`GoloAiAccount.logout`) очищает PIN-хеш, состояние блокировки и флаг
  блокировки приложения.

## Разрешения и манифест

- Добавлено `<uses-permission android:name="android.permission.USE_BIOMETRIC" />`
  (используется `androidx.biometric`, зависимость уже была в проекте).
- `LockActivity` объявлена как `exported="false"`, `excludeFromRecents="true"`,
  тема `AppTheme.NoActionBar`.

## Тексты (RU/EN)

Строки экрана блокировки и раздела безопасности — в `ui/src/main/res/values/strings.xml` (EN) и
`values-ru/strings.xml` (RU), префикс `lock_`. Названия кнопок по ТЗ: «Подтвердите вход»,
«Использовать биометрию», «Ввести PIN», «Войти заново» / «Забыли PIN?».

## Файлы

Новые:
- `ui/src/main/java/org/amnezia/awg/lock/PinPolicy.kt` — правила PIN
- `ui/src/main/java/org/amnezia/awg/lock/PinHasher.kt` — PBKDF2-хеширование с солью
- `ui/src/main/java/org/amnezia/awg/lock/PinLockout.kt` — лимит попыток и задержки
- `ui/src/main/java/org/amnezia/awg/lock/AppLockPolicy.kt` — когда блокировать
- `ui/src/main/java/org/amnezia/awg/lock/AppLockStore.kt` — шифрованное хранилище PIN-хеша и состояния блокировки
- `ui/src/main/java/org/amnezia/awg/lock/AppLock.kt` — состояние блокировки в процессе
- `ui/src/main/java/org/amnezia/awg/lock/AppLockCallbacks.kt` — отслеживание фона/возврата
- `ui/src/main/java/org/amnezia/awg/lock/AppLockBiometric.kt` — системный `BiometricPrompt`
- `ui/src/main/java/org/amnezia/awg/activity/LockActivity.kt` — экран подтверждения личности

Изменены:
- `ui/src/main/java/org/amnezia/awg/Application.kt` — инициализация `AppLock` и регистрация callbacks
- `ui/src/main/java/org/amnezia/awg/activity/MainActivity.kt` — не показывать основной экран до разблокировки
- `ui/src/main/java/org/amnezia/awg/activity/AccountActivity.kt` — раздел «Безопасность входа» (PIN, «Заблокировать приложение»)
- `ui/src/main/java/org/amnezia/awg/util/GoloAiAccount.kt` — очистка PIN и блокировки при выходе
- `ui/src/main/AndroidManifest.xml` — разрешение `USE_BIOMETRIC`, `LockActivity`
- `ui/src/main/res/values/strings.xml`, `values-ru/strings.xml` — строки `lock_*`

Тесты (`ui/src/test/java/org/amnezia/awg/lock/`):
- `PinPolicyTest` — допустимые PIN и отказ очевидных комбинаций
- `PinHasherTest` — проверка хеша, разные соли, неверный PIN
- `PinLockoutTest` — счётчик попыток, задержки 30 с / 1 мин / 5 мин, сброс
- `AppLockPolicyTest` — холодный старт, таймаут фона, отсутствие сессии

Запуск: `./gradlew :ui:testDebugUnitTest --tests "org.amnezia.awg.lock.*"`

## Известные ограничения

- Блокировка работает по сессии GOLOAi; если пользователь не вошёл в аккаунт, подтверждение
  личности не запрашивается (по ТЗ — обычный экран входа/работы без сессии).
- Если на устройстве не настроены ни биометрия, ни блокировка экрана, и PIN приложения не задан,
  экран блокировки сообщает об этом и предлагает войти заново (сброс через пароль аккаунта).
- Таймаут фона (5 минут) задан константой `AppLockPolicy.BACKGROUND_TIMEOUT_MS`.
