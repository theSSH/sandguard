import SandGuardCore
import SwiftUI

/// The saved logins for this page, offered when one is detected.
///
/// The copy changes with whether the user has already authenticated: telling
/// somebody who unlocked a moment ago that they are about to be asked for a
/// face is a small lie the screen should not tell.
struct AutofillSheet: View {
    let candidates: [SiteCredential]
    let unlocked: Bool
    let onPick: (SiteCredential) -> Void
    let onSkip: () -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 12) {
                IconTile(systemImage: unlocked ? "key.fill" : "faceid", size: 44)
                VStack(alignment: .leading, spacing: 2) {
                    Text(L("fill_sheet_title")).font(.headline)
                    Text(unlocked ? L("fill_sheet_subtitle_unlocked") : L("fill_sheet_subtitle"))
                        .font(.footnote)
                        .foregroundStyle(Sand.onSurfaceVariant(scheme))
                }
            }

            ForEach(candidates, id: \.id) { credential in
                Button {
                    onPick(credential)
                } label: {
                    SandCard {
                        HStack(spacing: 12) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(
                                    credential.appliesToAnyUsername
                                        ? L("fill_sheet_any_username")
                                        : credential.displayName()
                                )
                                .font(.body.weight(.medium))
                                MonoLine(text: credential.host, color: Sand.faint(scheme))
                            }
                            Spacer(minLength: 0)
                            if credential.hasTotp {
                                Text(L("fill_sheet_hidden_code"))
                                    .font(.caption)
                                    .foregroundStyle(Sand.primary(scheme))
                            }
                            Image(systemName: "chevron.right").foregroundStyle(Sand.faint(scheme))
                        }
                        .padding(Sand.Spec.cardPadding)
                    }
                }
                .buttonStyle(.plain)
            }

            HStack(spacing: 12) {
                Button(L("fill_sheet_skip"), action: onSkip)
                Spacer()
                if candidates.count == 1 {
                    PrimaryButton(
                        text: unlocked ? L("fill_sheet_go_unlocked") : L("fill_sheet_go")
                    ) {
                        onPick(candidates[0])
                    }
                    .frame(maxWidth: 220)
                }
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// What is on screen when a session is over: the timer ran out, or the tunnel
/// went. Closing the screen from under a half-finished login reads as a crash,
/// so the user decides what happens next.
struct SessionEndedSheet: View {
    let onClose: () -> Void
    let onReconnect: () -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            IconTile(systemImage: "bolt.slash", size: 44)
            Text(L("session_lost_title"))
                .font(.headline)
            Text(L("session_lost_body"))
                .font(.footnote)
                .foregroundStyle(Sand.onSurfaceVariant(scheme))

            HStack(spacing: 12) {
                Button(L("session_close"), action: onClose)
                Spacer()
                PrimaryButton(text: L("session_reconnect"), action: onReconnect)
                    .frame(maxWidth: 220)
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
