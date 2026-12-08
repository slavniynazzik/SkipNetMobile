# SkipNetMobile

Локальный MTProto‑прокси для Android, который помогает Telegram работать в
сетях с throttling и блокировками. Приложение принимает MTProto‑подключение от
Telegram на `127.0.0.1` и уводит трафик в дата‑центры Telegram через WebSocket,
используя Cloudflare как резервный транспорт.

Проект повторяет протокольное поведение [`Flowseal/tg-ws-proxy`](https://github.com/Flowseal/tg-ws-proxy)
v1.12.0, но написан заново на Kotlin + Jetpack Compose. Приложение **не является
VPN** и не расшифровывает переписку: MTProto остаётся зашифрованным end‑to‑end.

## Скриншоты

| Главная | Настройки |
| --- | --- |
| ![Главная](docs/screenshots/proxy.png) | ![Настройки](docs/screenshots/settings.png) |

| Логи | Информация |
| --- | --- |
| ![Логи](docs/screenshots/logs.png) | ![Информация](docs/screenshots/info.png) |

## Возможности

- obfuscated MTProto handshake, включая media (`-dc`) и test‑DC;
- транспорты abridged / intermediate / padded‑intermediate;
- прямое WebSocket‑подключение к `kws{dc}.web.telegram.org` с SNI и domain fronting;
- **Cloudflare fallback**: подключение к edge‑IP Cloudflare с нужным `kws`‑доменом
  в Host/SNI — работает даже при заблокированном DNS, DoH и TLS к Cloudflare;
- автоматический выбор `wss://` (443) или `ws://` (80): приложение ведёт
  статистику успехов и не тратит время на заблокированный транспорт;
- «липкий» fallback: после отказа прямой маршрут временно пропускается;
- нарастающие таймауты подключения (`3, 3, 5, 5, 10` с), как в upstream;
- **автообновление списка CF‑доменов** с GitHub (раз в сутки при запуске и
  вручную из «Параметров») с кэшем и несколькими зеркалами; обновление
  применяется к новым соединениям без перезапуска прокси;
- TCP fallback на IP дата‑центров;
- приём нескольких секретов: старая `tg://proxy`‑ссылка не вызывает вечный
  цикл ошибок handshake;
- foreground‑сервис с кнопкой остановки в уведомлении;
- журнал, статистика, настройки порта, маршрутов, CF‑доменов и секрета;
- тёмный интерфейс в стиле десктопного SkipNet, включая его фон с объёмными
  фигурами;

## Как это работает

```
Telegram ──MTProto (localhost)──▶ SkipNetMobile ──WebSocket──▶ Telegram DC
                                                   │
                                                   └─ fallback: Cloudflare (wss/ws)
                                                   └─ fallback: TCP :443
```

CF‑домены upstream — это A‑записи, указывающие на IP дата‑центров Telegram, а
SSL‑режим Cloudflare — «Flexible». Поэтому Cloudflare принимает запрос и идёт к
Telegram по HTTP; `ws://` на порту 80 — штатный транспорт, а не аварийный режим.

## Требования

- Android 8.0+ (minSdk 26);
- JDK 17 и Android SDK (platform 35, build‑tools 35.0.0) для сборки.

## Сборка

```powershell
git clone <repo-url>
cd SkipNetMobile
./gradlew :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

### Релизная сборка

```powershell
./gradlew :app:assembleRelease
```

Без настроенной подписи получится `app-release-unsigned.apk`. Чтобы собрать
подписанный APK, создайте keystore и файл `keystore.properties` в корне проекта
(он в `.gitignore`, в репозиторий не попадёт):

```properties
storeFile=release.jks
storePassword=...
keyAlias=skipnet
keyPassword=...
```

```powershell
keytool -genkeypair -v -keystore release.jks -alias skipnet `
  -keyalg RSA -keysize 2048 -validity 10000
```

После этого `assembleRelease` автоматически подпишет APK.

Тесты ядра (включая интеграционный round‑trip к реальному DC2; при отсутствии
сети тест пропускается):

```powershell
./gradlew :core:test
```

## Установка

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Использование

1. Откройте приложение и нажмите круглую кнопку запуска, разрешите уведомления.
2. Нажмите иконку «открыть» у ссылки (или «В Telegram») и подтвердите добавление
   прокси.
3. Оставьте приложение в фоне — прокси работает в foreground‑сервисе.

Порт по умолчанию — `1443`, секрет генерируется на устройстве. Ссылка выглядит
так:

```
tg://proxy?server=127.0.0.1&port=1443&secret=dd<32 hex>
```

При смене порта или секрета ссылку в Telegram нужно добавить заново.

## Безопасность и приватность

- приложение не является VPN и не перехватывает системный трафик;
- MTProto остаётся зашифрованным end‑to‑end; прокси только меняет транспорт;
- секрет и настройки хранятся локально в `SharedPreferences`;
- наружу уходят только соединения к Telegram DC и Cloudflare;
- при использовании `ws://` (порт 80) внешний WebSocket‑фрейминг не шифруется,
  но содержимое — по‑прежнему зашифрованный MTProto. TLS используется всегда,
  когда он доступен.

## Ограничения

- Fake TLS (`ee`‑секрет) не используется: он нужен для подключения к
  **внешнему** прокси через DPI, а локальный listener доступен только с самого
  телефона по loopback.
- Нет пула WebSocket‑соединений и HTTP/2‑мультиплексирования медиа: каждое
  клиентское подключение открывает собственный upstream.
- Список CF‑доменов обновляется из GitHub раз в сутки при запуске; если GitHub
  недоступен, остаётся кэш и встроенный список (домены со временем умирают).
- IPv6 listener не используется.
- Если оператор блокирует DNS, Cloudflare и прямой TCP одновременно, обход
  невозможен без внешнего VPN.

## Диагностика

Вкладка «Логи» показывает ключевые события: handshake, выбранный upstream,
ошибки подключения. Для подробного журнала включите debug‑логи в «Параметрах».

Типичные сообщения:

- `Неверный секрет или MTProto handshake` — в Telegram сохранена старая ссылка;
  добавьте текущую ссылку заново.
- `прямой WS недоступен, перехожу на fallback` — сеть блокирует прямой маршрут,
  используется Cloudflare.
- `TLS к Cloudflare заблокирован, перехожу на ws://` — оператор режет TLS к CF;
  приложение автоматически переходит на порт 80.
- `CF-домены обновлены: N шт.` — список с GitHub успешно применён.
- `CF-домены: GitHub недоступен, используется кэш` — сеть блокирует GitHub;
  можно добавить свои домены в «Параметрах».

## Структура проекта

```
app/    — Compose UI, foreground‑сервис, настройки
core/   — Kotlin/JVM движок прокси без Android‑зависимостей
  MtProtoCrypto.kt  — handshake, relay re‑encryption
  MsgSplitter.kt    — нарезка transport‑пакетов
  RawWebSocket.kt   — минимальный RFC 6455 клиент
  CfDomainUpdater.kt — загрузка/декодирование списка CF‑доменов
  Upstream.kt       — direct WS / Cloudflare / TCP fallback
  ProxyEngine.kt    — accept loop и bridge
```

## Лицензия и благодарности

Автор Android‑приложения — **slavniynazzik** (© 2026). Проект
распространяется под лицензией MIT — см. [LICENSE](LICENSE).

Протокольное поведение повторяет [`Flowseal/tg-ws-proxy`](https://github.com/Flowseal/tg-ws-proxy)
(MIT); исходный код написан заново. Идея Cloudflare‑фронтинга — из
[`Nekogram/WSProxy`](https://github.com/Nekogram/WSProxy). GPL‑код архивного
Android‑форка не использовался. Подробные атрибуции — в [NOTICE](NOTICE).

## Дисклеймер

Проект неофициальный и не связан с Telegram или Cloudflare. Используйте его в
соответствии с законодательством вашей страны и условиями вашего оператора.
