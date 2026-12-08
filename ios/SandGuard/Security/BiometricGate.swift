import LocalAuthentication
import SwiftUI
import UIKit

/// The Face ID check in front of saved logins.
///
/// An unlock lasts until the screen goes off, the way a secure folder does: one
/// check covers opening the tab, revealing a password and filling a form —
/// across sessions, because a session that ends when its timer runs out is not
/// a reason to ask for a face again. Locking the phone, or `lock()`, ends it.
///
/// Android hangs this on ACTION_SCREEN_OFF; iOS has
/// `protectedDataWillBecomeUnavailable`, which fires when the device locks and
/// means the same thing.
@MainActor
final class BiometricGate: ObservableObject {

    static let shared = BiometricGate()

    @Published private(set) var isUnlocked = false

    private var observer: NSObjectProtocol?

    private init() {
        observer = NotificationCenter.default.addObserver(
            forName: UIApplication.protectedDataWillBecomeUnavailableNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.lock() }
        }
    }

    /// True when the device can ask for a face, a fingerprint, or a passcode.
    var isAvailable: Bool {
        LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
    }

    func lock() { isUnlocked = false }

    /// Runs `onUnlocked` once the user has proved who they are, immediately if
    /// they did so a moment ago.
    ///
    /// With no biometrics and no passcode configured there is nothing to check:
    /// the call goes through, because refusing would leave the feature unusable
    /// on a device whose owner has already chosen not to lock it.
    func require(
        reason: String,
        onUnlocked: @escaping () -> Void,
        onDenied: @escaping (String) -> Void = { _ in }
    ) {
        if isUnlocked {
            onUnlocked()
            return
        }
        let context = LAContext()
        context.localizedFallbackTitle = ""
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else {
            isUnlocked = true
            onUnlocked()
            return
        }
        context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason) { success, error in
            Task { @MainActor in
                if success {
                    self.isUnlocked = true
                    onUnlocked()
                } else {
                    onDenied(error?.localizedDescription ?? L("unlock_denied"))
                }
            }
        }
    }
}
