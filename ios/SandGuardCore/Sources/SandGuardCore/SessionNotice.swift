import Foundation

/// The three lines a session is described in, wherever it is described.
///
/// Three, because three is what both platforms have and no more: Android's
/// `contentTitle`, `contentText` and `subText`, and iOS's `title`, `subtitle`
/// and `body`. On each they run from most prominent to least, so the same three
/// facts can be handed to either without deciding again which matters most.
///
/// The facts, in that order: which page this is, which saved page it is, and
/// which tunnel it is on.
public struct SessionNotice: Equatable, Sendable {
    /// The page's own title, which is what names the window everywhere else.
    public let title: String
    /// The saved page's name - absent when the page is not a saved one.
    public let subtitle: String?
    /// The tunnel, and how many windows are sharing it.
    public let body: String

    /// Builds the three lines.
    ///
    /// `pageTitle` is preferred over `host` because a page says what it is and
    /// a host only says where it lives; `host` is what there is before the
    /// first page has loaded. `savedName` is the middle line only when the page
    /// really is a saved one - a page opened from a link has a title and a
    /// tunnel and nothing in between, and inventing a middle line from the
    /// address would repeat the top one.
    public static func of(
        pageTitle: String?,
        host: String?,
        savedName: String?,
        profileName: String,
        windows: Int,
        appName: String,
        windowsFormat: (String, Int) -> String
    ) -> SessionNotice {
        func present(_ value: String?) -> String? {
            guard let trimmed = value?.trimmingCharacters(in: .whitespaces), !trimmed.isEmpty else {
                return nil
            }
            return trimmed
        }
        return SessionNotice(
            title: present(pageTitle) ?? present(host) ?? appName,
            subtitle: present(savedName),
            body: windows > 1 ? windowsFormat(profileName, windows) : profileName
        )
    }
}
