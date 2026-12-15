---
name: skipnetmobile-maintainer
description: Maintain and extend SkipNetMobile, the Android Telegram MTProto proxy and system-wide DPI-VPN bypass. Use when editing app/core code, DPI profiles and ciadpi args, native NDK builds, transports/fallback, foreground services or Compose UI, changelog/release, launcher icon, tests, signing, CI, or the local release archive in this repository.
---

# SkipNetMobile Maintainer

## Overview

SkipNetMobile is an Android-first app with two independent bypass modes:

- **Telegram** — local MTProto proxy (`com.skipnet.mobile`) that accepts
  Telegram's obfuscated MTProto handshake on `127.0.0.1` and bridges it to
  Telegram DCs over WebSocket, with Cloudflare Worker/CF/TCP fallbacks. It
  mirrors the protocol behaviour of
  [`Flowseal/tg-ws-proxy`](https://github.com/Flowseal/tg-ws-proxy) v1.12.0
  (no GPL code copied) and is written in Kotlin + Jetpack Compose.
- **DPI-VPN** — system-wide DPI bypass for every app: `VpnService` TUN →
  `hev-socks5-tunnel` (JNI) → `127.0.0.1:<port>` → `ciadpi` (byedpi) → Internet.
  The engine is built from the MIT-licensed `byedpi` and `hev-socks5-tunnel`
  submodules; no GPLv3 ByeByeDPI code or UI is used.

Three invariants drive almost every convention in the history:

1. **`core/` is pure JVM and testable** — no Android imports, no framework types.
2. **A local proxy must be safe by default** — loopback only, secrets masked,
   TLS verified, buffers bounded, no hardcoded credentials.
3. **The two modes are independent** — DPI-VPN must never stop or alter the
   Telegram proxy, and vice versa. Each has its own foreground service,
   notification, button and state flow. Switching detail tabs only changes what
   is displayed.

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
  dpi/DpiPreset.kt    built-in bypass profiles
  dpi/DpiArgsBuilder.kt  safe ciadpi argv + forbidden-flag validation
app/src/main/kotlin/com/skipnet/mobile/
  ProxyController.kt  SharedPreferences, engine lifecycle, CF domain refresh
  ProxyService.kt     Telegram foreground service, shared notification, 2 s stats
  ServiceNotifications.kt  one foreground notification shared by both engines
  dpi/DpiVpnService.kt  VpnService, TUN, worker thread, shared notification
  dpi/DpiController.kt  independent DPI state flow, preferences, logs
  dpi/CiadpiProcess.kt  ciadpi child process without a shell
  dpi/HevTunnel.kt      Kotlin wrapper for the JNI bridge
  ui/SkipNetApp.kt    dashboard stats, mode cards, settings, chrome
  ui/DpiDetails.kt    DPI-VPN profile card and stats card
  MainActivity.kt, SkipNetApplication.kt
app/src/main/cpp/     Android.mk, Application.mk, skipnet_hev_jni.c
third_party/          pinned MIT submodules: byedpi, hev-socks5-tunnel
scripts/              archive-release.ps1, verify-release-archive.ps1
release/              local-only release archive (binaries gitignored)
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
  Both engines publish one shared notification through `ServiceNotifications`
  (single id/channel): each service calls `startForeground` once, then
  `ServiceNotifications.publish()`. On stop a service clears its state, calls
  `stopForeground(STOP_FOREGROUND_DETACH)` and republishes, so the other mode
  keeps the shade entry. Actions are «Перезапустить» and «Остановить» for one
  mode, «Стоп Telegram» / «Стоп DPI-VPN» when both run. Stats refresh every
  2 s. `startForeground` must run before long work.
- **Example:** stopping Telegram while DPI-VPN runs must leave exactly one
  SkipNet notification with the DPI-VPN summary; stopping the last mode cancels
  the notification.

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
  4. Commit, create a **new** annotated tag `vX.Y.Z` (`git tag -a`), push
     `master` and the tag. Never move a tag that was already published.
  5. Publish the signed APK, put its SHA-256 in the release notes, then archive
     the release locally with `scripts/archive-release.ps1` and verify it with
     `scripts/verify-release-archive.ps1` (see Pattern 13).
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

### Pattern 11: Two independent engines, two foreground services

- **When to use:** touching `DpiController`, `DpiVpnService`, mode cards or the
  dashboard layout.
- **Implementation:** keep separate `StateFlow`s and separate services. Never
  call `ProxyController` from DPI code (except read-only) and never call
  `DpiController.stop` from Telegram code. The dashboard shows two equal-weight
  cards (`Modifier.weight(1f)`, `height(IntrinsicSize.Min)`, `fillMaxHeight()`)
  with single-line title/subtitle/status, followed only by the Telegram and
  DPI-VPN statistics cards. Connection link, proxy parameters and the DPI
  profile picker live on the Settings tab; the dashboard must stay a compact
  status/stats screen. Settings uses a Telegram/DPI-VPN segmented switch, a
  collapsed Cloudflare block and a pinned save button.
- **Example:** `DpiVpnService.ACTION_STOP` stops only the TUN, `ciadpi` and its
  half of the shared notification; `ProxyService` is untouched. The single
  notification uses the SkipNet logo silhouette
  (`drawable-xxxhdpi/ic_stat_skipnet.png`, white alpha mask generated from
  `logo.png`) and a compact `BigTextStyle` expanded view with one status line
  and one ↑/↓ traffic line per active mode.

### Pattern 12: DPI argv and VpnService safety

- **When to use:** editing profiles, custom arguments, native build or VPN setup.
- **Implementation:** `DpiArgsBuilder` always prepends `-i 127.0.0.1 -p <app
  port>`, rejects `-i`, `-p`, `-I`, `-D`, `-E`, `-P`, `-C`, `-y`, `-w`, `-B`,
  `-S`, `-n`, `-h`, `-v` and file-based values, and returns a list for
  `ProcessBuilder` (never a shell). Short options must not contain `=` (getopt
  only splits long options there), and file-value flags accept inline `:data`
  only. `findFreePort` + ciadpi start is retried three times because the port is
  released before ciadpi binds it.
  `VpnService.Builder.addDisallowedApplication(packageName)` prevents the
  ciadpi/hev loop. Run `waitForPort` and tunnel startup on a worker thread.
  `ciadpi` ships as `libciadpi.so` with `useLegacyPackaging = true`, so the
  extracted binary is executable from `applicationInfo.nativeLibraryDir`.
- **Example:** `HevTunnel.start(configPath, fd)` + a 250 ms
  `nativeIsRunning()` check, otherwise fail the service loudly.

### Pattern 13: Local release archive for every published version

- **When to use:** every release.
- **Implementation:** after pushing the tag and publishing GitHub release, run
  `scripts/archive-release.ps1 -Version X.Y.Z -ExpectedApkSha256 <hash>` then
  `scripts/verify-release-archive.ps1 -Version X.Y.Z`. The archive lives in
  `release/vX.Y.Z/` with APK, `SHA256SUMS.txt`, `manifest.json`,
  `RELEASE_NOTES.md`, `CHANGELOG.md`, `LICENSE`, `NOTICE`, `source-vX.Y.Z.zip`
  and `SkipNetMobile-vX.Y.Z.bundle`. `git archive` omits submodule trees, so the
  archiver embeds `third_party/byedpi` and `third_party/hev-socks5-tunnel` at
  the commits pinned by the tag and records them in `manifest.json.submodules`;
  the verifier fails when those pins or the expected source entries are missing.
  Only `release/README.md` is tracked; `release/*` is gitignored. Never move an
  already published tag, and never archive `*.jks`, `keystore.properties` or
  other secrets.
- **Example:** `release/v1.0.0` was backfilled and verified byte-for-byte against
  the GitHub APK SHA-256.

### Pattern 14: Shared visual language with desktop SkipNet

- **When to use:** any screen, card, button, field, status or motion change.
- **Implementation:** read `DESIGN.md` (this repo) together with desktop
  `DESIGN.md`. Use only `SkipTypography` roles (12/14/16/18/22 sp), the shared
  colour tokens and radii from the design file. Buttons are filled
  (`Button`) or soft (`SoftButton`/`IconToolButton`, `0x14FFFFFF`, no `border`);
  never add rectangular outlines to buttons. Cards use `CardBox` (soft surface +
  `1 dp CardBorder`). Page switches use `AnimatedTabContent` (fade + scale +
  blur-in); the wallpaper blurs over 520 ms. Keep Russian copy identical in tone
  to desktop SkipNet and update both design files when a shared token changes.
- **Example:** v1.1.x UI pass removed `OutlinedButton`/bordered icon buttons,
  moved the version into the header, made the Telegram link action a full-width
  primary button, and introduced blur-in page transitions.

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
   `adb install -r`, start/stop each mode independently, check Telegram traffic
   and DPI-VPN connectivity, confirm both modes share exactly one notification
   and that one mode does not stop the other.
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
13. **Copying ByeByeDPI GPLv3 code or its strategy list.** Use only the MIT
    `byedpi` engine and `hev-socks5-tunnel`; document provenance in `NOTICE`.
14. **Passing user args through a shell or allowing `-i/-p/-D/-E/-P/-C`.**
    Build an argv list and keep the listener on loopback with an app-chosen port.
15. **Forgetting `addDisallowedApplication(packageName)`.** ciadpi/hev sockets
    re-enter the TUN and the device loses connectivity.
16. **Blocking the main thread in `DpiVpnService.onStartCommand`.** Wait for the
    ciadpi port and tunnel health on a worker thread.
17. **Moving a published tag or committing release binaries.** Create a new tag
    per version; keep `release/v*/` archives local and gitignored.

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
