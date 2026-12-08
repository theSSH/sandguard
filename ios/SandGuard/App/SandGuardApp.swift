import SandGuardCore
import SwiftUI

/// Everything the app shares, in one place.
///
/// Android hangs these off the Application object; on iOS they are environment
/// objects, and the session screen reads the same instances the management
/// screens write to.
@MainActor
final class AppState: ObservableObject {
    let settings = SettingsStore()
    let profiles = ProfileStore()
    let bookmarks = BookmarkStore()
    let credentials = CredentialStore()
    let log = SessionLog()
    let windows = OpenWindows()

    /// One tunnel per profile, shared by the windows on it.
    lazy var tunnels = TunnelPool(profiles: profiles, settings: settings, log: log)

    /// The sessions that are open, and which one is on screen.
    ///
    /// Android gives each one its own task, because a link that arrives while
    /// someone is browsing must not replace the page they are reading. An
    /// iPhone app has one scene, so they are tabs inside it — but they are real
    /// windows in the way that matters: each keeps its own data store and its
    /// own page, and none of them displaces another. The *tunnel* is shared by
    /// every window on one profile, because two built from one profile would
    /// present the same key to the same peer and fight over it.
    @Published var sessions: [SessionPlan] = []

    /// The window being looked at.
    ///
    /// The tunnel follows it, and there are four ways it changes - opening a
    /// window, closing one, picking one from the list, dismissing the lot - so
    /// the pool is told from here rather than from each of them.
    @Published var front: SessionPlan.ID? {
        didSet {
            guard front != oldValue else { return }
            tunnels.front(sessions.first { $0.id == front })
        }
    }
    @Published var planError: String?
    @Published var toast: String?

    /// Turns an incoming link — or a tap on the home screen — into a plan.
    ///
    /// The order the profile is chosen in is the Android one, and for the same
    /// reasons: what the link asked for, then the profile pinned to a saved page
    /// with this address, then the default.
    func accept(link: SandGuardLink) {
        guard case let .openSession(url, profileRef, clear, desktop) = link else {
            planError = L("error_link_unknown_action")
            return
        }
        let saved = bookmarks.forURL(url)
        let known = Set(profiles.profiles.map(\.id))
        let fallback = Bookmarks.fallbackProfileId(
            pinned: saved?.profileId,
            defaultId: settings.defaultProfileId,
            known: known
        )
        guard let profile = profiles.resolve(reference: profileRef, fallback: fallback) else {
            planError = profileRef.map { L("error_unknown_profile", $0) } ?? L("error_no_profile")
            return
        }
        if profileRef == nil, let pinned = saved?.profileId, profile.id == pinned {
            log.add("profile: \(profile.name) (pinned to this bookmark)")
        }

        planError = nil
        bookmarks.markUsed(url)
        let plan = SessionPlan(
            url: url,
            profileId: profile.id,
            profileName: profile.name,
            desktopUserAgent: desktop,
            clearBrowsingDataOnExit: Bookmarks.clearOnExit(
                asked: clear,
                saved: saved?.clearOnExit,
                default: settings.clearBrowsingDataOnExit
            )
        )
        sessions.append(plan)
        front = plan.id
        windows.opened(
            id: plan.id.uuidString,
            profileId: profile.id,
            profileName: profile.name,
            url: url
        )
    }

    /// Closes one window. The others carry on: closing one must not take the
    /// tunnel from the rest, which is the rule on Android too.
    func close(_ plan: SessionPlan) {
        sessions.removeAll { $0.id == plan.id }
        windows.closed(plan.id.uuidString)
        tunnels.closed(plan)
        front = sessions.last?.id
    }

    func accept(url: String, profileId: String?) {
        accept(link: .openSession(url: url, profileRef: profileId))
    }

    func say(_ message: String) {
        toast = message
    }
}

/// A resolved session: which page, through which profile.
struct SessionPlan: Identifiable, Equatable {
    let id = UUID()
    let url: String
    let profileId: String
    let profileName: String
    let desktopUserAgent: Bool
    let clearBrowsingDataOnExit: Bool
}

