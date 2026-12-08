import Foundation
import SandGuardCore

/// A string from the shared resources, by the key the Android app uses.
///
/// Both apps read the same 212 keys — the iOS table is generated from the
/// Android one by `ios/Tools/strings-from-android.py` — so a screen cannot say
/// something different on one platform without somebody deciding it should.
func L(_ key: String) -> String {
    NSLocalizedString(key, bundle: .main, comment: "")
}

func L(_ key: String, _ arguments: CVarArg...) -> String {
    String(format: NSLocalizedString(key, bundle: .main, comment: ""), arguments: arguments)
}

