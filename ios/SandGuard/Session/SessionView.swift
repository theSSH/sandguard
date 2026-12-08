import SandGuardCore
import Combine
import SwiftUI
import UIKit
import WebKit

/// The whole point of the app: a link brings the tunnel up, shows the page
/// through it, and closes both when the timer runs out.
struct SessionView: View {
    let plan: SessionPlan

    @EnvironmentObject private var state: AppState
    @EnvironmentObject private var gate: BiometricGate
    @Environment(\.colorScheme) private var scheme

    @StateObject private var session: SessionHolder = SessionHolder()

    @State private var webView: WKWebView?
    @State private var pageURL = ""
    @State private var canGoBack = false
    @State private var canGoForward = false
    @State private var desktop = false
    @State private var note: String?
    @State private var expiry: FinishReason?

    @State private var offering: [SiteCredential] = []
    @State private var watchingOtpFor: SiteCredential?
    @State private var offeredFor = ""
    @State private var probeForLogin = 0
    @State private var bookmarksOpen = false

    var body: some View {
        VStack(spacing: 0) {
            SessionChrome(
                url: pageURL,
                canGoBack: canGoBack,
                canGoForward: canGoForward,
                desktop: desktop,
                bookmarked: state.bookmarks.forURL(pageURL)?.url == Bookmarks.normaliseURL(pageURL),
                hasLogin: !state.credentials.candidatesFor(pageURL).isEmpty,
                onNavigate: { load($0) },
                onBack: { webView?.goBack() },
                onForward: { webView?.goForward() },
                onReload: refresh,
                onFill: { offer(state.credentials.candidatesFor(pageURL)) },
                onClose: close,
                onToggleDesktop: { desktop.toggle() },
                onToggleBookmark: toggleBookmark,
                onCheckExit: checkExit,
                onReportPage: reportPage,
                onReconnect: {
                    state.say(L("session_reconnecting"))
                    session.session?.reconnect()
                },
                onOpenBookmarks: { bookmarksOpen = true }
            )

            ZStack {
                if let port = session.session?.state.proxyPort ?? session.lastPort {
                    ProxiedWebView(
                        plan: plan,
                        proxyPort: port,
                        onWebView: { webView = $0 },
                        onRefresh: refresh,
                        onURLChanged: { url in
                            if url != pageURL { state.log.add("page: \(url)") }
                            pageURL = url
                        },
                        onPageFinished: { probeForLogin += 1 },
                        onHistoryChanged: { back, forward in
                            canGoBack = back
                            canGoForward = forward
                        },
                        onBlocked: { message in
                            state.log.add("page blocked or failed: \(message)")
                            note = message
                        }
                    )
                }

                cover

                if session.session?.stalled == true {
                    VStack {
                        StallBanner()
                        Spacer()
                    }
                    .padding(14)
                }

                if let note {
                    VStack {
                        Spacer()
                        PageNote(text: note)
                    }
                    .padding(14)
                    .task(id: note) {
                        try? await Task.sleep(for: .seconds(SessionRules.noteSeconds))
                        self.note = nil
                    }
                }
            }
        }
        .background(Sand.background(scheme))
        .task { start() }
        .onChange(of: pageURL) { _, url in
            state.windows.describing(
                id: plan.id.uuidString,
                title: Bookmarks.titleFor(webView?.title, url: url),
                url: url
            )
        }
        .onAppear { state.windows.focused(plan.id.uuidString) }
        .onChange(of: session.session?.state) { _, value in
            guard case .finished(let reason) = value else { return }
            if reason == .user { dismiss() } else { expiry = reason }
        }
        .onChange(of: probeForLogin) { _, _ in probeForLoginForm() }
        // The banner is on the page; this is for the person who is looking at
        // the keyboard rather than the page. Android says it too.
        .onChange(of: session.session?.stalled) { _, value in
            if value == true { state.say(L("session_stalled")) }
        }
        .sheet(isPresented: Binding(get: { !offering.isEmpty }, set: { if !$0 { offering = [] } })) {
            AutofillSheet(
                candidates: offering,
                unlocked: gate.isUnlocked,
                onPick: { fill($0) },
                onSkip: { offering = [] }
            )
            .presentationDetents([.medium])
        }
        .sheet(isPresented: $bookmarksOpen) {
            NavigationStack {
                List(state.bookmarks.bookmarks, id: \.id) { bookmark in
                    Button {
                        bookmarksOpen = false
                        load(bookmark.url)
                    } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(bookmark.displayName())
                            MonoLine(text: Bookmarks.shorten(bookmark.url))
                        }
                    }
                }
                .navigationTitle(L("menu_bookmarks"))
                .navigationBarTitleDisplayMode(.inline)
            }
            .presentationDetents([.medium])
        }
        .sheet(item: Binding(get: { expiry.map(EndedReason.init) }, set: { if $0 == nil { expiry = nil } })) { item in
            SessionEndedSheet(
                onClose: dismiss,
                onReconnect: {
                    expiry = nil
                    session.session?.reconnect()
                }
            )
            .presentationDetents([.height(260)])
        }
    }

    // MARK: what covers the page

    @ViewBuilder private var cover: some View {
        switch session.session?.state {
        case .starting:
            // A rebuild under a page that is already there shows the page, not
            // a spinner: only the very first start has nothing to cover.
            if session.lastPort == nil {
                LoadingScreen(message: L("session_starting"))
                    .background(Sand.background(scheme))
            }
        case .failed(let message):
            MessageScreen(message: message, onOpenApp: dismiss, onRetry: { session.session?.reconnect() })
                .background(Sand.background(scheme))
        default:
            EmptyView()
        }
    }

    // MARK: actions

    private func start() {
        session.attach(to: plan, in: state)
        session.session?.start()
    }

    private func dismiss() {
        session.session?.stop(.user)
        state.close(plan)
    }

    private func close() { dismiss() }

    /// Reloading a page whose tunnel has gone is pointless — the request has
    /// nowhere to travel — so a refresh with no tunnel rebuilds the tunnel.
    private func refresh() {
        if session.session?.state.proxyPort != nil && session.session?.stalled != true {
            webView?.reload()
        } else {
            state.say(L("session_reconnecting"))
            session.session?.reconnect()
        }
    }

    private func load(_ address: String) {
        guard let url = URL(string: Bookmarks.normaliseURL(address)) else { return }
        webView?.load(URLRequest(url: url))
    }

    private func toggleBookmark() {
        let normalised = Bookmarks.normaliseURL(pageURL)
        if let existing = state.bookmarks.bookmarks.first(where: { $0.url == normalised }) {
            state.bookmarks.delete(existing.id)
            state.say(L("bookmark_removed"))
        } else {
            state.bookmarks.upsert(
                Bookmark(
                    id: "",
                    title: Bookmarks.titleFor(webView?.title, url: pageURL),
                    url: pageURL,
                    lastUsedAt: Int64(Date().timeIntervalSince1970 * 1000),
                    // Saved from a session on a profile that is not the
                    // default: the page was reached through that tunnel, so pin
                    // it. Saving from the default pins nothing - the page just
                    // follows the default.
                    profileId: plan.profileId == state.settings.defaultProfileId ? nil : plan.profileId
                )
            )
            state.say(L("bookmark_saved"))
        }
    }

    private func checkExit() {
        state.say(L("session_exit_checking"))
        Task {
            let address = await session.session?.probeExitAddress() ?? L("session_exit_failed")
            state.say(L("session_exit_ip", address))
        }
    }

    private func reportPage() {
        guard let webView else {
            state.say(L("session_filled_nothing"))
            return
        }
        webView.evaluateJavaScript(PageReport.script()) { value, _ in
            state.log.add("page report: \(PageReport.readable(value))")
            state.say(L("menu_page_report_done"))
        }
    }

    // MARK: autofill

    /// Offers the saved logins for this page, or goes straight through when the
    /// user has already said that is what they want.
    private func offer(_ candidates: [SiteCredential]) {
        guard !candidates.isEmpty else {
            state.say(L("session_fill_none"))
            return
        }
        if candidates.count == 1 && state.settings.autoSubmitAfterPick {
            fill(candidates[0])
            return
        }
        offering = candidates
    }

    private func fill(_ credential: SiteCredential) {
        offering = []
        gate.require(reason: L("unlock_reason_fill")) {
            performFill(credential)
        } onDenied: { message in
            state.say(message)
        }
    }

    private func performFill(_ credential: SiteCredential) {
        guard let webView else { return }
        let submit = state.settings.autoSubmitAfterPick
        let code = credential.hasTotp
            ? try? Totp.code(secret: credential.totpSecret, timeMillis: Int64(Date().timeIntervalSince1970 * 1000))
            : nil
        let script = PageAutofill.script(
            username: credential.username.isEmpty ? nil : credential.username,
            password: credential.password.isEmpty ? nil : credential.password,
            otp: code,
            submit: submit
        )
        webView.evaluateJavaScript(script) { value, _ in
            let result = PageAutofill.parse(value)
            state.credentials.markUsed(credential.id)
            state.say(filledMessage(result))
            if result.submitted { state.say(L("session_signing_in")) }
            // A two-step login puts the code on screen only after the password
            // is accepted, so watch for the field rather than filling once.
            if credential.hasTotp && !result.otp {
                watchingOtpFor = credential
                watchForOtpField(credential)
            }
        }
    }

    private func filledMessage(_ result: FillResult) -> String {
        guard result.filledAnything else { return L("session_filled_nothing") }
        var fields: [String] = []
        if result.username { fields.append(L("session_field_id")) }
        if result.password { fields.append(L("session_field_password")) }
        if result.otp { fields.append(L("session_field_otp")) }
        return L("session_filled", fields.joined(separator: ", "))
    }

    /// Watches for the code field a two-step login puts up *after* the password
    /// is accepted, and fills a freshly generated code when it appears.
    ///
    /// Polling rather than injecting a listener: nothing the page can call, and
    /// it stops on its own.
    private func watchForOtpField(_ credential: SiteCredential) {
        Task {
            let deadline = Date().addingTimeInterval(TimeInterval(SessionRules.otpWatchSeconds))
            while Date() < deadline, watchingOtpFor?.id == credential.id {
                try? await Task.sleep(for: .milliseconds(SessionRules.otpPollMillis))
                guard let webView else { return }
                // The page may have navigated somewhere this login does not cover.
                guard CredentialMatcher.matches(credentialHost: credential.host, url: pageURL) else {
                    watchingOtpFor = nil
                    return
                }
                let present = await withCheckedContinuation { continuation in
                    webView.evaluateJavaScript(PageAutofill.otpProbeScript()) { value, _ in
                        continuation.resume(returning: PageAutofill.parseOtpProbe(value))
                    }
                }
                guard present else { continue }
                watchingOtpFor = nil
                guard let code = try? Totp.code(
                    secret: credential.totpSecret,
                    timeMillis: Int64(Date().timeIntervalSince1970 * 1000)
                ) else { return }
                webView.evaluateJavaScript(
                    PageAutofill.script(
                        username: nil,
                        password: nil,
                        otp: code,
                        submit: state.settings.autoSubmitAfterPick
                    )
                ) { value, _ in
                    let result = PageAutofill.parse(value)
                    if result.otp { state.say(L("session_filled", L("session_field_otp"))) }
                    if result.submitted { state.say(L("session_signing_in")) }
                }
                return
            }
            watchingOtpFor = nil
        }
    }

    /// After a page settles, ask whether it is a sign-in — and offer if it is.
    private func probeForLoginForm() {
        guard state.settings.autofillSheetOnDetect, offeredFor != pageURL, let webView else { return }
        // The code step of a sign-in already under way is the watcher's job;
        // offering it again here would fill and submit the same form twice.
        guard watchingOtpFor == nil else { return }
        let candidates = state.credentials.candidatesFor(pageURL)
        guard !candidates.isEmpty else { return }
        webView.evaluateJavaScript(PageAutofill.loginProbeScript()) { value, _ in
            guard PageAutofill.parseLoginProbe(value) else { return }
            offeredFor = pageURL
            offer(candidates)
        }
    }
}

