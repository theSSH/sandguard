import SwiftUI

/// The shared pieces every screen is built from, translated from Components.kt.
/// Same names, so a change on one side is easy to find on the other.

/// The title row at the top of a tab.
struct ScreenHeader<Leading: View, Action: View>: View {
    let title: String
    @ViewBuilder var leading: () -> Leading
    @ViewBuilder var action: () -> Action

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        HStack(spacing: 10) {
            leading()
            Text(title)
                .font(.title3.weight(.semibold))
                .foregroundStyle(Sand.onSurface(scheme))
            Spacer(minLength: 0)
            action()
        }
        .padding(.horizontal, Sand.Spec.screenPadding)
        .padding(.vertical, 14)
    }
}

extension ScreenHeader where Leading == EmptyView, Action == EmptyView {
    init(_ title: String) {
        self.init(title: title, leading: { EmptyView() }, action: { EmptyView() })
    }
}

extension ScreenHeader where Action == EmptyView {
    init(title: String, @ViewBuilder leading: @escaping () -> Leading) {
        self.init(title: title, leading: leading, action: { EmptyView() })
    }
}

/// A quiet label above a group, with room for an action on the right.
struct SectionHeader<Action: View>: View {
    let title: String
    @ViewBuilder var action: () -> Action

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        HStack(spacing: 10) {
            Text(title)
                .font(.footnote.weight(.semibold))
                .foregroundStyle(Sand.faint(scheme))
            Rectangle()
                .fill(Sand.outline(scheme))
                .frame(height: 1)
            action()
        }
    }
}

extension SectionHeader where Action == EmptyView {
    init(_ title: String) {
        self.init(title: title, action: { EmptyView() })
    }
}

/// The rounded panel everything sits in.
struct SandCard<Content: View>: View {
    var selected = false
    @ViewBuilder var content: () -> Content

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        content()
            .background(Sand.surface(scheme))
            .clipShape(RoundedRectangle(cornerRadius: Sand.Spec.cardCorner, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: Sand.Spec.cardCorner, style: .continuous)
                    .stroke(
                        selected ? Sand.primary(scheme) : Sand.outline(scheme),
                        lineWidth: selected ? 1.5 : 1
                    )
            )
    }
}

/// The one filled button on a screen.
struct PrimaryButton: View {
    let text: String
    var systemImage: String?
    var enabled = true
    let action: () -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let systemImage { Image(systemName: systemImage) }
                Text(text).font(.body.weight(.semibold))
            }
            .frame(maxWidth: .infinity)
            .frame(height: Sand.Spec.buttonHeight)
            .foregroundStyle(.white)
            .background(enabled ? Sand.primary(scheme) : Sand.primary(scheme).opacity(0.35))
            .clipShape(RoundedRectangle(cornerRadius: Sand.Spec.buttonCorner, style: .continuous))
        }
        .disabled(!enabled)
    }
}

/// A small toggling pill - the timer and "clear on exit" controls are these.
struct SandChip: View {
    let text: String
    var systemImage: String?
    var selected = false
    let action: () -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let systemImage { Image(systemName: systemImage).font(.caption) }
                Text(text).font(.subheadline)
            }
            .padding(.horizontal, 12)
            .frame(height: Sand.Spec.sessionPillHeight)
            .foregroundStyle(selected ? Color.white : Sand.onSurfaceVariant(scheme))
            .background(selected ? Sand.primary(scheme) : Sand.surfaceVariant(scheme))
            .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}

/// A header's text action, the quiet counterpart to PrimaryButton.
struct HeaderAction: View {
    let text: String
    let action: () -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Button(text, action: action)
            .font(.subheadline.weight(.medium))
            .foregroundStyle(Sand.primary(scheme))
    }
}

/// An address, a key, a port: things read character by character.
struct MonoLine: View {
    let text: String
    var color: Color?

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Text(text)
            .font(.system(.footnote, design: .monospaced))
            .foregroundStyle(color ?? Sand.onSurfaceVariant(scheme))
            .lineLimit(1)
            .truncationMode(.tail)
    }
}

/// The rounded square a leading icon sits in.
struct IconTile: View {
    let systemImage: String
    var size: CGFloat = 36

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: size * 0.46))
            .foregroundStyle(Sand.primary(scheme))
            .frame(width: size, height: size)
            .background(Sand.surfaceVariant(scheme))
            .clipShape(RoundedRectangle(cornerRadius: size * 0.3, style: .continuous))
    }
}

/// A label and a switch, with room for a line explaining what it does.
struct ToggleRow: View {
    let label: String
    var help: String?
    @Binding var isOn: Bool

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(label).font(.body)
                if let help {
                    Text(help)
                        .font(.footnote)
                        .foregroundStyle(Sand.onSurfaceVariant(scheme))
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            Spacer(minLength: 0)
            Toggle("", isOn: $isOn).labelsHidden()
        }
    }
}