@main
struct SandGuardApp: App {
    @StateObject private var state = AppState()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(state)
                .environmentObject(state.settings)
                .environmentObject(state.profiles)
                .environmentObject(state.bookmarks)
                .environmentObject(state.credentials)
                .environmentObject(state.log)
                .environmentObject(state.windows)
                .environmentObject(BiometricGate.shared)
                .onOpenURL { url in
                    open(url)
                }
                // The tunnel follows the app, and this is the app - asking each
                // window separately meant every mounted one answered.
                .onChange(of: phase) { _, value in
                    switch value {
                    case .background: state.tunnels.suspendAll()
                    case .active: state.tunnels.front(state.sessions.first { $0.id == state.front })
                    default: break
                    }
                }
        }
    }

    /// `sandguard://open?...` and `sandguard://import?...`, as on Android —
    /// and a .conf handed over from Files, Mail or a share sheet, which arrives
    /// here as a file URL rather than a link.
    private func open(_ url: URL) {
        if url.isFileURL {
            importFile(url)
            return
        }
        do {
            switch try SandGuardLinkParser.parse(url.absoluteString) {
            case .openSession:
                state.accept(link: try SandGuardLinkParser.parse(url.absoluteString))
            case .importProfile(let name, let configText):
                let profile = try state.profiles.importProfile(configText: configText, name: name)
                state.say(L("import_added", profile.name))
            }
        } catch {
            state.say(messageFor(error))
        }
    }

    private func importFile(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        do {
            let text = try String(contentsOf: url, encoding: .utf8)
            let profile = try state.profiles.importProfile(configText: text, name: url.lastPathComponent)
            state.say(L("import_added", profile.name))
        } catch {
            state.say(messageFor(error))
        }
    }
}

/// The four tabs, and the session on top of them.
struct RootView: View {
    @EnvironmentObject private var state: AppState
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        TabView {
            ProfilesTab()
                .tabItem { Label(L("tab_profiles"), systemImage: "shield") }
            BookmarksTab()
                .tabItem { Label(L("tab_bookmarks"), systemImage: "star") }
            CredentialsTab()
                .tabItem { Label(L("tab_logins"), systemImage: "key") }
            SettingsTab()
                .tabItem { Label(L("tab_settings"), systemImage: "gearshape") }
        }
        .tint(Sand.primary(scheme))
        .fullScreenCover(
            isPresented: Binding(get: { state.front != nil }, set: { if !$0 { state.front = nil } })
        ) {
            // Every open session stays mounted; only the front one is shown.
            // A window that is merely not on screen keeps its tunnel and its
            // page, so switching back to it is instant and loses nothing.
            ZStack {
                ForEach(state.sessions) { plan in
                    SessionView(plan: plan)
                        .environmentObject(state)
                        .opacity(plan.id == state.front ? 1 : 0)
                        .allowsHitTesting(plan.id == state.front)
                }
            }
            .environmentObject(state)
        }
        .onReceive(state.windows.$front.compactMap { $0 }) { id in
            // The home screen's list of open windows asks for one by name.
            state.front = state.sessions.first { $0.id.uuidString == id }?.id
        }
        .alert(
            state.planError ?? "",
            isPresented: Binding(
                get: { state.planError != nil },
                set: { if !$0 { state.planError = nil } }
            )
        ) {
            Button(L("session_close"), role: .cancel) {}
        }
        .overlay(alignment: .bottom) {
            if let toast = state.toast {
                Text(toast)
                    .font(.footnote)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(Sand.surfaceVariant(scheme))
                    .clipShape(Capsule())
                    .padding(.bottom, 70)
                    .transition(.opacity)
                    .task(id: toast) {
                        try? await Task.sleep(for: .seconds(SessionRules.toastSeconds))
                        state.toast = nil
                    }
            }
        }
    }
}

/// What went wrong, in words a person can act on — Messages.kt.
func messageFor(_ error: Error) -> String {
    if let link = error as? SandGuardLinkError {
        switch link.problem {
        case .unsupportedScheme: return L("error_link_unsupported_scheme")
        case .unknownAction: return L("error_link_unknown_action")
        case .malformed: return L("error_link_malformed")
        case .missingURL: return L("error_link_missing_url")
        case .unsupportedURLScheme: return L("error_link_unsupported_url")
        case .missingConfig: return L("error_link_missing_config")
        }
    }
    if let profile = error as? ProfileError {
        switch profile.problem {
        case .notAConfig: return L("error_profile_not_a_config")
        case .missingPrivateKey: return L("error_profile_missing_private_key")
        case .missingAddress: return L("error_profile_missing_address")
        case .missingPeer: return L("error_profile_missing_peer")
        case .missingPublicKey: return L("error_profile_missing_public_key")
        case .missingEndpoint: return L("error_profile_missing_endpoint")
        case .missingAllowedIps: return L("error_profile_missing_allowed_ips")
        case .invalidKey: return L("error_profile_invalid_key")
        }
    }
    return error.localizedDescription
}
