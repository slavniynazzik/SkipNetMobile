---
name: skipnetmobile-maintainer
description: Maintain and extend SkipNetMobile, the Android MTProto→WebSocket proxy. Use when editing app/core code, transports/fallback, foreground service or Compose UI, changelog/release, launcher icon, tests, signing or CI in this repository.
---

# SkipNetMobile Maintainer

## Overview

SkipNetMobile is an Android-first local MTProto proxy (`com.skipnet.mobile`) that
accepts Telegram's obfuscated MTProto handshake on `127.0.0.1` and bridges it to
Telegram DCs over WebSocket, with Cloudflare Worker/CF/TCP fallbacks. It mirrors
the protocol behaviour of [`Flowseal/tg-ws-proxy`](https://github.com/Flowseal/tg-ws-proxy)
v1.12.0 (no GPL code copied) and is written in Kotlin + Jetpack Compose.

Two invariants drive almost every convention in the history:

1. **`core/` is pure JVM and testable** — no Android imports, no framework types.
2. **A local proxy must be safe by default** — loopback only, secrets masked,
   TLS verified, buffers bounded, no hardcoded credentials.

UI copy, README and CHANGELOG are Russian; code identifiers and most comments
are English. Log messages shown in the app are Russian.

## Repository map

```
core/src/main/kotlin/com/skipnet/mobile/core/   pure protocol/transport engine
  ProxyEngine.kt      listener, sessions, bridge, start/stop lifecycle
  Upstream.kt         direct WS pool, CF/Worker/TCP fallback, DC redirects
  RawWebSocket.kt     hand-rolled RFC 6455 + SNI/domain fronting + DoH dial
  MtProtoCrypto.kt    obfuscated handshake parsing
  MsgSplitter.kt      abridged / intermediate packet framing
  ProxyConfig.kt      immutable config + validation + tg:// link
app/src/main/kotlin/com/skipnet/mobile/
  ProxyController.kt  SharedPreferences, engine lifecycle, CF domain refresh
  ProxyService.kt     foreground service, notification, 2 s stats ticker
  ui/SkipNetApp.kt    all Compose UI (Главная / Настройки / Логи / Информация)
  MainActivity.kt, SkipNetApplication.kt
core/src/test/kotlin/...  kotlin.test JUnit5 unit + network-gated integration
```

## Patterns

### Pattern 1: Keep protocol logic in `core`, Android wiring in `app`

- **When to use:** any new transport, parser, retry policy or statistics.
- **Implementation:** put pure logic in `core/` with injectable `ProxyLog`,
  `ProxyStats` and callbacks; keep `Context`, `SharedPreferences`, notifications
  and Compose only in `app/`. `core` has one dependency: `kotlin("test")`.
- **Example:** `CfDomainUpdater.fetch()` performs the HTTP fetch with
  `HttpURLConnection` and returns `List<String>?`; `ProxyController` owns the
  cache, preferences and calls `engine.updateCfDomains(...)`.

### Pattern 2: Preserve the upstream fallback order

- **When to use:** touching `UpstreamConnector.connect()` or `dialDirect()`.
- **Implementation:** keep the chain **direct WS (pool → normal SNI → fronting)
  → user Cloudflare Worker → CF domains (`wss` then `ws:80`) → plaintext TCP**.
  Respect the cooldowns/backoffs already present (`fallbackUntil`,
  `workerBlockedUntil`, `cfTlsBlockedUntil`, pool backoff 1 s…1 h).
- **Example:** DC203 must use the `kws2` fronting host, same as the direct route.

### Pattern 3: Foreground service is the single owner of the engine

- **When to use:** changing start/stop, notification actions, stats.
- **Implementation:** `ProxyService` is `exported="false"`,
  `foregroundServiceType="special_use"`, uses immutable `PendingIntent`s and
  checks `POST_NOTIFICATIONS` before refreshing an existing notification.
  Actions are «Перезапустить» and «Остановить»; «Принято / Отдано» refresh
  every 2 s. `startForeground` must run before long work.
- **Example:** after a settings-driven restart, call
  `refreshServiceNotification()` even when the engine failed to start, so the
  shade never shows a stale state.

### Pattern 4: Security-by-default for a loopback listener

- **When to use:** any socket, TLS, secret or remote-list code.
- **Implementation:**
  - `ProxyConfig` requires a loopback host (`127.0.0.1` / `::1`).
  - Only the current per-install secret is accepted — no hardcoded/legacy keys.
  - Logs use `telegramLinkMasked()`; never print the full secret.
  - Keep TLS hostname verification on. With domain fronting, verify the peer
    certificate against the expected Host **or** SNI instead of disabling it.
  - Cap protocol/frame/header sizes (WebSocket frame 16 MiB, HTTP headers
    64 KiB, MTProto packet 16 MiB, CF list body 256 KiB).
  - Remote lists are HTTPS-only; reject redirect downgrades.
- **Example:** `RawWebSocket.connect` validates `Sec-WebSocket-Accept` and calls
  `verifyHostname(ssl, domain, serverName)` when `sni != domain`.

### Pattern 5: Non-blocking lifecycle

- **When to use:** editing `ProxyEngine.start()/stop()`, `ProxyController`.
- **Implementation:** never wait on the caller thread (often the Compose main
  thread). Close listener → sessions → connector, `shutdownNow()`, and await
  termination on a daemon thread. Close any socket accepted in the race with
  executor shutdown.
- **Example:** `stop()` spawns a `skipnet-stop` daemon thread for
  `awaitTermination(2, TimeUnit.SECONDS)` and returns immediately.

### Pattern 6: Conventional commits + changelog on every visible change

- **When to use:** every commit.
- **Implementation:** `type(scope): summary` with lowercase imperative summary.
  Types observed: `feat`, `fix`, `style`, `docs`, `chore`, `build`, and `ui`.
  Scopes observed: `(ui)`, `(cf)`, `(icon)`, `(release)`. Multi-part fixes use a
  bullet body listing each sub-fix. Update `CHANGELOG.md` (Keep a Changelog, RU,
  SemVer) for user-visible changes; refresh README when links/behaviour change.
- **Example:**
  ```
  fix: secure TLS fronting, remove legacy secret, harden shutdown and CI

  - TLS fronting verifies the peer certificate...
  - Removed the built-in public secret...
  ```

### Pattern 7: Audit → fix → build → release cycle

- **When to use:** finishing a feature or an audit pass.
- **Implementation:**
  1. Run independent `code-reviewer` / `security-reviewer` passes if available.
  2. Fix only concrete findings with minimal diffs; keep style of neighbours.
  3. Build: `:core:test :app:lintDebug :app:assembleDebug :app:assembleRelease`.
  4. Commit, move the annotated tag (`git tag -f -a v1.0.0`), push `master` and
     force-push the tag.
  5. Re-upload the signed APK to the GitHub release and put its SHA-256 in the
     release notes.
- **Example:** release body lists features, install steps (“Android 8.0+”),
  signing note and `SHA-256: <hash>`.

### Pattern 8: Reproducible supply chain

- **When to use:** adding dependencies, Actions, wrapper or signing.
- **Implementation:** pin GitHub Actions to full commit SHAs, keep
  `distributionSha256Sum` in `gradle-wrapper.properties`, keep release signing
  optional via `keystore.properties` (absent → unsigned build). Never commit
  `release.jks`, `keystore.properties` or APKs; they are gitignored.
- **Example:** CI runs `:core:test` then `assembleDebug` and uploads the debug
  APK as an artifact.

### Pattern 9: Adaptive icon pipeline

- **When to use:** changing launcher artwork.
- **Implementation:** white adaptive background (`#FFFFFF`), glyph ≈45 % of the
  432×432 foreground canvas, `monochrome` layer pointing at the same foreground,
  and matching legacy `mipmap-*` PNGs. Samsung's mask makes a 45 % foreground
  look ~2/3 of the visible icon — that is expected, not a bug.
- **Example:** `ic_launcher.xml` and `ic_launcher_round.xml` both declare
  background, foreground and monochrome.

### Pattern 10: Tests that match the layer

- **When to use:** fixing a parser/crypto/config bug or a transport regression.
- **Implementation:** `kotlin.test` with JUnit 5 (`useJUnitPlatform()`).
  Deterministic unit tests for handshake/crypto/splitter/config/CF parsing;
  the loopback end-to-end test uses `assumeTrue` to skip when the network or a
  real Telegram DC is unreachable. Add a test whenever a real bug is fixed.
- **Example:** `ProxyConfigTest` pins the `tg://` link shape and asserts the
  masked link never contains the full secret.

## Best Practices

1. **Mirror upstream semantics, not upstream code.** Port behaviour from
   `tg-ws-proxy` v1.12.0 and document provenance in `NOTICE`.
2. **Keep one source of truth per state.** Engine state lives in `ProxyEngine`
   (`EngineStatus`), preferences in `ProxyController`; UI observes, it does not
   duplicate connection state.
3. **Fail closed on validation.** Bad port, non-loopback host, non-hex secret,
   malformed CF domain or oversized packet must be rejected or degraded
   explicitly, never buffered forever.
4. **Cap every client-controlled length** before allocating.
5. **Use Russian for user-facing text and log lines**, English for identifiers.
6. **Verify on a real device when attached:** install the signed release with
   `adb install -r`, start/stop, check logs for the chosen route (direct,
   Worker, CF, TCP) and confirm Telegram traffic and notification actions.
7. **Update screenshots after UI changes** (`docs/screenshots/*.png`) because
   the README embeds them.
8. **Do not regress the white icon or the 45 % glyph** — it was an explicit
   product decision.
9. **Prefer small, layered diffs**; keep unrelated refactors out of a fix commit.
10. **Document limitations honestly** in the Info tab and README (no Fake TLS,
    no HTTP/2 media transport, Worker required on carriers that block CF).

## Common Mistakes

1. **Stale UI copy after a feature lands** — e.g. the Info tab still claiming
   “Нет пула WebSocket‑соединений” after the pool shipped. Search for the old
   claim and update README, Info and CHANGELOG together.
2. **Wrong repository links** — `github.com/slavniynazzik/SkipNet` instead of
   `.../SkipNetMobile`. Grep before publishing.
3. **Silently restarting the proxy on settings save** without refreshing the
   notification or surfacing start failure. Always update both.
4. **Disabling TLS hostname verification for domain fronting.** Verify against
   Host/SNI instead; chain-only validation accepts any CA-signed certificate.
5. **Shipping a hardcoded secret “for compatibility”.** It turns the local
   listener into a shared-credential proxy for every app on the device.
6. **Unbounded buffering on declared MTProto/WS lengths.** Cap and degrade.
7. **Blocking the main thread in `stop()`** (`awaitTermination` on Compose
   click) → ANR. Await on a daemon thread.
8. **Leaking a just-accepted socket** when the executor rejects the task during
   shutdown. Close it in the catch.
9. **Logging the full `tg://` link** with its secret. Use the masked variant.
10. **Unpinned CI actions or Gradle distribution**, or committing the signing
    keystore/password. Pin SHAs and keep secrets local/gitignored.
11. **Regenerating the CF list without dedupe** or allowing an HTTP redirect to
    downgrade the fetch. Parse, dedupe, require HTTPS.
12. **Assuming the direct-pool works on every carrier.** On Yota direct WS and
    Telegram IPs are blocked; pool hits stay 0 and CF/Worker must carry traffic.

## Examples

### Good example — safe lifecycle

```kotlin
connector.close()
executor.shutdownNow()
// Do not block the caller (often the Android main thread).
val stopping = executor
Thread({
    try {
        stopping.awaitTermination(2, TimeUnit.SECONDS)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
    }
}, "skipnet-stop").apply { isDaemon = true }.start()
listener.onState(EngineStatus(EngineState.STOPPED, "Прокси остановлен"))
```

### Good example — bounded framing

```kotlin
if (payloadLen <= 0) return 0
val packetLen = 4 + payloadLen
// Reject absurd lengths instead of buffering until they arrive.
if (packetLen > MAX_PACKET_LEN) return 0
if (available < packetLen) return null
return packetLen
```

### Good example — masked secret

```kotlin
fun telegramLinkMasked(): String =
    "tg://proxy?server=$host&port=$port&secret=dd${secretHex.take(4).lowercase()}…"
```

### Anti-pattern — fronting disables verification

```kotlin
// Do not do this: any CA-signed certificate is accepted.
params.endpointIdentificationAlgorithm = if (fronting) null else "HTTPS"
```

### Anti-pattern — hardcoded credential

```kotlin
// Do not do this: compiled into every build and public in the repo.
val LEGACY_SECRETS = listOf("3e07c1a8042881c12e882cd32c1a7a80")
```
