import Combine
import Foundation
import SandGuardCore

/// One tunnel per profile, shared by every window on it, and at most one of
/// them running at a time.
///
/// Both halves of that matter, and the first is a correctness rule rather than
/// a saving. WireGuard identifies a peer by its key: two tunnels built from the
/// same profile present the same public key to the same peer, and the peer
/// keeps one endpoint for it. Whichever handshakes last takes the return path,
/// so both windows end up intermittently unable to receive - a session that
/// looks connected and carries nothing, which is the hardest failure here to
/// read. Giving every window on a profile the *same* tunnel makes that
/// impossible rather than unlikely.
///
/// The second half is the saving: a window whose page nobody is looking at does
/// not need a tunnel, and switching between two windows on one profile does not
/// need a second handshake. The Android build reaches the same place from the
/// other side - it has one tunnel because the proxy override is process-wide,
/// and windows on one profile join it.
@MainActor
final class TunnelPool: ObservableObject {

    private var sessions: [String: TunnelSession] = [:]
    /// Which windows are open on each profile, so the last one out closes it.
    private var users: [String: Set<String>] = [:]
    private let profiles: ProfileStore
    private let settings: SettingsStore
    private let log: SessionLog

    init(profiles: ProfileStore, settings: SettingsStore, log: SessionLog) {
        self.profiles = profiles
        self.settings = settings
        self.log = log
    }

    /// The tunnel for this window's profile, building it if this is the first.
    func session(for plan: SessionPlan) -> TunnelSession {
        users[plan.profileId, default: []].insert(plan.id.uuidString)
        if let existing = sessions[plan.profileId] { return existing }
        let created = TunnelSession(
            profileId: plan.profileId,
            profileName: plan.profileName,
            profiles: profiles,
            settings: settings,
            log: log
        )
        sessions[plan.profileId] = created
        return created
    }

    /// A window closed. The tunnel goes only when the last window on it does.
    func closed(_ plan: SessionPlan) {
        users[plan.profileId]?.remove(plan.id.uuidString)
        guard users[plan.profileId]?.isEmpty ?? true else { return }
        users[plan.profileId] = nil
        sessions.removeValue(forKey: plan.profileId)?.stop(.user)
    }

    /// The window being looked at changed.
    ///
    /// Its tunnel comes up and every other one goes down, so only the page
    /// somebody is reading has a tunnel behind it. A switch between two windows
    /// on one profile is not a change at all here: the same tunnel stays up and
    /// nothing is rebuilt.
    func front(_ plan: SessionPlan?) {
        for (profileId, session) in sessions where profileId != plan?.profileId {
            session.suspend()
        }
        guard let plan else { return }
        sessions[plan.profileId]?.resume()
    }

    /// Everything down - the app is no longer on screen at all.
    func suspendAll() {
        for session in sessions.values { session.suspend() }
    }
}
