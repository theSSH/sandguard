import Foundation

/// One saved login for a site.
///
/// A blank `username` means "this login applies whatever the ID is": the entry
/// fills the password (and the code) and leaves the ID field to the user.
public struct SiteCredential: Equatable, Sendable {
    public let id: String
    public let host: String
    public let username: String
    public let password: String
    public let totpSecret: String
    public let label: String
    public let lastUsedAt: Int64

    public init(
        id: String,
        host: String,
        username: String = "",
        password: String = "",
        totpSecret: String = "",
        label: String = "",
        lastUsedAt: Int64 = 0
    ) {
        self.id = id
        self.host = host
        self.username = username
        self.password = password
        self.totpSecret = totpSecret
        self.label = label
        self.lastUsedAt = lastUsedAt
    }

    public var hasTotp: Bool { !totpSecret.isBlank }

    public var appliesToAnyUsername: Bool { username.isBlank }

    /// What the chooser shows when several logins match one site.
    public func displayName() -> String {
        if !label.isBlank { return label }
        if !username.isBlank { return username }
        return host
    }
}

/// Decides which saved logins belong to the page on screen.
///
/// Matching is on the host, because that is what the browser guarantees and what
/// a password is scoped to. A stored `example.com` also covers its subdomains;
/// a stored `id.example.com` does not cover its parent.
public enum CredentialMatcher {

    /// Extracts the host from a URL, without port or credentials.
    public static func hostOf(_ url: String) -> String? {
        guard let separator = url.range(of: "://") else { return nil }
        let withoutScheme = String(url[separator.upperBound...])
        if withoutScheme.isEmpty { return nil }
        let authority = withoutScheme
            .prefix(while: { $0 != "/" && $0 != "?" && $0 != "#" })
        let afterUserInfo = authority.split(separator: "@", omittingEmptySubsequences: false).last ?? ""
        let host = afterUserInfo
            .prefix(while: { $0 != ":" })
            .trimmingCharacters(in: .whitespaces)
            .lowercased()
        return host.isEmpty ? nil : host
    }

    /// Normalises what the user typed into the host field of a credential.
    public static func normaliseHost(_ input: String) -> String {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let host: String
        if trimmed.contains("://") {
            host = hostOf(trimmed) ?? ""
        } else {
            host = String(trimmed.prefix(while: { $0 != "/" }))
        }
        var stripped = host
        if stripped.hasPrefix("*.") { stripped.removeFirst(2) }
        return String(stripped.prefix(while: { $0 != ":" }))
    }

    public static func matches(credentialHost: String, url: String) -> Bool {
        guard let host = hostOf(url) else { return false }
        let stored = normaliseHost(credentialHost)
        if stored.isEmpty { return false }
        return host == stored || host.hasSuffix(".\(stored)")
    }

    /// Candidates for a page, best first: exact host before a parent-domain
    /// match, then most recently used, then named entries before the
    /// any-username fallback.
    public static func candidatesFor(url: String, credentials: [SiteCredential]) -> [SiteCredential] {
        guard let host = hostOf(url) else { return [] }
        return credentials
            .filter { matches(credentialHost: $0.host, url: url) }
            .sorted { left, right in
                let leftExact = normaliseHost(left.host) == host
                let rightExact = normaliseHost(right.host) == host
                if leftExact != rightExact { return leftExact }
                if left.lastUsedAt != right.lastUsedAt { return left.lastUsedAt > right.lastUsedAt }
                if left.appliesToAnyUsername != right.appliesToAnyUsername { return !left.appliesToAnyUsername }
                return left.displayName().lowercased() < right.displayName().lowercased()
            }
    }
}

extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
}
