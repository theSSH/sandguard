import Foundation

/// What a fill attempt actually managed to put on the page.
struct FillResult {
    var username = false
    var password = false
    var otp = false
    /// Whether the page's own sign-in button was pressed afterwards.
    var submitted = false
    var passwordFields = 0
    var otpFields = 0

    var filledAnything: Bool { username || password || otp }
}

/// The scripts that read and fill a login form.
///
/// The JavaScript itself is not written here: it is lifted out of the Android
/// `PageAutofill.kt` by `ios/Tools/scripts-from-android.py` and carried in the
/// bundle, so both platforms inject the same script. Every rule in it was put
/// there by a site that broke, and two hand-maintained copies would drift.
enum PageAutofill {

    static func script(username: String?, password: String?, otp: String?, submit: Bool) -> String {
        let body = load("autofill")
        return "(\(body))(\(json(username)), \(json(password)), \(json(otp)), \(submit ? "true" : "false"))"
    }

    static func otpProbeScript() -> String { load("otp-probe") }

    static func loginProbeScript() -> String { load("login-probe") }

    /// Whether a code field is on the page and still empty.
    static func parseOtpProbe(_ value: Any?) -> Bool {
        guard let object = object(from: value) else { return false }
        return (object["present"] as? Bool ?? false) && (object["empty"] as? Bool ?? false)
    }

    /// Whether the page looks like a sign-in at all.
    static func parseLoginProbe(_ value: Any?) -> Bool {
        object(from: value)?["login"] as? Bool ?? false
    }

    static func parse(_ value: Any?) -> FillResult {
        guard let object = object(from: value) else { return FillResult() }
        return FillResult(
            username: object["username"] as? Bool ?? false,
            password: object["password"] as? Bool ?? false,
            otp: object["otp"] as? Bool ?? false,
            submitted: object["submitted"] as? Bool ?? false,
            passwordFields: object["passwordFields"] as? Int ?? 0,
            otpFields: object["otpFields"] as? Int ?? 0
        )
    }

    /// `evaluateJavaScript` hands back a dictionary where the Android bridge
    /// hands back a JSON string, so accept either.
    private static func object(from value: Any?) -> [String: Any]? {
        if let dictionary = value as? [String: Any] { return dictionary }
        guard
            let text = value as? String,
            let data = text.data(using: .utf8),
            let parsed = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
        else { return nil }
        return parsed
    }

    private static func json(_ value: String?) -> String {
        guard let value else { return "null" }
        let data = try? JSONSerialization.data(withJSONObject: [value], options: [])
        guard let data, let array = String(data: data, encoding: .utf8) else { return "null" }
        return String(array.dropFirst().dropLast())
    }

    static func load(_ name: String) -> String {
        guard
            let url = Bundle.main.url(forResource: name, withExtension: "js"),
            let text = try? String(contentsOf: url, encoding: .utf8)
        else {
            assertionFailure("\(name).js is not in the bundle")
            return "null"
        }
        return text
    }
}

/// What the page says about itself, for the ⋮ menu's "report this page".
enum PageReport {

    static func script() -> String { PageAutofill.load("page-report") }

    static func readable(_ value: Any?) -> String {
        guard let object = value as? [String: Any] else { return String(describing: value ?? "") }
        guard
            let data = try? JSONSerialization.data(withJSONObject: object, options: [.sortedKeys]),
            let text = String(data: data, encoding: .utf8)
        else { return String(describing: object) }
        return text
    }
}
