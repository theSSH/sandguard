import SandGuardCore
import SwiftUI


/// The one bar at the top of a session: where you are, how long is left, the
/// key, and the menu. One line and 48 points, as on Android.
struct SessionChrome: View {
    let url: String
    let canGoBack: Bool
    let canGoForward: Bool
    let desktop: Bool
    let bookmarked: Bool
    let hasLogin: Bool

    let onNavigate: (String) -> Void
    let onBack: () -> Void
    let onForward: () -> Void
    let onReload: () -> Void
    let onFill: () -> Void
    let onClose: () -> Void
    let onToggleDesktop: () -> Void
    let onToggleBookmark: () -> Void
    let onCheckExit: () -> Void
    let onReportPage: () -> Void
    let onReconnect: () -> Void
    let onOpenBookmarks: () -> Void

    @Environment(\.colorScheme) private var scheme
    @FocusState private var editing: Bool
    @State private var draft = ""

    /// Under a minute left, the timer stops being background information.
    var body: some View {
        HStack(spacing: 6) {
            HStack(spacing: 8) {
                Image(systemName: "lock.fill")
                    .font(.caption)
                    .foregroundStyle(Sand.primary(scheme))

                if editing {
                    TextField("", text: $draft)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .focused($editing)
                        .submitLabel(.go)
                        .onSubmit {
                            editing = false
                            onNavigate(draft)
                        }
                    Button {
                        draft = ""
                    } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(Sand.faint(scheme))
                    }
                    .accessibilityLabel(L("session_clear_address"))
                } else {
                    Text(CredentialMatcher.hostOf(url) ?? url)
                        .font(.system(.footnote, design: .monospaced))
                        .lineLimit(1)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            // Chrome selects the whole address on a tap; this is
                            // the same thing, and typing replaces it.
                            draft = url
                            editing = true
                        }

                }
            }
            .padding(.horizontal, 10)
            .frame(height: Sand.Spec.sessionPillHeight)
            .background(Sand.surfaceVariant(scheme))
            .clipShape(RoundedRectangle(cornerRadius: Sand.Spec.fieldCorner, style: .continuous))

            if hasLogin {
                Button(action: onFill) {
                    Image(systemName: "key.fill").foregroundStyle(Sand.primary(scheme))
                }
                .accessibilityLabel(L("session_fill"))
            }

            Menu {
                // The row of one-tap controls the Android menu opens with.
                Button(L("session_back"), systemImage: "chevron.left", action: onBack).disabled(!canGoBack)
                Button(L("session_forward"), systemImage: "chevron.right", action: onForward).disabled(!canGoForward)
                Button(L("session_reload"), systemImage: "arrow.clockwise", action: onReload)

                Divider()

                Button(
                    bookmarked ? L("menu_bookmark_remove") : L("menu_bookmark_this"),
                    systemImage: bookmarked ? "star.fill" : "star",
                    action: onToggleBookmark
                )
                Button(L("menu_bookmarks"), systemImage: "list.star", action: onOpenBookmarks)
                Button(L("session_exit_check"), systemImage: "globe", action: onCheckExit)
                Button(
                    desktop ? L("session_mobile") : L("session_desktop"),
                    systemImage: desktop ? "iphone" : "desktopcomputer",
                    action: onToggleDesktop
                )
                Button(L("session_reconnect"), systemImage: "arrow.triangle.2.circlepath", action: onReconnect)
                Button(L("menu_page_report"), systemImage: "ladybug", action: onReportPage)
            } label: {
                Image(systemName: "ellipsis").foregroundStyle(Sand.onSurfaceVariant(scheme))
            }
            .accessibilityLabel(L("menu"))

            Button(action: onClose) {
                Image(systemName: "xmark").foregroundStyle(Sand.onSurfaceVariant(scheme))
            }
            .accessibilityLabel(L("session_close"))
        }
        .padding(.horizontal, 10)
        .frame(height: Sand.Spec.sessionBarHeight)
        .background(Sand.surface(scheme))
        .overlay(alignment: .bottom) {
            Rectangle().fill(Sand.outline(scheme)).frame(height: 1)
        }
    }
}
