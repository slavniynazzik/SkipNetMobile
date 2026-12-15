# SkipNetMobile

[![Android CI](https://github.com/slavniynazzik/SkipNetMobile/actions/workflows/android.yml/badge.svg)](https://github.com/slavniynazzik/SkipNetMobile/actions/workflows/android.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Latest release](https://img.shields.io/github/v/release/slavniynazzik/SkipNetMobile)](https://github.com/slavniynazzik/SkipNetMobile/releases)

SkipNetMobile — Android-приложение с двумя независимыми режимами обхода
блокировок:

- **Telegram** — локальный MTProto-прокси: принимает подключение от Telegram на
  `127.0.0.1` и уводит трафик в дата-центры через WebSocket, используя
  Cloudflare как резервный транспорт;
- **DPI-VPN** — системный обход DPI для всех приложений: `VpnService` TUN →
  `hev-socks5-tunnel` → локальный `ciadpi` (byedpi) → Интернет.

Режимы работают одновременно и управляются отдельными кнопками. Telegram-логика
не меняется при включении DPI-VPN, а DPI-VPN не останавливается при выключении
Telegram.

Проект повторяет протокольное поведение [`Flowseal/tg-ws-proxy`](https://github.com/Flowseal/tg-ws-proxy)
v1.12.0, но написан заново на Kotlin + Jetpack Compose. DPI-движок собран из
MIT-библиотек [`byedpi`](https://github.com/hufrea/byedpi) и
[`hev-socks5-tunnel`](https://github.com/heiher/hev-socks5-tunnel). Приложение
не расшифровывает переписку: MTProto и TLS остаются зашифрованными.

## Скриншоты

| Главная | Настройки |
| --- | --- |
| ![Главная](docs/screenshots/proxy.png) | ![Настройки](docs/screenshots/settings.png) |

| Логи | Информация |
| --- | --- |
| ![Логи](docs/screenshots/logs.png) | ![Информация](docs/screenshots/info.png) |

Готовые APK — в разделе [Releases](https://github.com/slavniynazzik/SkipNetMobile/releases).

## Возможности

- obfuscated MTProto handshake, включая media (`-dc`) и test‑DC;
- транспорты abridged / intermediate / padded‑intermediate;
- прямое WebSocket‑подключение к `kws{dc}.web.telegram.org` с SNI и domain fronting;
- **Cloudflare fallback**: подключение к edge‑IP Cloudflare с нужным `kws`‑доменом
  в Host/SNI — работает даже при заблокированном DNS, DoH и TLS к Cloudflare;
- **пул прямых WebSocket‑соединений**: до 4 готовых соединений на каждый DC и
  медиа‑канал, прогрев при запуске, выдача из пула без задержки, ротация через
  120 с и экспоненциальный backoff при неудачах (1 с … 1 ч);
- **Cloudflare Worker fallback**: свой Worker (`*.workers.dev` или любой домен)
  принимает WebSocket и сам подключается к IP дата‑центра Telegram — обходит
  блокировку публичных CF‑доменов и Telegram;
- автоматический выбор `wss://` (443) или `ws://` (80): приложение ведёт
  статистику успехов и не тратит время на заблокированный транспорт;
- «липкий» fallback: после отказа прямой маршрут временно пропускается;
- нарастающие таймауты подключения (`3, 3, 5, 5, 10` с), как в upstream;
- **автообновление списка CF‑доменов** с GitHub (раз в сутки при запуске и
  вручную из «Настроек») с кэшем и несколькими зеркалами; обновление
  применяется к новым соединениям без перезапуска прокси;
- TCP fallback на IP дата‑центров;
- **DPI-VPN для всех приложений**: системный TUN, локальный `ciadpi` (byedpi) и
  `hev-socks5-tunnel`; UDP и DNS идут через SOCKS5 UDP ASSOCIATE;
- три профиля обхода («Мягкий», «Сбалансированный», «Агрессивный») и собственные
  аргументы `ciadpi` с валидацией; опасные флаги и файловые пути запрещены;
- независимые карточки **Telegram** и **DPI-VPN** с отдельными кнопками,
  статусом и таймером; оба режима делят одно foreground-уведомление;
- таб сведений **[ Telegram ] [ DPI-VPN ]** только переключает отображаемую
  информацию и никогда не включает/выключает режимы;
- приём нескольких секретов: старая `tg://proxy`‑ссылка не вызывает вечный
  цикл ошибок handshake;
- foreground-сервис с кнопками «Остановить» и «Перезапустить» и живой
  статистикой трафика ↑/↓ в уведомлении; в шторке всегда одна запись
  SkipNetMobile со сводкой по активным режимам;
- журнал, статистика, настройки порта, маршрутов, CF‑доменов, Worker и секрета;
- тёмный интерфейс в стиле десктопного SkipNet, включая его фон с объёмными
  фигурами;
- единая типографика 12/14/16/18 sp и мягкие переходы: фон плавно
  размывается, страницы и вкладки появляются из размытия;
- кнопки без прямоугольных обводок: primary, soft и иконки с состоянием
  нажатия;

## Как это работает

```
Telegram ──MTProto (localhost)──▶ SkipNetMobile ──WebSocket──▶ Telegram DC
                                                   │
                                                   └─ fallback: Cloudflare Worker
                                                   └─ fallback: Cloudflare (wss/ws)
                                                   └─ fallback: TCP :443
```

CF‑домены upstream — это A‑записи, указывающие на IP дата‑центров Telegram, а
SSL‑режим Cloudflare — «Flexible». Поэтому Cloudflare принимает запрос и идёт к
Telegram по HTTP; `ws://` на порту 80 — штатный транспорт, а не аварийный режим.

DPI-VPN работает параллельно:

```
Приложения ──▶ VpnService TUN 198.18.0.1/15
                     │
                     ▼
          hev-socks5-tunnel (JNI)
                     │  SOCKS5
                     ▼
          127.0.0.1:<port> · ciadpi (byedpi)
                     │
                     ▼
                 Интернет
```

Само приложение исключено из VPN (`addDisallowedApplication`), поэтому
исходящие сокеты `ciadpi` и Telegram-прокси не заворачиваются обратно в туннель.

## Требования

- Android 8.0+ (minSdk 26);
- JDK 17 и Android SDK (platform 35, build‑tools 35.0.0) для сборки;
- Android NDK `27.2.12479018` и CMake `3.22.1` (для native-части DPI-VPN).

## Сборка

```powershell
git clone --recursive <repo-url>
cd SkipNetMobile
./gradlew :app:assembleDebug
```

Если репозиторий уже склонирован без сабмодулей:

```powershell
git submodule update --init --recursive
```

APK: `app/build/outputs/apk/debug/app-debug.apk`, релизный —
`app/build/outputs/apk/release/app-release.apk`.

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

Правила и конвенции проекта для разработчиков и AI‑агентов собраны в
[`skills/skipnetmobile-maintainer/SKILL.md`](skills/skipnetmobile-maintainer/SKILL.md)
(там же `instincts.json` для continuous learning). Визуальные правила —
[`DESIGN.md`](DESIGN.md); они синхронизированы с десктопным
[`SkipNet`](https://github.com/slavniynazzik/SkipNet).

## Установка

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Использование

На главной две независимые карточки:

1. **Telegram** — нажмите кнопку питания, разрешите уведомления, затем нажмите
   «Открыть в Telegram» и подтвердите добавление прокси.
2. **DPI-VPN** — нажмите кнопку питания и разрешите системный VPN. Режим
   действует на все приложения. При первом запуске Android покажет системный
   запрос согласия.
3. Таб под карточками **[ Telegram ] [ DPI-VPN ]** переключает только сведения:
   ссылки, профили, статистику и журнал. Он не включает и не выключает режимы.
   Переключение сопровождается мягким переходом, а фон плавно размывается.

Оба режима можно держать включёнными одновременно — каждый работает в своём
foreground-сервисе, но в шторке они показывают одну общую карточку
SkipNetMobile со сводкой по активным режимам.

Порт Telegram по умолчанию — `1443`, секрет генерируется на устройстве. Ссылка
выглядит так:

```
tg://proxy?server=127.0.0.1&port=1443&secret=dd<32 hex>
```

При смене порта или секрета ссылку в Telegram нужно добавить заново.

## Свой Cloudflare Worker (если провайдер блокирует CF‑домены)

Некоторые операторы блокируют публичные `kws*`‑домены Cloudflare и порт 80
целиком. В этом случае помогает собственный Worker: приложение подключается к
нему по `wss://`, а Worker открывает TCP‑соединение к нужному IP Telegram.

1. Создайте бесплатный аккаунт Cloudflare и приложение
   **Compute → Workers & Pages → Create → Hello World**.
2. Замените код на приведённый ниже и нажмите **Deploy**.
3. Скопируйте домен вида `random-symbols-1234.username.workers.dev`.
4. Вставьте его в «Настройки → Cloudflare Worker» (можно несколько через
   запятую) и сохраните.

```javascript
import { connect } from "cloudflare:sockets";

// Только официальные IP дата-центров Telegram: Worker не должен работать
// как открытый прокси для посторонних адресов.
const TELEGRAM_IPS = new Set([
	"149.154.175.50",  // DC1
	"149.154.167.51",  // DC2
	"149.154.175.100", // DC3
	"149.154.167.91",  // DC4
	"149.154.171.5",   // DC5
	"91.105.192.100",  // DC203
	"149.154.175.10",  // test DC1
	"149.154.167.40",  // test DC2
	"149.154.175.117", // test DC3
]);

function toBytes(data) {
	if (data instanceof ArrayBuffer) return new Uint8Array(data);
	if (typeof data === "string") return new TextEncoder().encode(data);
	if (data && typeof data.arrayBuffer === "function") {
		return data.arrayBuffer().then((ab) => new Uint8Array(ab));
	}
	return new Uint8Array();
}

export default {
	async fetch(request) {
		if ((request.headers.get("Upgrade") || "").toLowerCase() !== "websocket") {
			return new Response("Expected websocket", { status: 426 });
		}
		const url = new URL(request.url);
		if (url.pathname !== "/apiws") {
			return new Response("Not found", { status: 404 });
		}
		const dst = url.searchParams.get("dst") || "";
		if (!TELEGRAM_IPS.has(dst)) {
			return new Response("Forbidden", { status: 403 });
		}
		const pair = new WebSocketPair();
		const client = pair[0];
		const server = pair[1];
		server.accept();

		const socket = connect({ hostname: dst, port: 443 });
		const tcpReader = socket.readable.getReader();
		const tcpWriter = socket.writable.getWriter();

		server.addEventListener("message", async (event) => {
			try {
				await tcpWriter.write(await toBytes(event.data));
			} catch {
				try { server.close(1011, "tcp write failed"); } catch {}
			}
		});
		server.addEventListener("close", async () => {
			try { await tcpWriter.close(); } catch {}
			try { socket.close(); } catch {}
		});

		(async () => {
			try {
				while (true) {
					const { value, done } = await tcpReader.read();
					if (done) break;
					if (value) server.send(value);
				}
			} catch {
			} finally {
				try { server.close(); } catch {}
				try { tcpReader.releaseLock(); } catch {}
				try { socket.close(); } catch {}
			}
		})();

		return new Response(null, { status: 101, webSocket: client });
	},
};
```

Бесплатный тариф Worker имеет суточный лимит запросов; прокси сам временно
отключает домен, если Worker вернул ошибку/лимит, и пробует следующий.

## Безопасность и приватность

- Telegram-режим не перехватывает системный трафик; DPI-VPN использует
  `VpnService` и обрабатывает трафик только на устройстве;
- это **не VPN для анонимности**: приложение не меняет ваш IP для сайтов и не
  скрывает факт подключения от оператора;
- MTProto остаётся зашифрованным end‑to‑end; прокси только меняет транспорт;
- TLS-трафик в DPI-режиме не расшифровывается: `ciadpi` меняет сегментацию
  пакетов, а не содержимое;
- секрет и настройки хранятся локально в `SharedPreferences`;
- наружу уходят только соединения к Telegram DC, Cloudflare и адресам,
  запрошенным приложениями;
- при использовании `ws://` (порт 80) внешний WebSocket‑фрейминг не шифруется,
  но содержимое — по‑прежнему зашифрованный MTProto. TLS используется всегда,
  когда он доступен.

## Ограничения

- Fake TLS (`ee`‑секрет) не используется: он нужен для подключения к
  **внешнему** прокси через DPI, а локальный listener доступен только с самого
  телефона по loopback.
- Нет HTTP/2‑мультиплексирования медиа: каждое клиентское подключение берёт
  отдельный WS из пула или открывает новый upstream.
- Список CF‑доменов обновляется из GitHub раз в сутки при запуске; если GitHub
  недоступен, остаётся кэш и встроенный список (домены со временем умирают).
- IPv6 listener не используется.
- Android разрешает только один активный `VpnService`: DPI-VPN не запустится,
  если уже включён другой VPN. Telegram-режим от этого не зависит.
- DPI-VPN не является средством анонимности и не скрывает IP от сайтов.
- DNS и UDP в DPI-режиме идут через SOCKS5 UDP ASSOCIATE; отдельный DoH-релей
  пока не используется.
- Эффективность профилей зависит от оператора: если сайты не открываются,
  переключите профиль на «Мягкий»/«Агрессивный» или задайте свои аргументы.
- Если оператор блокирует DNS, Cloudflare и прямой TCP одновременно, помогает
  собственный Cloudflare Worker (см. выше) или внешний VPN.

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
- `CF worker через wss://…` — используется настроенный Worker, публичные CF‑домены
  и Telegram недоступны напрямую.
- `CF worker недоступен` — проверьте домен Worker‑а; повтор через минуту.
- `WS pool: DC2 hit (age=3s)` — соединение взято из пула (быстро, без handshake).
- `WS pool: DC2 refill failed, retry in 8s` — прямой маршрут недоступен, пул
  временно перестал прогреваться.
- `CF-домены обновлены: N шт.` — список с GitHub успешно применён.
- `CF-домены: GitHub недоступен, используется кэш` — сеть блокирует GitHub;
  можно добавить свои домены в «Настройках».

## Структура проекта

```
app/    — Compose UI, foreground-сервисы, настройки
  src/main/kotlin/com/skipnet/mobile/
    dpi/            — DpiVpnService, DpiController, CiadpiProcess, HevTunnel
    ui/             — экран, карточки режимов, детали DPI-VPN
  src/main/cpp/     — JNI-мост hev-socks5-tunnel и ndk-build для ciadpi
core/   — Kotlin/JVM движок прокси без Android-зависимостей
  MtProtoCrypto.kt  — handshake, relay re‑encryption
  MsgSplitter.kt    — нарезка transport‑пакетов
  RawWebSocket.kt   — минимальный RFC 6455 клиент
  CfDomainUpdater.kt — загрузка/декодирование списка CF‑доменов
  Upstream.kt       — пул WS / direct / Cloudflare Worker / CF / TCP fallback
  ProxyEngine.kt    — accept loop и bridge
  dpi/              — профили, сборка и валидация аргументов ciadpi
third_party/        — сабмодули byedpi и hev-socks5-tunnel (MIT)
scripts/            — архивация и проверка локальных релизов
release/            — локальный архив версий (бинарники в git не попадают)
skills/             — конвенции проекта и инстинкты для AI‑агентов
```

## Локальный архив релизов

Каждый опубликованный релиз сохраняется на машине релиз-инженера в
`release/v<version>/`: подписанный APK, `SHA256SUMS.txt`, `manifest.json`,
`RELEASE_NOTES.md`, `CHANGELOG.md`, `LICENSE`, `NOTICE`, исходники и git bundle.
Подробности и команды — в [`release/README.md`](release/README.md).

## Лицензия и благодарности

Автор Android‑приложения — **slavniynazzik** (© 2026). Проект
распространяется под лицензией MIT — см. [LICENSE](LICENSE).

Протокольное поведение повторяет [`Flowseal/tg-ws-proxy`](https://github.com/Flowseal/tg-ws-proxy)
(MIT); исходный код написан заново. Идея Cloudflare‑фронтинга — из
[`Nekogram/WSProxy`](https://github.com/Nekogram/WSProxy). DPI-движок использует
MIT-библиотеки [`byedpi`](https://github.com/hufrea/byedpi) и
[`hev-socks5-tunnel`](https://github.com/heiher/hev-socks5-tunnel). GPL‑код
ByeByeDPI и архивного Android‑форка не использовался. Подробные атрибуции — в
[NOTICE](NOTICE).

## Дисклеймер

Проект неофициальный и не связан с Telegram или Cloudflare.

Это **не VPN для анонимности** и не инструмент обхода законных ограничений.
Обход DPI может нарушать условия тарифного плана оператора. Используйте
приложение только там, где это разрешено законом, и на свой риск. Автор не
несёт ответственности за последствия использования.
