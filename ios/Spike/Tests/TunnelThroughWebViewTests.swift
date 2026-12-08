import SandGuardProxy
import WebKit
import XCTest

@testable import SandGuardSpike

/// The one question an iOS port cannot answer without running something.
///
/// Everything else about the port is arithmetic - the rules are translated and
/// tested, the tunnel compiles and links, the proxy wiring typechecks. What none
/// of that shows is whether a `WKWebView` really leaves by a proxy we hand it,
/// with no system VPN configured. So: bring the tunnel up in-process, point a
/// web view at its loopback proxy, and load a page that only exists on the far
/// side of the tunnel.
///
/// The peer runs on the CI host. A simulator shares the host's network stack,
/// so `127.0.0.1:51820` means the same thing to both.
final class TunnelThroughWebViewTests: XCTestCase {

    /// The wg-quick profile of the peer the workflow started, handed over as an
    /// environment variable (`xcodebuild` forwards `TEST_RUNNER_`-prefixed ones
    /// into the test process with the prefix stripped).
    private var peerConfig: String {
        get throws {
            let environment = ProcessInfo.processInfo.environment
            let value = environment["SANDGUARD_CONF"] ?? environment["TEST_RUNNER_SANDGUARD_CONF"]
            return try XCTUnwrap(
                value,
                "SANDGUARD_CONF is not set: the workflow starts a test peer and passes its profile"
            )
        }
    }

    func testAPageLoadsThroughTheTunnel() throws {
        let tunnel = try startTunnel(dialTimeoutMillis: 15_000)
        addTeardownBlock { tunnel.stop() }

        // Fail here, with the peer's own words, rather than 60 seconds later
        // with "the page did not load".
        try tunnel.wait(forHandshake: 20_000)

        let port = tunnel.proxyPort()
        XCTAssertGreaterThan(port, 0, "the tunnel should be listening on a loopback port")

        // The whole architecture in two lines: a data store that routes through
        // the tunnel's proxy, and a web view built on that store.
        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = ProxyRoute.dataStore(
            proxyPort: UInt16(port),
            persistent: false
        )

        let webView = WKWebView(
            frame: CGRect(x: 0, y: 0, width: 390, height: 844),
            configuration: configuration
        )
        let delegate = LoadWatcher()
        webView.navigationDelegate = delegate

        // 10.7.0.1 exists only inside the tunnel. Reaching it at all is the
        // proof.
        webView.load(URLRequest(url: URL(string: "http://10.7.0.1/")!))
        wait(for: [delegate.finished], timeout: 60)

        if let failure = delegate.failure {
            XCTFail("the page did not load through the tunnel: \(failure)")
            return
        }

        let text = try readBodyText(of: webView)
        XCTAssertTrue(
            text.contains("came through the tunnel"),
            "loaded something, but not the peer's page: \(text)"
        )
    }

    /// Nothing reaches the network around the tunnel.
    ///
    /// The test above would pass even if the proxy were quietly ignored, as
    /// long as the page happened to be reachable some other way. So this one
    /// asks for a public address, which the runner can certainly reach on its
    /// own and the tunnel certainly cannot - its AllowedIPs is 10.7.0.0/24.
    /// Loading it would mean the request went around the route we set.
    ///
    /// "Did not load" here includes hanging. A dial into a tunnel that drops
    /// the packet has nobody to answer it, so the navigation may simply never
    /// end - which is a refusal too, and was what the first run of this test
    /// spent sixty seconds discovering.
    func testAnAddressOutsideTheTunnelIsNotReachedAroundIt() throws {
        let tunnel = try startTunnel(dialTimeoutMillis: 5_000)
        addTeardownBlock { tunnel.stop() }
        try tunnel.wait(forHandshake: 20_000)

        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = ProxyRoute.dataStore(
            proxyPort: UInt16(tunnel.proxyPort()),
            persistent: false
        )
        let webView = WKWebView(frame: .zero, configuration: configuration)
        let delegate = LoadWatcher()
        webView.navigationDelegate = delegate

        webView.load(URLRequest(url: URL(string: "http://example.com/")!))
        let outcome = XCTWaiter().wait(for: [delegate.finished], timeout: 25)

        guard outcome == .completed, delegate.failure == nil else { return }
        let text = try readBodyText(of: webView)
        XCTFail("a public address loaded: the request did not go through the tunnel - \(text.prefix(200))")
    }

    /// gomobile writes `Start` as returning a nullable object *and* taking an
    /// NSError**, so Swift imports it as optional-returning rather than
    /// throwing. The error is only worth reading when the result is nil.
    private func startTunnel(dialTimeoutMillis: Int) throws -> SandguardproxyTunnel {
        let options = try XCTUnwrap(SandguardproxyNewOptions())
        options.dialTimeoutMillis = dialTimeoutMillis

        var error: NSError?
        return try XCTUnwrap(
            SandguardproxyStart(try peerConfig, options, &error),
            "the tunnel did not start: \(error?.localizedDescription ?? "no reason given")"
        )
    }

    private func readBodyText(of webView: WKWebView) throws -> String {
        let read = expectation(description: "body text")
        var text = ""
        webView.evaluateJavaScript("document.body.innerText") { value, _ in
            text = value as? String ?? ""
            read.fulfill()
        }
        wait(for: [read], timeout: 10)
        return text
    }
}

/// Turns the navigation delegate's three endings into one expectation.
private final class LoadWatcher: NSObject, WKNavigationDelegate {
    let finished = XCTestExpectation(description: "the page finished, one way or another")
    private(set) var failure: Error?

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        finished.fulfill()
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        failure = error
        finished.fulfill()
    }

    func webView(
        _ webView: WKWebView,
        didFailProvisionalNavigation navigation: WKNavigation!,
        withError error: Error
    ) {
        failure = error
        finished.fulfill()
    }
}
