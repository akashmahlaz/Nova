import UIKit
import SwiftUI

/// Design tokens taken from the Nova rider canvas (light theme only).
enum Nova {
    // Brand
    static let cobalt = Color(hex: 0x3549D6)
    static let cobaltPressed = Color(hex: 0x26369E)
    static let lime = Color(hex: 0xCFF24A)
    static let onLime = Color(hex: 0x1A2400)
    static let tint = Color(hex: 0xE9EBFF)
    static let onTint = Color(hex: 0x0A1A7A)
    static let avatar = Color(hex: 0xD9DEFF)

    // Text
    static let label = Color.black
    static let secondary = Color(hex: 0x6C6C70)
    static let tertiary = Color(hex: 0x3C3C43)
    static let chevron = Color(hex: 0xAEAEB2)

    // Surfaces
    static let fill = Color(red: 120/255, green: 120/255, blue: 128/255, opacity: 0.12)
    static let field = Color(hex: 0xF2F2F7)
    static let groupedBackground = Color(hex: 0xF2F2F7)
    static let separator = Color(red: 60/255, green: 60/255, blue: 67/255, opacity: 0.18)
    static let dotInactive = Color(red: 60/255, green: 60/255, blue: 67/255, opacity: 0.25)
    static let grabber = Color(red: 60/255, green: 60/255, blue: 67/255, opacity: 0.3)

    // Status
    static let green = Color(hex: 0x1E7F3C)
    static let greenTint = Color(hex: 0xE3F4E8)
    static let red = Color(hex: 0xD70015)
    static let redTint = Color(hex: 0xFFE5E7)
    static let orange = Color(hex: 0xB25000)
    static let orangeTint = Color(hex: 0xFFF1DC)
    static let plate = Color(hex: 0xFFF6CC)
    static let plateBorder = Color(hex: 0x1C1C1E)

    // Map
    static let mapLand = Color(hex: 0xEEF0F3)
    static let mapWater = Color(hex: 0xCFE0F7)
    static let mapPark = Color(hex: 0xD6EBD0)
    static let mapParkLabel = Color(hex: 0x4E7347)
    static let mapBuilding = Color(hex: 0xE4E7EC)
    static let userDot = Color(hex: 0x0088FF)
    static let car = Color(hex: 0x1B1B21)
}

extension Color {
    init(hex: UInt32, opacity: Double = 1) {
        self.init(
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: opacity
        )
    }
}

/// Typography helper. The canvas sets every line with an explicit line height and
/// a global -0.2pt tracking; `lineHeight` is emulated with line spacing.
struct NovaText: ViewModifier {
    var size: CGFloat
    var weight: Font.Weight
    var lineHeight: CGFloat?
    var tracking: CGFloat

    func body(content: Content) -> some View {
        let font = UIFont.systemFont(ofSize: size, weight: weight.uiKit)
        let spacing = max(0, (lineHeight ?? font.lineHeight) - font.lineHeight)
        content
            .font(.system(size: size, weight: weight))
            .tracking(tracking)
            .lineSpacing(spacing)
            .padding(.vertical, spacing / 2)
    }
}

extension View {
    func nova(_ size: CGFloat, _ weight: Font.Weight = .regular, line: CGFloat? = nil, tracking: CGFloat = -0.2) -> some View {
        modifier(NovaText(size: size, weight: weight, lineHeight: line, tracking: tracking))
    }
}

extension Font.Weight {
    var uiKit: UIFont.Weight {
        switch self {
        case .ultraLight: .ultraLight
        case .thin: .thin
        case .light: .light
        case .medium: .medium
        case .semibold: .semibold
        case .bold: .bold
        case .heavy: .heavy
        case .black: .black
        default: .regular
        }
    }
}

/// Canvas glass recipes. Real Liquid Glass is used for controls; sheets and cards
/// use the near-opaque glass the canvas specifies so text stays readable.
extension View {
    /// Glass control: circle buttons, pills, floating chips.
    func glassControl<S: Shape>(_ shape: S) -> some View {
        self.glassEffect(.regular.interactive(), in: shape)
            .shadow(color: .black.opacity(0.12), radius: 14, y: 8)
    }

    /// Glass sheet or card: rgba(255,255,255,0.94) with a soft shadow.
    func glassCard(radius: CGFloat = 34) -> some View {
        self.background(
            RoundedRectangle(cornerRadius: radius, style: .continuous)
                .fill(.white.opacity(0.94))
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: radius, style: .continuous))
                .shadow(color: .black.opacity(0.14), radius: 18, y: 10)
        )
    }

    /// Plain white card used on grouped backgrounds.
    func whiteCard(radius: CGFloat = 20) -> some View {
        self.background(RoundedRectangle(cornerRadius: radius, style: .continuous).fill(.white))
    }
}
