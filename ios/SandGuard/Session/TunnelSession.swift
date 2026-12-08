import Foundation
import SandGuardCore
import SandGuardProxy
import SwiftUI
import UIKit

/// Why a session ended.
enum FinishReason {
    case user
    case tunnelLost
}

/// One session: a tunnel, and what the screen shows over it.
///
/// The tunnel lives only while the app is in front — iOS suspends it otherwise
/// and the tunnel dies anyway, and Android now does the same on purpose. So
/// `resume()` is the ordinary path rather than the exceptional one, and the
/// page it was showing is kept: a proxy override is a route, not a session, so
/// the page can simply leave by the new port.
@MainActor
final class TunnelSession: ObservableObject {

    enum State: Equatable {
        case starting
        case ready(proxyPort: UInt16)
        /// Open, but its tunnel is down because the window is not on screen.
        case suspended
        case failed(String)
        case finished(FinishReason)

        var proxyPort: UInt16? {
            if case .ready(let port) = self { return port }
            return nil
        }
    }

    @Published private(set) var state: State = .starting
    @Published private(set) var stalled = false

    let profileId: String
    let profileName: String

    private let profiles: ProfileStore
    private let settings: SettingsStore
    private let log: SessionLog

    private var tunnel: SandguardproxyTunnel?
    private var handshake: Task<Void, Never>?
    private var watcher: Task<Void, Never>?

    init(
        profileId: String,
        profileName: String,
        profiles: ProfileStore,
        settings: SettingsStore,
        log: SessionLog
    ) {
        self.profileId = profileId
        self.profileName = profileName
        self.profiles = profiles
        self.settings = settings
        self.log = log
    }

    // MARK: lifecycle

    func start() {
        guard tunnel == nil else { return }
        guard
            let profile = profiles.profiles.first(where: { $0.id == profileId }),
            let configText = profiles.configOf(profile)
        else {
            state = .failed(L("error_no_profile"))
            return
        }

        state = .starting
        log.add("session: starting \(profileName)")

        let options = SandguardproxyNewOptions()
        options?.verbose = settings.verboseLog
        if let mtu = settings.tunnelMtu { options?.mtu = mtu }

        var error: NSError?
        guard let started = SandguardproxyStart(configText, options, &error) else {
            let message = error?.localizedDescription ?? L("error_tunnel", "")
            log.add("session: failed (\(message))")
            state = .failed(message)
            return
        }
        tunnel = started
        log.add("sandguard: tunnel up: http proxy on \(started.proxyPort())")

        // A peer that never answers is a page that never loads and never says
        // why, so the page waits behind the handshake rather than in front of
        // it. Android does the same, with the same timeout.
        handshake?.cancel()
        handshake = Task { [weak self] in
            let failure: String? = await Task.detached {
                do {
                    try started.wait(forHandshake: SessionRules.handshakeTimeoutMillis)
                    return nil
                } catch {
                    return error.localizedDescription
                }
            }.value
            guard let self, !Task.isCancelled else { return }
            if let failure {
                self.log.add("session: failed (\(failure))")
                started.stop()
                self.tunnel = nil
                self.state = .failed(failure)
                return
            }
            self.state = .ready(proxyPort: UInt16(started.proxyPort()))
            self.watchForStall(started)
        }
    }

    /// Rebuilds the tunnel without leaving the page.
    ///
    func reconnect() {
        log.add("session: reconnecting \(profileName)")
        handshake?.cancel()
        tunnel?.stop()
        tunnel = nil
        start()
    }

    /// This window is no longer the one being looked at.
    ///
    /// The tunnel goes down and the page stays. Nothing reads a page that is
    /// not on screen, so a tunnel behind one is a peer kept warm and a
    /// keepalive going out for nobody - and here that cost is per window, so
    /// three open windows were three tunnels for one page being read. The same
    /// rule as the Android build, which has one tunnel to make the same saving.
    func suspend() {
        guard tunnel != nil else { return }
        if case .finished = state { return }
        log.add("session: not on screen, tunnel down (\(profileName))")
        handshake?.cancel()
        watcher?.cancel()
        tunnel?.stop()
        tunnel = nil
        state = .suspended
    }

    /// This window is being looked at again, or the app came back to the front.
    ///
    /// The page stays where it is: a proxy configuration is a route, not a
    /// session, so it can simply leave by the new port.
    func resume() {
        guard let tunnel else {
            if case .finished = state { return }
            reconnect()
            return
        }
        if !tunnel.running() { reconnect() }
    }

    func stop(_ reason: FinishReason) {
        handshake?.cancel()
        watcher?.cancel()
        tunnel?.stop()
        tunnel = nil
        state = .finished(reason)
        log.add("session: stopping (\(reason))")
    }

    /// Watches for a tunnel that sends and never receives — the same rule as
    /// TunnelService.watchForStall.
    private func watchForStall(_ tunnel: SandguardproxyTunnel) {
        watcher?.cancel()
        watcher = Task { [weak self] in
            var lastRx: Int64 = 0
            var lastTx: Int64 = 0
            var stalledSeconds = 0
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(SessionRules.stallSampleSeconds))
                guard let self, tunnel.running() else { return }
                let rx = tunnel.rxBytes()
                let tx = tunnel.txBytes()
                if rx == lastRx && tx > lastTx {
                    stalledSeconds += SessionRules.stallSampleSeconds
                } else {
                    if stalledSeconds >= SessionRules.stallSeconds { self.log.add("session: receiving again") }
                    stalledSeconds = 0
                }
                lastRx = rx
                lastTx = tx
                let isStalled = stalledSeconds >= SessionRules.stallSeconds
                if self.stalled != isStalled {
                    if isStalled { self.log.add("session: nothing received for \(stalledSeconds)s while sending") }
                    self.stalled = isStalled
                }
            }
        }
    }

    /// The exit address, for the ⋮ menu's "check exit IP".
    ///
    /// The call blocks until the request finishes, so it runs off the main
    /// actor rather than freezing the session bar for eight seconds.
    func probeExitAddress() async -> String {
        guard let tunnel else { return L("session_exit_failed") }
        return await Task.detached {
            // Probe returns a nonnull string, so the binding keeps `error` as a
            // parameter instead of importing as throwing.
            var error: NSError?
            let address = tunnel.probe("https://api.ipify.org", timeoutMillis: SessionRules.probeTimeoutMillis, error: &error)
            if error != nil { return L("session_exit_failed") }
            return address
        }.value
    }
}
