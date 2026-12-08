import Foundation

/// Parses `sandguard://` links.
///
/// This is deliberately free of platform types: the deep link rules are the part
/// of the app most worth unit testing, and they are the part an
/// attacker-supplied link reaches first.
///
/// `URLComponents` is not used, and that is the point. It would decode `+` as a
/// space in some paths and reject characters a wg-quick file legitimately
/// carries; the decoding below is the same byte-for-byte one the Android side
/// does, so a link written on one platform means the same thing on the other.
public enum SandGuardLinkParser {

    public static let scheme = "sandguard"

    private static let actionOpen = "open"
    private static let actionImport = "import"

    private static let allowedTargetSchemes: Set<String> = ["http", "https"]

    public static func parse(_ link: String) throws -> SandGuardLink {
        let trimmed = link.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let separator = trimmed.range(of: "://"), separator.lowerBound != trimmed.startIndex else {
            throw SandGuardLinkError(.malformed, "expected \(scheme)://<action>?...")
        }
        let linkScheme = String(trimmed[trimmed.startIndex..<separator.lowerBound])
        guard linkScheme.lowercased() == scheme else {
            throw SandGuardLinkError(.unsupportedScheme, linkScheme)
        }

        let rest = String(trimmed[separator.upperBound...])
        let queryStart = rest.firstIndex(of: "?")
        let actionPart = queryStart.map { String(rest[rest.startIndex..<$0]) } ?? rest
        let action = actionPart.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased()
        let query = queryStart.map { String(rest[rest.index(after: $0)...]) } ?? ""
        let params = parseQuery(query)

        switch action {
        case actionOpen: return try parseOpen(params)
        case actionImport: return try parseImport(params)
        case "": throw SandGuardLinkError(.unknownAction, "no action in the link")
        default: throw SandGuardLinkError(.unknownAction, action)
        }
    }

    private static func parseOpen(_ params: [String: String]) throws -> SandGuardLink {
        let url = params["url"]?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if url.isEmpty {
            throw SandGuardLinkError(.missingURL, "url is required")
        }
        let targetScheme = url.range(of: "://").map { String(url[url.startIndex..<$0.lowerBound]) }?
            .lowercased() ?? ""
        guard allowedTargetSchemes.contains(targetScheme) else {
            // javascript:, intent:, file: and content: would run against the app
            // itself rather than through the tunnel.
            throw SandGuardLinkError(.unsupportedURLScheme, targetScheme.isEmpty ? url : targetScheme)
        }
        let afterScheme = url.range(of: "://").map { String(url[$0.upperBound...]) } ?? ""
        if afterScheme.isEmpty {
            throw SandGuardLinkError(.missingURL, "url has no host")
        }

        return .openSession(
            url: url,
            profileRef: params["profile"]?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty,
            clearBrowsingDataOnExit: params["clear"].map(parseBoolean),
            desktopUserAgent: params["desktop"].map(parseBoolean) ?? false
        )
    }

    private static func parseImport(_ params: [String: String]) throws -> SandGuardLink {
        guard let configText = params["conf"], !configText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        else {
            throw SandGuardLinkError(.missingConfig, "conf is required")
        }
        return .importProfile(
            name: params["name"]?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty,
            configText: try decodeConfig(configText)
        )
    }

    // A `timeout` in a link written before sessions stopped having one is read
    // and ignored rather than refused: the link still says what it is for, and
    // refusing it would break something somebody wrote down.

    private static func parseBoolean(_ raw: String) -> Bool {
        ["1", "true", "yes", "on"].contains(raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
    }

    /// A profile pushed through a link may be percent-encoded or base64.
    private static func decodeConfig(_ value: String) throws -> String {
        if value.range(of: "[Interface]", options: .caseInsensitive) != nil { return value }
        guard
            let data = Data(base64Encoded: value.trimmingCharacters(in: .whitespacesAndNewlines)),
            let decoded = String(data: data, encoding: .utf8)
        else {
            throw SandGuardLinkError(.missingConfig, "conf is neither a wg-quick file nor base64")
        }
        guard decoded.range(of: "[Interface]", options: .caseInsensitive) != nil else {
            throw SandGuardLinkError(.missingConfig, "conf does not look like a wg-quick file")
        }
        return decoded
    }

    /// Percent-decodes a query string. `+` is left alone on purpose: it is a
    /// literal character in base64 profiles and in WireGuard keys, and turning
    /// it into a space corrupts them.
    private static func parseQuery(_ query: String) -> [String: String] {
        if query.isEmpty { return [:] }
        var params: [String: String] = [:]
        for pair in query.split(separator: "&", omittingEmptySubsequences: true) {
            let text = String(pair)
            let rawKey: String
            let rawValue: String
            if let separator = text.firstIndex(of: "=") {
                rawKey = String(text[text.startIndex..<separator])
                rawValue = String(text[text.index(after: separator)...])
            } else {
                rawKey = text
                rawValue = ""
            }
            let key = percentDecode(rawKey).lowercased()
            if key.isEmpty { continue }
            // First wins, as on Android: a second `url=` must not overwrite the
            // one that was already checked.
            if params[key] == nil { params[key] = percentDecode(rawValue) }
        }
        return params
    }

    private static func percentDecode(_ value: String) -> String {
        if !value.contains("%") { return value }
        let input = Array(value.utf8)
        var decoded = [UInt8]()
        decoded.reserveCapacity(input.count)
        var index = 0
        while index < input.count {
            if input[index] == UInt8(ascii: "%"), index + 2 < input.count,
               let high = hexValue(input[index + 1]), let low = hexValue(input[index + 2]) {
                decoded.append(UInt8(high << 4 | low))
                index += 3
                continue
            }
            decoded.append(input[index])
            index += 1
        }
        return String(decoding: decoded, as: UTF8.self)
    }

    private static func hexValue(_ byte: UInt8) -> Int? {
        switch byte {
        case UInt8(ascii: "0")...UInt8(ascii: "9"): return Int(byte - UInt8(ascii: "0"))
        case UInt8(ascii: "a")...UInt8(ascii: "f"): return Int(byte - UInt8(ascii: "a")) + 10
        case UInt8(ascii: "A")...UInt8(ascii: "F"): return Int(byte - UInt8(ascii: "A")) + 10
        default: return nil
        }
    }
}

extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}
