# sandguard design notes

The starting point is [`original-note.md`](original-note.md): a link click should
bring up WireGuard, show a page, and tear everything down ten seconds later,
without disturbing the system-wide WARP tunnel.

## What was kept, and what changed

| Note | Implementation |
| --- | --- |
| "userspace WireGuard (wireguard-go) → local proxy" | `native/sandguardproxy`: wireguard-go on a gVisor netstack, exposed as HTTP **and** SOCKS5 on loopback |
| "Custom Tabs *or* WebView with ProxyController" | WebView only. A Custom Tab runs inside Chrome's process, where this app's proxy override does not apply — using one would have leaked the page onto WARP |
| "`Handler.postDelayed(…, 10000)`" | `SessionCountdown` in a foreground service: survives rotation and backgrounding, and can be paused or extended. The default is a minute rather than ten seconds — long enough to read the page the link opened |
| "`mywireguard://open?url=…`" | `sandguard://open?url=…` plus `&profile=`, `&timeout=`, `&clear=`, `&desktop=`, and a second action `sandguard://import` |
| (not in the note) | external profile import: file, share sheet, mail attachment, pasted text, or a link |

## Why no `VpnService`

`VpnService` claims the single system VPN slot. Binding it would disconnect
WARP, which the note explicitly wants left alone. Running WireGuard in userspace
and handing the app a loopback proxy keeps the key icon in the status bar
untouched: the tunnel's own UDP packets ride out over whatever the system
network happens to be — WARP included.

The trade-off is that only traffic pointed at the loopback proxy is tunnelled.
That is a feature here (one page, one profile, one countdown), not a limitation
to work around.

## Layers

```
SessionActivity ──binds──> TunnelService ──> NativeTunnelBridge ──> sandguard-proxy.aar
      │                          │                                       │
      │                    SessionCountdown                        wireguard-go
      └── WebView + ProxyController ──http──> 127.0.0.1:<port> ──> gVisor netstack
```

* **`core`** (plain JVM) owns everything that can be reasoned about without a
  device: the link grammar, the countdown, and wg-quick inspection. It is the
  first thing an attacker-supplied link reaches, so it is the part that carries
  the tests.
* **`TunnelService`** owns the tunnel and the clock. The activity is a view onto
  it; killing the activity (or swiping the task away) stops the tunnel, but a
  rotation does not.
* **`NativeTunnelBridge`** reaches the gomobile classes by name. The AAR is a
  build artefact, so a compile-time dependency would break a fresh checkout;
  reflection keeps the app buildable and turns a missing tunnel into a readable
  error.

## Starting the handshake

wireguard-go initiates a handshake when there is traffic to send, and on `Up()`
for peers that carry `PersistentKeepalive`. Most profiles carry neither at the
moment a session starts: the browser has not been pointed at the page yet,
because the app is still waiting to hear that the tunnel works.

`Start` therefore asks each peer for a session key directly, right after the
device comes up. Without that, a perfectly good profile without
`PersistentKeepalive` sat out the full handshake timeout — the two sides were
each waiting for the other to speak first.

## Living inside another VPN

The point of a userspace tunnel is that WARP keeps running. That also means the
tunnel's own UDP datagrams travel *inside* WARP's tunnel, whose MTU is typically
1280 - and a packet that does not fit is dropped without a word. The handshake
still completes, because handshake packets are tiny, and then no page ever
loads. It looks like the tunnel is dead.

Each byte of payload costs 60 bytes on the wire (IPv4 + UDP = 28, WireGuard's
transport header and tag = 32), so the tunnel MTU has to be the outer path's
minus that. The app reads the active network's link MTU - which *is* the VPN's
MTU when one is connected - and passes the derived value to the tunnel, above
whatever the profile asks for. `TestTunnelStallsOnAnOversizedMTU` reproduces the
failure over a deliberately capped path; the test beside it shows the same path
working once the MTU is derived rather than assumed.

## Saved logins

Logins live in `credentials.bin`, encrypted with an AES-GCM key that never
leaves the Android Keystore, and are gated by `BiometricGate` - a fingerprint,
face, or device PIN, remembered for two minutes so one login does not demand
three prompts. A TOTP secret is stored beside the password and turned into a
code with `Totp` (RFC 6238, SHA-1, six digits, thirty seconds), which is checked
against the RFC's own vectors.

Filling is a deliberate act, not something the page can trigger: the key button
runs `PageAutofill`'s script inside the page, which finds the visible password
box, the ID field in front of it, and a one-time-code field - including the
variant split across one-character boxes - and writes through the native value
setter so frameworks notice. An entry with an empty ID applies to any ID: it
fills the password and leaves the identity to the user.

## Failing closed

Three places refuse to continue rather than fall back to the untunnelled path:

1. `ProxyController` unsupported → the page is never loaded.
2. No WireGuard handshake within 12 s → the session fails with the peer's name
   instead of spinning on a blank page.
3. Navigations to non-`http(s)` schemes and downloads are blocked, because both
   would hand the request to another app, outside the tunnel.

## The clock

`SessionCountdown` works from wall-clock deadlines rather than a ticking
counter, so it stays correct across process pauses. It supports:

* `extend(30 s)` from the UI or the notification — extending an expired session
  revives it, so tapping "+30 s" as the timer hits zero still works
* `hold()` / `resume()` for "keep this page open while I read it"
* `progress()` for the bar above the page

When it expires the service stops the tunnel, the activity clears the proxy
override, and (unless `clear=0`) cookies and web storage are wiped.

## Tests

* `go test ./...` — the wg-quick parser, the UAPI it renders, the SOCKS5 and
  HTTP proxies against a stub tunnel, and `TestTunnelEndToEnd`, which stands up
  a second userspace WireGuard device in-process, completes a real handshake
  over loopback UDP, and fetches a page through the proxy.
* `./gradlew :core:test` — link grammar (including the schemes it must refuse),
  countdown behaviour, and profile validation.
* `./gradlew :app:testReleaseUnitTest` — the native bridge against stand-ins
  with gomobile's exact signatures, plus a shape test that reflects over the
  built AAR.
* [`RUNNING.md`](RUNNING.md) — a full session against a local peer, in an
  emulator, with no phone and no VPN account.
