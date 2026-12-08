import SandGuardCore
import SwiftUI
import UIKit
import WebKit

/// The page, routed through the tunnel's loopback proxy.
///
/// The route is re-applied whenever the tunnel is rebuilt, and the page is left
/// exactly where it is. That is measured behaviour, not an assumption: a proxy
/// override is a route, not a session — cookies, storage, history and a
/// half-typed form all live in the engine and none of them travel with it — so
/// the page's next request simply leaves by the new port. Only a page that
/// never arrived is loaded again.
struct ProxiedWebView: UIViewRepresentable {

    let plan: SessionPlan
    let proxyPort: UInt16
    let onWebView: (WKWebView) -> Void
    /// What both refresh gestures do - the pull and the menu's reload alike.
    /// Reloading a page whose tunnel has gone is pointless, so it rebuilds the
    /// tunnel instead; the pull must not go around that.
    let onRefresh: () -> Void
    let onURLChanged: (String) -> Void
    let onPageFinished: () -> Void
    let onHistoryChanged: (Bool, Bool) -> Void
    let onBlocked: (String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> WKWebView {
        let configuration = WKWebViewConfiguration()
        // "Clear when the session ends" is not a wipe here, it is a store with
        // nothing to wipe: iOS can express the rule outright where Android has
        // to go and delete afterwards.
        configuration.websiteDataStore = ProxyRoute.dataStore(
            proxyPort: proxyPort,
            persistent: !plan.clearBrowsingDataOnExit
        )
        configuration.defaultWebpagePreferences.preferredContentMode =
            plan.desktopUserAgent ? .desktop : .mobile

        let view = WKWebView(frame: .zero, configuration: configuration)
        view.navigationDelegate = context.coordinator
        view.allowsBackForwardNavigationGestures = true
        // The pull-to-refresh a browser has, with the gesture rules UIKit
        // already applies - PageRefreshLayout exists on Android only because
        // SwipeRefreshLayout does not have them.
        let refresh = UIRefreshControl()
        refresh.addTarget(context.coordinator, action: #selector(Coordinator.pulled(_:)), for: .valueChanged)
        view.scrollView.refreshControl = refresh

        context.coordinator.view = view
        onWebView(view)
        view.load(URLRequest(url: URL(string: plan.url) ?? URL(string: "about:blank")!))
        context.coordinator.loaded = true
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {
        context.coordinator.parent = self
        // A rebuilt tunnel means a new port. Re-point the page; do not reload
        // it - unless nothing ever arrived, in which case there is nothing to
        // preserve and the load should be tried again.
        if context.coordinator.port != proxyPort {
            context.coordinator.port = proxyPort
            ProxyRoute.repoint(view, toProxyPort: proxyPort)
            if !context.coordinator.loaded {
                view.load(URLRequest(url: URL(string: plan.url) ?? URL(string: "about:blank")!))
                context.coordinator.loaded = true
            }
        }
        if view.configuration.defaultWebpagePreferences.preferredContentMode
            != (plan.desktopUserAgent ? .desktop : .mobile) {
            view.configuration.defaultWebpagePreferences.preferredContentMode =
                plan.desktopUserAgent ? .desktop : .mobile
            view.reload()
        }
    }

    final class Coordinator: NSObject, WKNavigationDelegate {
        var parent: ProxiedWebView
        weak var view: WKWebView?
        var port: UInt16?
        var loaded = false
        var spinnerCap: Task<Void, Never>?

        init(_ parent: ProxiedWebView) {
            self.parent = parent
            self.port = parent.proxyPort
        }

        @objc func pulled(_ control: UIRefreshControl) {
            parent.onRefresh()
            // The spinner stops when the page finishes, the way a browser's
            // does. A rebuild that never loads anything must not leave it
            // spinning for ever, so it is capped.
            spinnerCap?.cancel()
            spinnerCap = Task { [weak control] in
                try? await Task.sleep(for: .seconds(SessionRules.refreshSpinnerSeconds))
                control?.endRefreshing()
            }
        }

        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction,
            decisionHandler: @escaping (WKNavigationActionPolicy) -> Void
        ) {
            let scheme = navigationAction.request.url?.scheme?.lowercased()
            if scheme == "http" || scheme == "https" || scheme == "about" {
                decisionHandler(.allow)
                return
            }
            // tel:, mailto:, an app's own scheme - all of them hand the
            // navigation to something outside the tunnel.
            parent.onBlocked(L("session_external_blocked"))
            decisionHandler(.cancel)
        }

        /// A download would leave the tunnel's page for the system's own
        /// downloader, which does not go through the proxy.
        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationResponse: WKNavigationResponse,
            decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void
        ) {
            guard navigationResponse.canShowMIMEType else {
                parent.onBlocked(L("session_download_blocked"))
                decisionHandler(.cancel)
                return
            }
            decisionHandler(.allow)
        }

        func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
            webView.url.map { parent.onURLChanged($0.absoluteString) }
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            loaded = true
            webView.scrollView.refreshControl?.endRefreshing()
            webView.url.map { parent.onURLChanged($0.absoluteString) }
            parent.onHistoryChanged(webView.canGoBack, webView.canGoForward)
            parent.onPageFinished()
        }

        func webView(
            _ webView: WKWebView,
            didFailProvisionalNavigation navigation: WKNavigation!,
            withError error: Error
        ) {
            webView.scrollView.refreshControl?.endRefreshing()
            // Nothing arrived, so there is no page to preserve: whatever route
            // comes next should load it rather than leave the error sitting.
            loaded = false
            parent.onBlocked(L("session_stalled_hint"))
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            webView.scrollView.refreshControl?.endRefreshing()
        }
    }
}
