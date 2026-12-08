#if canImport(WebKit)
import Foundation
import Network
import WebKit

/// Points a web view at the tunnel's local proxy.
///
/// This is the whole architecture of the port in one function, and it is the one
/// thing that decides whether sandguard can exist on iOS at all: the app has to
/// route a web view through its own proxy **without** taking the system VPN
/// slot. `WKWebsiteDataStore.proxyConfigurations` (iOS 17) is the only public
/// API that does it - before 17 there is nothing, which is where the port's
/// deployment target comes from.
///
/// It is a whole file of its own, ahead of the app, so CI can typecheck it
/// against the real iOS SDK on a macOS runner. Nothing else about the port can
/// be proved without a Mac; this much can.
@available(iOS 17.0, macOS 14.0, *)
public enum ProxyRoute {

    /// A data store that sends everything through `127.0.0.1:port`.
    ///
    /// Per **data store**, not per web view - so two tabs on two profiles need
    /// two stores, and get two tunnels. That is the one place iOS is kinder
    /// than Android, where the override is process-wide and only one profile
    /// can be served at a time.
    ///
    /// `persistent` is what the saved page's "cookies and storage" setting
    /// becomes here: "keep between sessions" is the default store, "clear when
    /// the session ends" is a non-persistent one that has nothing left to wipe.
    public static func dataStore(proxyPort: UInt16, persistent: Bool) -> WKWebsiteDataStore {
        let store = persistent ? WKWebsiteDataStore.default() : .nonPersistent()
        store.proxyConfigurations = [proxyConfiguration(port: proxyPort)]
        return store
    }

    /// The tunnel's HTTP proxy, as Network.framework describes one.
    ///
    /// CONNECT rather than SOCKS because it is the better-trodden path in
    /// WebKit - and note that Apple's CONNECT proxy tunnels **every** scheme,
    /// http included, where Android's WebView only tunnels https and forwards
    /// plain requests. The Go proxy answers both; `TestHTTPProxyTunnelsConnectToPlainPort`
    /// is what holds it to that.
    public static func proxyConfiguration(port: UInt16) -> ProxyConfiguration {
        ProxyConfiguration(
            httpCONNECTProxy: .hostPort(host: .ipv4(.loopback), port: .init(rawValue: port)!)
        )
    }

    /// Re-points a live web view at a rebuilt tunnel's new port.
    ///
    /// Measured on Android and the reason this is a separate call: the page does
    /// not need reloading. A proxy override is a route, not a session - cookies,
    /// storage, history and a half-filled form all live in the engine and none
    /// of them travel with it - so the page stays where it is and its next
    /// request leaves by the new port.
    public static func repoint(_ webView: WKWebView, toProxyPort port: UInt16) {
        webView.configuration.websiteDataStore.proxyConfigurations = [proxyConfiguration(port: port)]
    }
}
#endif
