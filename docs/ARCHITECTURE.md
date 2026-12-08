# Architecture Deep Dive

![Userspace WireGuard Architecture](images/architecture.png)

## 1. Why Userspace WireGuard Instead of `VpnService` / `NEVPNManager`

Mobile OSes allow only **one** active system VPN slot at a time. Claiming `VpnService` (Android) or `NEVPNManager` (iOS) disconnects an existing always-on tunnel such as Cloudflare WARP or a corporate VPN.

`sandguard` avoids the system VPN slot entirely:
1. `native/sandguardproxy` embeds `wireguard-go` on top of a `gVisor` userspace TCP/IP netstack.
2. Once the WireGuard device initializes, it binds two loopback listeners (`http://127.0.0.1:<port>` and `socks5://127.0.0.1:<port>`).
3. On Android, `androidx.webkit.ProxyController` routes only `sandguard`'s in-app `WebView` through that loopback HTTP proxy.
4. On iOS 17+, `WKWebsiteDataStore.proxyConfigurations` attaches the loopback proxy per data store, allowing multiple concurrent profile tabs.

## 2. Living Inside an Outer VPN (Dynamic MTU Derivation)

When an outer VPN like Cloudflare WARP is active, its link MTU is typically `1280` bytes. If `sandguard` uses WireGuard's default `1420` MTU, inner handshake packets (which are small) succeed, while larger TLS/HTTP payload packets are silently dropped by the outer tunnel.

Each byte of inner payload adds `60` bytes of outer overhead (`20` IPv4 + `8` UDP + `32` WireGuard transport header/tag). `sandguard` reads the active network's link MTU from the OS and sets the inner tunnel MTU to `Active Link MTU − 60`. `TestTunnelStallsOnAnOversizedMTU` in `native/sandguardproxy` reproduces this stall and verifies the fix.

## 3. Fail-Closed Guarantees

![Fail-Closed Security Lifecycle](images/fail-closed-flow.png)

Three hard gates ensure traffic never leaks outside the tunnel:
1. **Link & Scheme Validation:** `SandGuardLinkParser` accepts only `http://` and `https://` URLs.
2. **Proxy Verification:** If `ProxyController` or `proxyConfigurations` is unavailable, the session aborts before loading any URL.
3. **12-Second Handshake Gate:** `Start()` initiates a handshake immediately (even without `PersistentKeepalive`). If no handshake completes within 12 seconds, the session fails closed with the peer name.

## 4. Cross-Platform Parity

![Cross-Platform Architecture & Test Parity](images/cross-platform.png)

Both Android (`core`) and iOS (`ios/SandGuardCore`) implement the exact same link parser, `wg-quick` validator, countdown state machine, and RFC 6238 TOTP generator, verified by unit tests on Linux, macOS, and Windows.
