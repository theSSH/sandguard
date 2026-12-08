# sandguard native tunnel

`sandguardproxy` is the userspace WireGuard engine behind the app: it runs
[wireguard-go](https://git.zx2c4.com/wireguard-go/) on a gVisor network stack and
publishes the tunnel as loopback **HTTP** and **SOCKS5** proxies.

Nothing here uses `VpnService`, so the Android VPN slot stays free — a system
wide VPN such as Cloudflare WARP keeps running while sandguard routes only the
traffic of the app's WebView through the WireGuard peer.

```
WebView ──http──> 127.0.0.1:<http port> ─┐
                                         ├─ netstack ─ wireguard-go ─UDP─> peer
other apps / CLI ─socks5─> 127.0.0.1:<socks port> ─┘        (over WARP / Wi-Fi / LTE)
```

## API used by the Android module

| Call | Purpose |
| --- | --- |
| `Sandguardproxy.start(configText, options)` | parse a wg-quick profile, bring the tunnel up, bind both proxies |
| `Tunnel.waitForHandshake(ms)` | fail fast with a real error instead of a page that never loads |
| `Tunnel.proxyURL()` / `proxyPort()` / `socksPort()` | what to hand to `ProxyController` |
| `Tunnel.probe(url, ms)` | fetch a URL through the tunnel (the app shows the exit IP with it) |
| `Tunnel.stats()` | handshake age and byte counters for the session sheet |
| `Tunnel.stop()` | idempotent teardown — the session timer and the user race for it |
| `Sandguardproxy.validateConfig(text)` / `configSummary(text)` | import-time validation, no secrets in the summary |
| `Sandguardproxy.setLogger(logger)` | mirror tunnel logs into logcat and the in-app session log |

## Build

```bash
ANDROID_NDK_HOME=$ANDROID_HOME/ndk/<version> ./build-aar.sh
```

The result lands in `app/libs/sandguard-proxy.aar`, which `app/build.gradle.kts`
picks up automatically. The Kotlin side talks to it through
`NativeTunnelBridge`, so the app still builds (and reports a clear error at
runtime) when the AAR has not been generated yet.

## Tests

```bash
cd sandguardproxy && go test ./...
```

`TestTunnelEndToEnd` stands up a second userspace WireGuard device in-process,
completes a real handshake over loopback UDP, and fetches a page through the
HTTP proxy — no network and no device required.
