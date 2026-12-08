import Foundation
import SwiftUI

/// One session window that is open right now.
struct OpenWindow: Identifiable, Equatable {
    let id: String
    let profileId: String
    let profileName: String
    var title: String
    var url: String
    var focusedAt: TimeInterval
}

/// The windows the app currently has open, newest-looked-at first.
///
/// On Android a window is a task of its own, and this list exists because
/// nothing else can see them: the notification cannot name the page it is
/// holding open and recents buries the window after a few app switches. An
/// iPhone app has one scene and no tasks, so a "window" here is a tab inside the
/// app, and this is the list the home screen offers to switch between them.
///
/// The tunnel constraint that made this fraught on Android is gone: a proxy is
/// per data store on iOS, not process-wide, so two tabs on two profiles can be
/// up at once and neither has to displace the other.
@MainActor
final class OpenWindows: ObservableObject {

    @Published private(set) var windows: [OpenWindow] = []

    /// Which window the app should be showing, if any.
    @Published var front: String?

    func opened(id: String, profileId: String, profileName: String, url: String) {
        if let position = windows.firstIndex(where: { $0.id == id }) {
            windows[position].url = url
            return
        }
        windows.append(
            OpenWindow(
                id: id,
                profileId: profileId,
                profileName: profileName,
                title: "",
                url: url,
                focusedAt: Date().timeIntervalSince1970
            )
        )
        sort()
    }

    func describing(id: String, title: String, url: String) {
        guard let position = windows.firstIndex(where: { $0.id == id }) else { return }
        windows[position].title = title
        windows[position].url = url
    }

    func focused(_ id: String) {
        guard let position = windows.firstIndex(where: { $0.id == id }) else { return }
        windows[position].focusedAt = Date().timeIntervalSince1970
        sort()
    }

    func closed(_ id: String) {
        windows.removeAll { $0.id == id }
        if front == id { front = nil }
    }

    func bringToFront(_ id: String) {
        focused(id)
        front = id
    }

    private func sort() {
        windows.sort { $0.focusedAt > $1.focusedAt }
    }
}

/// A window that is open right now: what it is showing, and through which
/// tunnel. Tapping it hands that window back.
struct OpenWindowRow: View {
    let window: OpenWindow
    let onSwitch: () -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        SandCard {
            HStack(spacing: 12) {
                Image(systemName: "square.on.square").foregroundStyle(Sand.primary(scheme))
                VStack(alignment: .leading, spacing: 2) {
                    Text(window.title.isEmpty ? window.url : window.title)
                        .font(.body.weight(.medium))
                        .lineLimit(1)
                    MonoLine(text: window.url, color: Sand.faint(scheme))
                    HStack(spacing: 4) {
                        Image(systemName: "shield.fill").font(.system(size: 10))
                        Text(window.profileName).font(.caption)
                    }
                    .foregroundStyle(Sand.primary(scheme))
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, Sand.Spec.cardPadding)
            .padding(.vertical, 13)
            .contentShape(Rectangle())
            .onTapGesture(perform: onSwitch)
        }
    }
}
