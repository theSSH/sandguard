import Foundation
import SandGuardCore
import Security
import SwiftUI

// MARK: - Session defaults

/// What a session does when the link did not say, translated from
/// SettingsRepository.kt. UserDefaults where Android uses SharedPreferences.
@MainActor
final class SettingsStore: ObservableObject {

    @Published private(set) var defaultProfileId: String?
    @Published private(set) var clearBrowsingDataOnExit: Bool
    @Published private(set) var autofillSheetOnDetect: Bool
    @Published private(set) var autoSubmitAfterPick: Bool
    @Published private(set) var verboseLog: Bool
    @Published private(set) var tunnelMtu: Int?
    @Published private(set) var language: String?

    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        defaultProfileId = defaults.string(forKey: Key.defaultProfile)
        clearBrowsingDataOnExit = defaults.object(forKey: Key.clear) as? Bool ?? true
        autofillSheetOnDetect = defaults.object(forKey: Key.autofillSheet) as? Bool ?? true
        autoSubmitAfterPick = defaults.object(forKey: Key.autoSubmit) as? Bool ?? true
        verboseLog = defaults.bool(forKey: Key.verbose)
        tunnelMtu = defaults.object(forKey: Key.mtu) as? Int
        language = defaults.string(forKey: Key.language)
    }

    func setDefaultProfile(_ id: String?) {
        defaultProfileId = id
        defaults.set(id, forKey: Key.defaultProfile)
    }

    func setClearBrowsingDataOnExit(_ value: Bool) {
        clearBrowsingDataOnExit = value
        defaults.set(value, forKey: Key.clear)
    }

    func setAutofillSheetOnDetect(_ value: Bool) {
        autofillSheetOnDetect = value
        defaults.set(value, forKey: Key.autofillSheet)
    }

    func setAutoSubmitAfterPick(_ value: Bool) {
        autoSubmitAfterPick = value
        defaults.set(value, forKey: Key.autoSubmit)
    }

    func setVerboseLog(_ value: Bool) {
        verboseLog = value
        defaults.set(value, forKey: Key.verbose)
    }

    func setTunnelMtu(_ value: Int?) {
        tunnelMtu = value
        defaults.set(value, forKey: Key.mtu)
    }

    func setLanguage(_ value: String?) {
        language = value
        // AppleLanguages is what the system reads on next launch; the Android
        // side restarts the activity for the same reason.
        if let value {
            defaults.set([value], forKey: "AppleLanguages")
        } else {
            defaults.removeObject(forKey: "AppleLanguages")
        }
        defaults.set(value, forKey: Key.language)
    }

    private enum Key {
        static let defaultProfile = "default_profile"
        static let clear = "clear_on_exit"
        static let autofillSheet = "autofill_sheet"
        static let autoSubmit = "auto_submit"
        static let verbose = "verbose_log"
        static let mtu = "tunnel_mtu"
        static let language = "language"
    }
}

// MARK: - Profiles

/// A wg-quick profile the app can open a session with.
struct StoredProfile: Identifiable, Equatable, Codable {
    let id: String
    var name: String
    var addedAt: Double
}

/// Profiles and their configuration text.
///
/// The index is plain JSON — a profile's name is not a secret — but the
/// configuration carries a private key, so it lives in the keychain rather than
/// beside it. Android leans on full-disk encryption for the same file; the
/// keychain is the closer equivalent of "useless without the device unlocked".
@MainActor
final class ProfileStore: ObservableObject {

    @Published private(set) var profiles: [StoredProfile] = []

    private let index: URL

