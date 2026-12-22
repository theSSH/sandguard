# sandguard

**Per-link userspace WireGuard tunnel & isolated WebView session for Android and iOS 17+ — without touching the system VPN slot.**

> **Portfolio Showcase:** This public repository showcases the architecture, documentation, and implementation of **sandguard**. Active day-to-day development continues in the author's private/monorepo workspace, and curated milestones are published here.

**Languages:**
**English** ·
[한국어](docs/i18n/README.ko.md) ·
[日本語](docs/i18n/README.ja.md) ·
[简体中文](docs/i18n/README.zh-CN.md) ·
[繁體中文](docs/i18n/README.zh-TW.md) ·
[Español](docs/i18n/README.es.md) ·
[Français](docs/i18n/README.fr.md) ·
[Deutsch](docs/i18n/README.de.md) ·
[Português](docs/i18n/README.pt.md) ·
[Русский](docs/i18n/README.ru.md) ·
[हिन्दी](docs/i18n/README.hi.md)

---

Click a `sandguard://` link → a WireGuard tunnel comes up in userspace → the target page opens strictly through that tunnel → when the timer expires, the tunnel tears down and cookies/storage are wiped.

Because the system VPN slot (`VpnService` on Android / `NEVPNManager` on iOS) is **never claimed**, **Cloudflare WARP** or any always-on corporate VPN stays connected throughout while a single page is routed through a separate WireGuard peer.

![sandguard Mobile UI Showcase](docs/images/ui-overview.png)

---

## Architecture Overview

![sandguard Userspace WireGuard Architecture](docs/images/architecture.png)

```text
sandguard://open?url=https://intranet.example&profile=hq-seoul&timeout=10s
        │
        ├─ SessionActivity / iOS Tab resolves the link & profile (core)
        ├─ TunnelService starts wireguard-go on a gVisor netstack (no VpnService)
        │     └─ loopback proxies: http://127.0.0.1:<port>  +  socks5://127.0.0.1:<port>
        ├─ WebView / WKWebView is pinned to the loopback proxy
        └─ countdown expires → tunnel down, cookies & storage wiped, session closed
```

For a deep dive into the native tunnel, MTU derivation, handshake initiation, and credential encryption, see [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and [`docs/DESIGN.md`](docs/DESIGN.md).

---

## Key Features

| Capability | Description |
| --- | --- |
| **App URI Scheme** | `sandguard://open` to browse through a peer; `sandguard://import` to add a profile |
| **External Profiles** | Import `.conf` files from storage, mail attachments, share sheets, pasted text, or inline links |
| **Wall-Clock Countdown** | Per-link timeout (`timeout=10s`, `2m`, `1h`, `off`) or app default; pause, extend `+30 s`, or close early |
| **No System VPN Slot** | Userspace `wireguard-go` + gVisor netstack + loopback HTTP/SOCKS5 proxy keeps WARP connected |
| **Strict Fail-Closed** | If the proxy cannot be applied or the WireGuard handshake does not complete in 12 s, the page is never loaded |
| **Survives Outer VPNs** | Derives tunnel MTU as `Active Link MTU − 60 bytes` so packets fit inside WARP's 1280 MTU |
| **Keystore + Biometric Logins** | Per-site ID / password / RFC 6238 TOTP encrypted with AES-GCM (Android Keystore / iOS Keychain) and gated by biometrics |
| **Cross-Platform Parity** | Shared Go tunnel core with Kotlin (`core`) and Swift (`SandGuardCore`) rule parity verified in CI |

---

## Fail-Closed Security Model

![sandguard Fail-Closed Security Lifecycle](docs/images/fail-closed-flow.png)

Rules enforced by `core/SandGuardLinkParser` (and mirrored in `ios/SandGuardCore`):

- Only `http://` and `https://` targets are allowed — `javascript:`, `intent:`, `file:`, and `content:` URIs are rejected.
- `+` is never decoded as a space, preserving base64 WireGuard keys across link round-trips.
- Timeouts are clamped to `1 s … 1 h` rather than silently ignored.
- Downloads and external-app navigations are blocked inside the session WebView so traffic cannot leak outside the tunnel.

---

## The `sandguard://` Link Format

```text
sandguard://open?url=<percent-encoded http(s) URL>
              [&profile=<profile name or id>]
              [&timeout=10s|2m|1h|off]
              [&clear=1|0]      # wipe cookies and storage when the session ends
              [&desktop=1]      # desktop user agent
```

```text
sandguard://import?conf=<percent-encoded or base64 wg-quick profile>[&name=<label>]
```

---

## Cross-Platform & Repository Layout

![Cross-Platform Architecture & Test Parity](docs/images/cross-platform.png)

| Path | Description |
| --- | --- |
| [`native/sandguardproxy`](native/sandguardproxy) | Go: `wireguard-go` + gVisor netstack exposed as loopback HTTP & SOCKS5 proxies |
| [`native/build-aar.sh`](native/build-aar.sh) | `gomobile bind` script producing `app/libs/sandguard-proxy.aar` |
| [`core`](core) | Plain-JVM Kotlin domain rules: link grammar, wall-clock countdown, `wg-quick` parser |
| [`app`](app) | Android Jetpack Compose app: profiles, saved logins, `TunnelService`, proxied WebView |
| [`ios/SandGuardCore`](ios/SandGuardCore) | Swift package mirroring `core` with Linux-runnable parity tests |
| [`ios/SandGuard`](ios/SandGuard) | iOS 17+ SwiftUI app using `WKWebsiteDataStore.proxyConfigurations` |
| [`docs`](docs) | Architecture notes, iOS port notes, and emulator walkthrough (`RUNNING.md`) |

---

## Build & Test

```bash
# 1. Build the native Go tunnel AAR (requires Android NDK)
ANDROID_NDK_HOME=$ANDROID_HOME/ndk/<version> native/build-aar.sh

# 2. Build the Android app
./gradlew :app:assembleDebug          # or :app:assembleRelease
```

Run the test suites across Go, Kotlin, Android, and Swift:

```bash
cd native/sandguardproxy && go test ./...   # in-process dual-device WireGuard handshake & MTU tests
./gradlew :core:test                      # link grammar, countdown, wg-quick validation
./gradlew :app:testReleaseUnitTest        # NativeTunnelBridge reflection & API shape tests
cd ios/SandGuardCore && swift test        # Swift domain parity tests
```

See [`docs/RUNNING.md`](docs/RUNNING.md) to run a full end-to-end session against `cmd/testpeer` in an Android emulator with no physical phone or VPN account.

---

## Honest Limitations

- **Stock Chrome cannot be used.** Chrome Custom Tabs run in Chrome's process and ignore another app's `ProxyController` override. `sandguard` renders inside an isolated in-app WebView/WKWebView so traffic is guaranteed to stay inside the tunnel.
- **Separate cookie jar.** Cookies and logins in Chrome/Safari do not carry over into `sandguard`.
- **TCP-only proxy.** The loopback proxy carries TCP; UDP (e.g., WebRTC or QUIC) is not proxied, and Chromium falls back to TCP when proxied.
- **On-demand exit-IP check.** The exit-IP badge contacts `api.ipify.org` **through the tunnel**, and only when explicitly tapped.

---

## License

This project is licensed under the [MIT License](LICENSE).
