import Foundation

/// A parsed `sandguard://` link.
///
/// Two actions are supported:
///  - `sandguard://open?url=...` opens a page through a WireGuard profile
///  - `sandguard://import?conf=...` adds an external profile
public enum SandGuardLink: Equatable, Sendable {

    /// Open `url` in the proxied browser view.
    ///
    /// - `profileRef`: profile name or id; `nil` means "the default profile"
    /// - `clearBrowsingDataOnExit`: `nil` means "whatever the app setting says"
    case openSession(
        url: String,
        profileRef: String? = nil,
        clearBrowsingDataOnExit: Bool? = nil,
        desktopUserAgent: Bool = false
    )

    /// Add an external profile carried inside the link itself.
    case importProfile(name: String?, configText: String)
}


/// Why a link could not be turned into an action.
public enum LinkProblem: String, Sendable {
    case unsupportedScheme
    case unknownAction
    case malformed
    case missingURL
    case unsupportedURLScheme
    case missingConfig
}

/// Thrown by `SandGuardLinkParser.parse` with a reason the UI can translate.
public struct SandGuardLinkError: Error, CustomStringConvertible, Equatable {
    public let problem: LinkProblem
    public let detail: String

    public init(_ problem: LinkProblem, _ detail: String) {
        self.problem = problem
        self.detail = detail
    }

    public var description: String { "\(problem.rawValue): \(detail)" }
}
