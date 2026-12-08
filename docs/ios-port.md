# Porting sandguard to iPhone

What is settled, what is not, and what can be worked on without a Mac.

## The shape of it

sandguard's premise — open a link through a WireGuard tunnel **without taking
the system VPN slot** — holds on iOS, and rests on one API:

```objc
@property (nullable, nonatomic, copy) NSArray<nw_proxy_config_t> *proxyConfigurations
    NS_REFINED_FOR_SWIFT API_AVAILABLE(macos(14.0), ios(17.0));
```

`WKWebsiteDataStore.proxyConfigurations` routes a web view through a proxy of
our choosing. The Go tunnel runs in-process and offers that proxy on loopback,
exactly as on Android. No NetworkExtension, no entitlement, no VPN profile.

**iOS 17 is therefore the floor.** Before 17 there is no public way to proxy a
`WKWebView` at all — `URLProtocol` does not apply to it.

## Two places iOS is kinder

- **Several profiles at once.** Android's `ProxyController` override is
  process-wide, so only one tunnel can be up and a second window has to displace
  the first. `proxyConfigurations` is per data store, so a tab per profile is
  just a store per profile.
- **Exact per-site clearing.** `WKWebsiteDataStore.removeData(ofTypes:for:)`
  deletes by domain, and `.nonPersistent()` expresses "clear when the session
  ends" outright. On Android, cookies have no per-site delete and
  `WebStorage.deleteOrigin` does not reach local storage — both measured — so
  that code is a careful approximation that iOS does not need.

## Three places it is harsher

- **No background.** Android keeps the tunnel up in a foreground service. iOS
  has no background mode that fits (guideline 2.5.4): the app is suspended about
  30 seconds after it leaves the screen, and the tunnel dies with it. The
  window-takes-its-tunnel-back-on-resume behaviour, and the page surviving a
  rebuilt tunnel, are what make this liveable — both already exist on Android.
- **No windows.** An iPhone app has one scene. The per-window tasks,
  `OpenWindows`, and returning to a window from the notification all become
  in-app tabs.
- **No ongoing notification.** No foreground-service notification, no
  chronometer. The countdown lives in the app.

## Review risk

Guideline 5.4 governs apps that *provide VPN services* using `NEVPNManager`. We
use none of it, and traffic never leaves the app's own web view, so it does not
apply — but a reviewer could read it that way. Say so in the review notes: no
system VPN is configured, and the proxy applies only to the app's own web view.
2.5.6 (browsing must use WebKit) is satisfied by `WKWebView`. Enterprise or
TestFlight distribution avoids the question.

## The spike: answered

A `WKWebView` in a simulator, routed through the tunnel's loopback proxy with
no system VPN configured, loaded a page that exists only on the far side of a
WireGuard tunnel. The peer's own log is the witness:

```
2026/09/01 02:13:20 GET / from 10.7.0.2:39856
```

`10.7.0.2` is the tunnel's client address, so the request arrived *through* the
tunnel rather than merely somewhere. That was the last question the port could
not answer on paper. Everything after it is effort rather than risk.

It runs on every push: `ios/Spike` is an XcodeGen project whose only purpose is
to host that test.

## What is done

- `ios/SandGuardCore` — the Kotlin `core` module, translated to Swift, with its
  tests translated too. Builds and tests on Linux, so the rules cannot drift
  from the Android build without CI noticing. HMAC-SHA1 comes from
  `swift-crypto`, which is CryptoKit on a phone.
- `ios/ProxySpike/ProxyRoute.swift` — the proxy wiring the app will use, ahead
  of the app, so CI can typecheck it against the real iOS SDK.
- The Go tunnel is checked to still compile for `darwin/arm64` on every release
  build. That catches the thing that actually breaks a port — a linux- or
  android-only assumption settling into the source — without needing the SDK.
- `TestHTTPProxyTunnelsConnectToPlainPort` pins the one behaviour where Apple's
  proxy client differs from Android's: it CONNECTs for `http://` too.

## What cannot be done without a Mac

Everything below needs Xcode, and `.github/workflows/sandguard-ios.yml` runs the
first two of them on a `macos-latest` runner:

- the tunnel as an `.xcframework` — `ios/arm64` needs external linking, so it
  needs the Apple SDK
- typechecking anything that imports WebKit, UIKit or SwiftUI
- Keychain, LocalAuthentication, signing, submission

## Order of work

1. **Rules and plumbing** — done, and running in CI.
2. **The spike** — on a macOS runner: xcframework, then a web view through a
   real tunnel. This is what decides the port; everything after it is effort,
   not risk.
3. **The app** — SwiftUI, roughly 4,700 lines of Compose to translate. The
   designs are settled, so it is translation rather than design.
