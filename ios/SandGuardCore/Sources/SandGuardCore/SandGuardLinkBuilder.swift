import Foundation

/// Builds `sandguard://open` links. The app uses it for the "copy link" action
/// so that a link shared into a chat, a bookmark, or a QR code round-trips
/// through `SandGuardLinkParser` unchanged.
public enum SandGuardLinkBuilder {

    public static func openLink(
        url: String,
        profileRef: String? = nil,
        clearBrowsingDataOnExit: Bool? = nil,
        desktopUserAgent: Bool = false
    ) -> String {
        var params: [(String, String)] = [("url", url)]
        if let profileRef { params.append(("profile", profileRef)) }
        if let clearBrowsingDataOnExit {
            params.append(("clear", clearBrowsingDataOnExit ? "1" : "0"))
        }
        if desktopUserAgent { params.append(("desktop", "1")) }

        let query = params.map { "\($0.0)=\(encode($0.1))" }.joined(separator: "&")
        return "\(SandGuardLinkParser.scheme)://open?\(query)"
    }

    /// Percent-encodes everything outside the unreserved set, `+` included.
    private static func encode(_ value: String) -> String {
        var encoded = ""
        encoded.reserveCapacity(value.count)
        for byte in Array(value.utf8) {
            let character = Character(UnicodeScalar(byte))
            let unreserved = (byte < 128 && (character.isLetter || character.isNumber))
                || "-._~".contains(character)
            if unreserved {
                encoded.append(character)
            } else {
                encoded.append("%")
                encoded.append(String(format: "%02X", byte))
            }
        }
        return encoded
    }
}
