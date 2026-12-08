import Foundation

/// A saved page, so a session can be opened without typing a URL.
public struct Bookmark: Equatable, Sendable {
    public let id: String
    public let title: String
    public let url: String
    public let addedAt: Int64
    /// When a session last opened this page; the home screen shows the newest.
    public let lastUsedAt: Int64
    /// The profile this page is reached through, when it is not the default one.
    ///
    /// A saved page usually lives behind one particular tunnel - an internal
    /// wiki on the office profile, a lab dashboard on the lab's - and having to
    /// switch the default before opening it is a step that is easy to forget
    /// and easy to get wrong. Nil means "whatever the default profile is".
    public let profileId: String?
    /// Whether this page's cookies and storage are wiped when its session ends.
    ///
    /// Sites differ in what they are for. A shared dashboard is worth signing
    /// out of every time; the wiki you read all day is not, and clearing it
    /// means a fresh login - and often a fresh OTP - on every visit. Nil means
    /// "whatever the app default says".
    public let clearOnExit: Bool?

    public init(
        id: String,
        title: String,
        url: String,
        addedAt: Int64 = 0,
        lastUsedAt: Int64 = 0,
        profileId: String? = nil,
        clearOnExit: Bool? = nil
    ) {
        self.id = id
        self.title = title
        self.url = url
        self.addedAt = addedAt
        self.lastUsedAt = lastUsedAt
        self.profileId = profileId
        self.clearOnExit = clearOnExit
    }

    /// What the list shows: the title if there is one, else the address itself.
    public func displayName() -> String {
        title.trimmingCharacters(in: .whitespaces).isEmpty ? Bookmarks.shorten(url) : title
    }
}

public enum Bookmarks {

    /// Accepts what someone types: a bare host becomes an https:// address.
    public static func normaliseURL(_ input: String) -> String {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "" }
        if trimmed.hasPrefix("http://") || trimmed.hasPrefix("https://") { return trimmed }
        return "https://\(trimmed)"
    }

    public static func isUsable(_ url: String) -> Bool {
        CredentialMatcher.hostOf(normaliseURL(url)) != nil
    }

    /// Host plus path, without the scheme - enough to tell two bookmarks apart.
    public static func shorten(_ url: String) -> String {
        let body = url.range(of: "://").map { String(url[$0.upperBound...]) } ?? url
        var trimmed = body
        while trimmed.hasSuffix("/") { trimmed.removeLast() }
        return trimmed
    }

    /// The saved page an address belongs to, if there is one.
    ///
    /// The same address wins outright. Failing that, a saved page on the **same
    /// host** counts: a profile is a network, a host lives on one network, and a
    /// link that arrives with a path or a query - or as http where the saved
    /// page is https - is still the same site. Without that, the common case (a
    /// deep link into a site whose home page is bookmarked) would quietly fall
    /// back to the default profile. Among several on one host, a page that names
    /// a profile wins, then the most specific address.
    public static func matching(_ url: String, in bookmarks: [Bookmark]) -> Bookmark? {
        let normalised = normaliseURL(url)
        if let exact = bookmarks.first(where: { $0.url == normalised }) { return exact }
        guard let host = CredentialMatcher.hostOf(normalised) else { return nil }
        return bookmarks
            .filter { CredentialMatcher.hostOf($0.url) == host }
            .max { left, right in
                let leftPinned = left.profileId != nil
                let rightPinned = right.profileId != nil
                if leftPinned != rightPinned { return !leftPinned && rightPinned }
                return left.url.count < right.url.count
            }
    }

    /// Which profile a page opens through when the link did not name one.
    ///
    /// A page pinned to a profile is reached that way however it is opened - the
    /// list, the home screen, or a `sandguard://` link from another app. The
    /// pinned profile has to still exist: one that was deleted falls back to the
    /// default rather than to whichever profile happens to be first.
    public static func fallbackProfileId(pinned: String?, defaultId: String?, known: Set<String>) -> String? {
        if let pinned, known.contains(pinned) { return pinned }
        return defaultId
    }

    /// Whether a session wipes what the page stored, in order of how deliberate
    /// the choice is: what the link said, then what the saved page says, then
    /// the app default.
    ///
    /// The same order as the profile, and for the same reason - somebody who
    /// wrote it down in a link meant it, and somebody who set it on a saved page
    /// meant it for that page however it is opened.
    public static func clearOnExit(asked: Bool?, saved: Bool?, default defaultValue: Bool) -> Bool {
        asked ?? saved ?? defaultValue
    }

    /// A title for a page that did not give one.
    public static func titleFor(_ title: String?, url: String) -> String {
        if let title {
            let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty && !trimmed.hasPrefix("http") { return trimmed }
        }
        return CredentialMatcher.hostOf(url) ?? ""
    }
}