    init() {
        let directory = ProfileStore.support.appendingPathComponent("profiles", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        index = directory.appendingPathComponent("index.json")
        profiles = (try? JSONDecoder().decode([StoredProfile].self, from: Data(contentsOf: index))) ?? []
    }

    func configOf(_ profile: StoredProfile) -> String? {
        Keychain.read("profile.\(profile.id)").flatMap { String(data: $0, encoding: .utf8) }
    }

    /// Resolves what a link asked for: an id, then a name, then the fallback.
    func resolve(reference: String?, fallback: String?) -> StoredProfile? {
        if let reference, !reference.isEmpty {
            if let byId = profiles.first(where: { $0.id == reference }) { return byId }
            if let byName = profiles.first(where: { $0.name.caseInsensitiveCompare(reference) == .orderedSame }) {
                return byName
            }
            return nil
        }
        if let fallback, let match = profiles.first(where: { $0.id == fallback }) { return match }
        return profiles.first
    }

    @discardableResult
    func importProfile(configText: String, name: String?) throws -> StoredProfile {
        _ = try WgProfileInspector.inspect(configText)
        let taken = Set(profiles.map(\.name))
        let profile = StoredProfile(
            id: UUID().uuidString,
            name: WgProfileInspector.suggestName(fileName: name, configText: configText, taken: taken),
            addedAt: Date().timeIntervalSince1970
        )
        Keychain.write("profile.\(profile.id)", Data(configText.utf8))
        profiles.append(profile)
        save()
        return profile
    }

    func rename(_ id: String, to name: String) {
        guard let position = profiles.firstIndex(where: { $0.id == id }) else { return }
        profiles[position].name = name
        save()
    }

    func delete(_ id: String) {
        Keychain.delete("profile.\(id)")
        profiles.removeAll { $0.id == id }
        save()
    }

    func facts(of profile: StoredProfile) -> WgProfileFacts? {
        guard let text = configOf(profile) else { return nil }
        return try? WgProfileInspector.inspect(text)
    }

    private func save() {
        try? JSONEncoder().encode(profiles).write(to: index, options: .atomic)
    }

    static var support: URL {
        let url = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }
}

// MARK: - Bookmarks

/// Saved pages. Plain app-private storage: a bookmark is not a secret.
@MainActor
final class BookmarkStore: ObservableObject {

    @Published private(set) var bookmarks: [Bookmark] = []

    private let file: URL

    init() {
        file = ProfileStore.support.appendingPathComponent("bookmarks.json")
        bookmarks = (try? JSONDecoder().decode([StoredBookmark].self, from: Data(contentsOf: file)))?
            .map(\.bookmark) ?? []
    }

    @discardableResult
    func upsert(_ bookmark: Bookmark) -> Bookmark {
        let stored = Bookmark(
            id: bookmark.id.isEmpty ? UUID().uuidString : bookmark.id,
            title: bookmark.title,
            url: Bookmarks.normaliseURL(bookmark.url),
            addedAt: bookmark.addedAt > 0 ? bookmark.addedAt : Int64(Date().timeIntervalSince1970 * 1000),
            lastUsedAt: bookmark.lastUsedAt,
            profileId: bookmark.profileId,
            clearOnExit: bookmark.clearOnExit
        )
        if let position = bookmarks.firstIndex(where: { $0.id == stored.id }) {
            bookmarks[position] = stored
        } else {
            bookmarks.append(stored)
        }
        save()
        return stored
    }

    /// Notes that a session opened this page. A page that was never bookmarked
    /// is not added here: the list is of saved pages, not of history.
    func markUsed(_ url: String) {
        let normalised = Bookmarks.normaliseURL(url)
        guard let position = bookmarks.firstIndex(where: { $0.url == normalised }) else { return }
        let existing = bookmarks[position]
        bookmarks[position] = Bookmark(
            id: existing.id,
            title: existing.title,
            url: existing.url,
            addedAt: existing.addedAt,
            lastUsedAt: Int64(Date().timeIntervalSince1970 * 1000),
            profileId: existing.profileId,
            clearOnExit: existing.clearOnExit
        )
        save()
    }

    func forURL(_ url: String) -> Bookmark? { Bookmarks.matching(url, in: bookmarks) }

    func recent(_ count: Int) -> [Bookmark] {
        bookmarks.filter { $0.lastUsedAt > 0 }.sorted { $0.lastUsedAt > $1.lastUsedAt }.prefix(count).map { $0 }
    }

    func delete(_ id: String) {
        bookmarks.removeAll { $0.id == id }
        save()
    }

    private func save() {
        try? JSONEncoder().encode(bookmarks.map(StoredBookmark.init)).write(to: file, options: .atomic)
    }

    /// Bookmark lives in the shared core, which has no opinion about Codable.
    private struct StoredBookmark: Codable {
        let id: String
        let title: String
        let url: String
        let addedAt: Int64
        let lastUsedAt: Int64
        let profileId: String?
        let clearOnExit: Bool?

        init(_ bookmark: Bookmark) {
            id = bookmark.id
            title = bookmark.title
            url = bookmark.url
            addedAt = bookmark.addedAt
            lastUsedAt = bookmark.lastUsedAt
            profileId = bookmark.profileId
            clearOnExit = bookmark.clearOnExit
        }

