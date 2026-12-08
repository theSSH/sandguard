import SwiftUI

/// The palette, translated from Theme.kt.
///
/// Material's scheme names are kept rather than renamed to SwiftUI's, so the
/// two files can be read side by side when one of them changes.
enum Sand {
    static func background(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(hex: 0x0E1116) : Color(hex: 0xF4F6F8)
    }

    static func surface(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(hex: 0x161B22) : Color(hex: 0xFFFFFF)
    }

    static func surfaceVariant(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(hex: 0x1B222C) : Color(hex: 0xF0F2F5)
    }

    static func onSurface(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(hex: 0xE6EAF0) : Color(hex: 0x101620)
    }

    static func onSurfaceVariant(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(hex: 0xC6CDD8) : Color(hex: 0x3D4754)
    }

    static func outline(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(hex: 0x262E3A) : Color(hex: 0xDCE1E8)
    }

    static func primary(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(hex: 0x2FB6A6) : Color(hex: 0x0B3D91)
    }

    static func faint(_ scheme: ColorScheme) -> Color {
        onSurfaceVariant(scheme).opacity(0.75)
    }

    static let star = Color(hex: 0xE0A83B)
    static let danger = Color(hex: 0xE5726B)

    /// SandGuardSpec, verbatim.
    enum Spec {
        static let screenPadding: CGFloat = 18
        static let cardPadding: CGFloat = 14
        static let cardCorner: CGFloat = 16
        static let panelCorner: CGFloat = 18
        static let fieldCorner: CGFloat = 12
        static let buttonCorner: CGFloat = 16
        static let buttonHeight: CGFloat = 52
        static let sessionBarHeight: CGFloat = 48
        static let sessionPillHeight: CGFloat = 36
    }
}

extension Color {
    init(hex: UInt32) {
        self.init(
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255
        )
    }
}