/// `FinishReason` has no identity for `sheet(item:)` to key on.
private struct EndedReason: Identifiable {
    let reason: FinishReason
    var id: String { String(describing: reason) }
    init(_ reason: FinishReason) { self.reason = reason }
}

/// Holds this window's view of the shared tunnel, and remembers the last port
/// so the page is not torn down while the tunnel comes back.
///
/// The tunnel itself belongs to `TunnelPool` and is shared with every other
/// window on the same profile - two tunnels from one profile would present the
/// same key to the same peer and fight over the return path.
@MainActor
final class SessionHolder: ObservableObject {
    @Published var session: TunnelSession?
    @Published var lastPort: UInt16?

    private var observer: Task<Void, Never>?
    private var relay: AnyCancellable?

    func attach(to plan: SessionPlan, in state: AppState) {
        guard session == nil else { return }
        let shared = state.tunnels.session(for: plan)
        session = shared
        // Every change the tunnel publishes has to reach this window, not only
        // the port: the state drives what is drawn over the page.
        relay = shared.objectWillChange.sink { [weak self] _ in
            self?.objectWillChange.send()
        }
        observer = Task { [weak self] in
            for await port in shared.$state.map(\.proxyPort).values {
                guard let self else { return }
                if let port { self.lastPort = port }
            }
        }
    }

    deinit { observer?.cancel() }
}

// MARK: - the small screens

struct LoadingScreen: View {
    let message: String
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        VStack(spacing: 14) {
            ProgressView()
            Text(message).font(.subheadline).foregroundStyle(Sand.onSurfaceVariant(scheme))
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

struct MessageScreen: View {
    let message: String
    let onOpenApp: () -> Void
    let onRetry: () -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        VStack(spacing: 20) {
            Text(message)
                .font(.subheadline)
                .multilineTextAlignment(.center)
                .foregroundStyle(Sand.onSurfaceVariant(scheme))
            HStack(spacing: 12) {
                Button(L("session_retry"), action: onRetry)
                PrimaryButton(text: L("session_open_app"), action: onOpenApp)
                    .frame(maxWidth: 180)
            }
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

struct StallBanner: View {
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Text(L("session_no_receive"))
            .font(.footnote)
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
            .background(Sand.surfaceVariant(scheme))
            .clipShape(Capsule())
    }
}

struct PageNote: View {
    let text: String
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "globe")
            Text(text).font(.footnote)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Sand.surfaceVariant(scheme))
        .clipShape(RoundedRectangle(cornerRadius: Sand.Spec.cardCorner, style: .continuous))
    }
}