        var bookmark: Bookmark {
            Bookmark(
                id: id, title: title, url: url, addedAt: addedAt,
                lastUsedAt: lastUsedAt, profileId: profileId, clearOnExit: clearOnExit
            )
        }
    }
}

// MARK: - Saved logins

/// Saved logins, held in the keychain rather than in a file.
///
/// Android encrypts a file with a key that never leaves the Keystore; the
/// keychain is the same bargain, and `WhenUnlockedThisDeviceOnly` is the same
/// promise: useless on another device, unreadable while the phone is locked.
/// What is *inside* is gated by BiometricGate in the UI rather than by the item
/// itself — an item that demands authentication per read cannot render the list
/// at all, and a session that re-prompts mid-login is one people work around.
@MainActor
final class CredentialStore: ObservableObject {

    @Published private(set) var credentials: [SiteCredential] = []

    private static let account = "credentials"

    init() {
        credentials = (Keychain.read(CredentialStore.account).flatMap {
            try? JSONDecoder().decode([StoredCredential].self, from: $0)
        })?.map(\.credential) ?? []
    }

    func candidatesFor(_ url: String) -> [SiteCredential] {
        CredentialMatcher.candidatesFor(url: url, credentials: credentials)
    }

    @discardableResult
    func upsert(_ credential: SiteCredential) -> SiteCredential {
        let stored = SiteCredential(
            id: credential.id.isEmpty ? UUID().uuidString : credential.id,
            host: CredentialMatcher.normaliseHost(credential.host),
            username: credential.username,
            password: credential.password,
            totpSecret: credential.totpSecret,
            label: credential.label,
            lastUsedAt: credential.lastUsedAt
        )
        if let position = credentials.firstIndex(where: { $0.id == stored.id }) {
            credentials[position] = stored
        } else {
            credentials.append(stored)
        }
        save()
        return stored
    }

    func markUsed(_ id: String) {
        guard let position = credentials.firstIndex(where: { $0.id == id }) else { return }
        let existing = credentials[position]
        credentials[position] = SiteCredential(
            id: existing.id, host: existing.host, username: existing.username,
            password: existing.password, totpSecret: existing.totpSecret,
            label: existing.label, lastUsedAt: Int64(Date().timeIntervalSince1970 * 1000)
        )
        save()
    }

    func delete(_ id: String) {
        credentials.removeAll { $0.id == id }
        save()
    }

    private func save() {
        guard let data = try? JSONEncoder().encode(credentials.map(StoredCredential.init)) else { return }
        Keychain.write(CredentialStore.account, data)
    }

    private struct StoredCredential: Codable {
        let id: String
        let host: String
        let username: String
        let password: String
        let totpSecret: String
        let label: String
        let lastUsedAt: Int64

        init(_ credential: SiteCredential) {
            id = credential.id
            host = credential.host
            username = credential.username
            password = credential.password
            totpSecret = credential.totpSecret
            label = credential.label
            lastUsedAt = credential.lastUsedAt
        }

        var credential: SiteCredential {
            SiteCredential(
                id: id, host: host, username: username, password: password,
                totpSecret: totpSecret, label: label, lastUsedAt: lastUsedAt
            )
        }
    }
}

// MARK: - The log

/// What the session did, in the order it did it. Settings shows it.
@MainActor
final class SessionLog: ObservableObject {

    @Published private(set) var lines: [String] = []

    private static let limit = SessionRules.logCapacity

    func add(_ line: String) {
        let stamp = SessionLog.formatter.string(from: Date())
        lines.append("\(stamp)  \(line)")
        if lines.count > SessionLog.limit { lines.removeFirst(lines.count - SessionLog.limit) }
    }

    func clear() { lines.removeAll() }

    var text: String { lines.joined(separator: "\n") }

    private static let formatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm:ss"
        return formatter
    }()
}

// MARK: - Keychain

/// The smallest keychain wrapper that does the job.
enum Keychain {

    private static let service = "com.genivibe.apps.sandguard"

    static func read(_ account: String) -> Data? {
        var query = base(account)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess else { return nil }
        return result as? Data
    }

    static func write(_ account: String, _ data: Data) {
        let query = base(account)
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            // Not `AfterFirstUnlock`: nothing here is needed while the phone is
            // locked, and `ThisDeviceOnly` keeps it out of a backup.
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
        ]
        if SecItemUpdate(query as CFDictionary, attributes as CFDictionary) == errSecSuccess { return }
        SecItemAdd(query.merging(attributes) { current, _ in current } as CFDictionary, nil)
    }

    static func delete(_ account: String) {
        SecItemDelete(base(account) as CFDictionary)
    }

    private static func base(_ account: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
    }
}
