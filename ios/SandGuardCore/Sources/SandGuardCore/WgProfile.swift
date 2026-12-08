import Foundation

/// Facts about a wg-quick profile that are safe to show in the UI.
public struct WgProfileFacts: Equatable, Sendable {
    public let addresses: [String]
    public let dnsServers: [String]
    public let endpoints: [String]
    public let allowedIps: [String]
    public let peerCount: Int
    public let hasPresharedKey: Bool
    public let mtu: Int?

    /// Everything routes through the tunnel, so the whole page load is proxied.
    public var routesEverything: Bool {
        allowedIps.contains { $0 == "0.0.0.0/0" || $0 == "::/0" }
    }

    public func summary() -> String {
        var text = addresses.joined(separator: ", ")
        if !endpoints.isEmpty {
            text += " → " + endpoints.joined(separator: ", ")
        }
        return text
    }
}

/// What is wrong with a profile the user tried to import.
public enum ProfileProblem: String, Sendable {
    case notAConfig
    case missingPrivateKey
    case missingAddress
    case missingPeer
    case missingPublicKey
    case missingEndpoint
    case missingAllowedIps
    case invalidKey
}

public struct ProfileError: Error, CustomStringConvertible, Equatable {
    public let problem: ProfileProblem
    public let detail: String

    public init(_ problem: ProfileProblem, _ detail: String) {
        self.problem = problem
        self.detail = detail
    }

    public var description: String { "\(problem.rawValue): \(detail)" }
}

/// Reads wg-quick profiles well enough to validate an import, name it, and show
/// what it does — before the native tunnel is asked to run it.
///
/// The Go side parses the same format for real; this exists so the import screen
/// can reject a mistyped file instantly and without loading the native library.
public enum WgProfileInspector {

    private static let secretKeys: Set<String> = ["privatekey", "presharedkey"]

    public static func inspect(_ configText: String) throws -> WgProfileFacts {
        var section = ""
        var privateKey: String?
        var addresses: [String] = []
        var dnsServers: [String] = []
        var endpoints: [String] = []
        var allowedIps: [String] = []
        var mtu: Int?
        var peerCount = 0
        var publicKeys = 0
        var presharedKey = false
        var peersWithAllowedIps = 0

        for line in configText.split(separator: "\n", omittingEmptySubsequences: false) {
            let stripped = String(line)
                .prefix(while: { $0 != "#" && $0 != ";" })
                .trimmingCharacters(in: .whitespaces)
            if stripped.isEmpty { continue }

            if stripped.hasPrefix("[") && stripped.hasSuffix("]") {
                section = String(stripped.dropFirst().dropLast())
                    .trimmingCharacters(in: .whitespaces)
                    .lowercased()
                if section == "peer" { peerCount += 1 }
                continue
            }

            guard let separator = stripped.firstIndex(of: "=") else { continue }
            let key = String(stripped[stripped.startIndex..<separator])
                .trimmingCharacters(in: .whitespaces)
                .lowercased()
            let value = String(stripped[stripped.index(after: separator)...])
                .trimmingCharacters(in: .whitespaces)

            switch (section, key) {
            case ("interface", "privatekey"): privateKey = value
            case ("interface", "address"): addresses += splitList(value)
            case ("interface", "dns"): dnsServers += splitList(value)
            case ("interface", "mtu"): mtu = Int(value)
            case ("peer", "publickey"): publicKeys += 1
            case ("peer", "presharedkey"): presharedKey = true
            case ("peer", "endpoint"): endpoints.append(value)
            case ("peer", "allowedips"):
                allowedIps += splitList(value)
                peersWithAllowedIps += 1
            default: break
            }

            if secretKeys.contains(key) && !value.isEmpty && !isWireGuardKey(value) {
                throw ProfileError(.invalidKey, key)
            }
        }

        if peerCount == 0 && addresses.isEmpty && privateKey == nil {
            throw ProfileError(.notAConfig, "no [Interface] section found")
        }
        guard let privateKey, !privateKey.isEmpty else {
            throw ProfileError(.missingPrivateKey, "[Interface]")
        }
        _ = privateKey
        if addresses.isEmpty { throw ProfileError(.missingAddress, "[Interface]") }
        if peerCount == 0 { throw ProfileError(.missingPeer, "no [Peer] section") }
        if publicKeys < peerCount { throw ProfileError(.missingPublicKey, "[Peer]") }
        if endpoints.count < peerCount { throw ProfileError(.missingEndpoint, "[Peer]") }
        if peersWithAllowedIps < peerCount { throw ProfileError(.missingAllowedIps, "[Peer]") }

        return WgProfileFacts(
            addresses: addresses,
            dnsServers: dnsServers,
            endpoints: endpoints,
            allowedIps: allowedIps,
            peerCount: peerCount,
            hasPresharedKey: presharedKey,
            mtu: mtu
        )
    }

    public static func isValid(_ configText: String) -> Bool {
        (try? inspect(configText)) != nil
    }

    /// Names an imported profile after its file (`hq-seoul.conf` → `hq-seoul`),
    /// falling back to the peer endpoint host.
    public static func suggestName(
        fileName: String?,
        configText: String,
        taken: Set<String> = []
    ) -> String {
        var fromFile: String?
        if let fileName {
            var name = fileName.split(separator: "/").last.map(String.init) ?? fileName
            if name.hasSuffix(".conf") { name.removeLast(5) }
            if name.hasSuffix(".txt") { name.removeLast(4) }
            let trimmed = name.trimmingCharacters(in: .whitespaces)
            fromFile = trimmed.isEmpty ? nil : trimmed
        }
        var fromEndpoint: String?
        if let facts = try? inspect(configText), let endpoint = facts.endpoints.first {
            let host = endpoint.lastIndex(of: ":").map { String(endpoint[endpoint.startIndex..<$0]) } ?? endpoint
            fromEndpoint = host.trimmingCharacters(in: CharacterSet(charactersIn: "[]"))
        }
        let base = String((fromFile ?? fromEndpoint ?? "wireguard").prefix(40))

        if !taken.contains(base) { return base }
        var suffix = 2
        while taken.contains("\(base) \(suffix)") { suffix += 1 }
        return "\(base) \(suffix)"
    }

    /// Replaces key material with a placeholder so a profile can be logged or shared.
    public static func redact(_ configText: String) -> String {
        configText.split(separator: "\n", omittingEmptySubsequences: false).map { line -> String in
            let text = String(line)
            guard let separator = text.firstIndex(of: "=") else { return text }
            let key = String(text[text.startIndex..<separator])
                .trimmingCharacters(in: .whitespaces)
                .lowercased()
            if secretKeys.contains(key) || key == "publickey" {
                return String(text[text.startIndex..<separator]) + "= <redacted>"
            }
            return text
        }.joined(separator: "\n")
    }

    /// A 32-byte key in base64: 43 characters of payload and one of padding.
    /// Written out rather than as a regex so it reads the same on both sides.
    private static func isWireGuardKey(_ value: String) -> Bool {
        let characters = Array(value)
        guard characters.count == 44 else { return false }
        func isBase64(_ character: Character, allowPadding: Bool) -> Bool {
            character.isLetter && character.isASCII
                || character.isNumber && character.isASCII
                || character == "+" || character == "/"
                || (allowPadding && character == "=")
        }
        for index in 0..<42 where !isBase64(characters[index], allowPadding: false) { return false }
        for index in 42..<44 where !isBase64(characters[index], allowPadding: true) { return false }
        return true
    }

    private static func splitList(_ value: String) -> [String] {
        value.split(whereSeparator: { $0 == "," || $0 == " " || $0 == "\t" })
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
    }
}
