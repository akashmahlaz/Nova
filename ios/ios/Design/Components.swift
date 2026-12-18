import SwiftUI

// MARK: - Buttons

enum NovaButtonKind { case primary, black, gray, lime, white, destructive }

/// 52pt capsule button used on every canvas screen.
struct NovaButtonStyle: ButtonStyle {
    var kind: NovaButtonKind = .primary
    var height: CGFloat = 52
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .nova(17, .semibold)
            .foregroundStyle(foreground)
            .frame(maxWidth: .infinity, minHeight: height, maxHeight: height)
            .background(Capsule().fill(background(pressed: configuration.isPressed)))
            .opacity(isEnabled ? 1 : 0.45)
            .scaleEffect(configuration.isPressed ? 0.98 : 1)
            .animation(.snappy(duration: 0.18), value: configuration.isPressed)
            .contentShape(Capsule())
    }

    private var foreground: Color {
        switch kind {
        case .primary, .black, .destructive: .white
        case .gray, .white: .black
        case .lime: Nova.onLime
        }
    }

    private func background(pressed: Bool) -> Color {
        switch kind {
        case .primary: pressed ? Nova.cobaltPressed : Nova.cobalt
        case .black: pressed ? Color(hex: 0x2C2C2E) : .black
        case .gray: pressed ? Nova.fill.opacity(1.6) : Nova.fill
        case .lime: Nova.lime
        case .white: .white
        case .destructive: Color(hex: 0xFF3B30)
        }
    }
}

extension ButtonStyle where Self == NovaButtonStyle {
    static var novaPrimary: NovaButtonStyle { NovaButtonStyle(kind: .primary) }
    static var novaBlack: NovaButtonStyle { NovaButtonStyle(kind: .black) }
    static var novaGray: NovaButtonStyle { NovaButtonStyle(kind: .gray) }
    static var novaLime: NovaButtonStyle { NovaButtonStyle(kind: .lime) }
    static var novaDestructive: NovaButtonStyle { NovaButtonStyle(kind: .destructive) }
}

/// 44pt text button in Cobalt (e.g. "I already have an account").
struct NovaTextButtonStyle: ButtonStyle {
    var color: Color = Nova.cobalt
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .nova(17, .medium)
            .foregroundStyle(color)
            .frame(maxWidth: .infinity, minHeight: 44)
            .opacity(configuration.isPressed ? 0.5 : 1)
            .contentShape(Rectangle())
    }
}

extension ButtonStyle where Self == NovaTextButtonStyle {
    static var novaText: NovaTextButtonStyle { NovaTextButtonStyle() }
}

/// Button label with a leading SF Symbol, gap 8.
struct IconLabel: View {
    var title: String
    var systemImage: String
    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: systemImage).font(.system(size: 17, weight: .semibold))
            Text(title)
        }
    }
}

/// 44pt Liquid Glass circle (back, close, locate…).
struct GlassCircleButton: View {
    var systemImage: String
    var size: CGFloat = 44
    var iconSize: CGFloat = 17
    var label: String
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.system(size: iconSize, weight: .semibold))
                .foregroundStyle(Color(hex: 0x1C1C1E))
                .frame(width: size, height: size)
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .glassControl(Circle())
        .accessibilityLabel(label)
    }
}

/// 44pt Liquid Glass pill with text (Skip, Edit…).
struct GlassPillButton: View {
    var title: String
    var systemImage: String? = nil
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let systemImage { Image(systemName: systemImage).font(.system(size: 14, weight: .semibold)) }
                Text(title).nova(15, .semibold)
            }
            .foregroundStyle(Color(hex: 0x1C1C1E))
            .padding(.horizontal, 16)
            .frame(height: 44)
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .glassControl(Capsule())
    }
}

// MARK: - Page dots

struct PageDots: View {
    var count: Int
    var index: Int
    var body: some View {
        HStack(spacing: 6) {
            ForEach(0..<count, id: \.self) { i in
                Capsule()
                    .fill(i == index ? Color.black : Nova.dotInactive)
                    .frame(width: i == index ? 22 : 7, height: 7)
            }
        }
        .animation(.snappy, value: index)
        .accessibilityElement()
        .accessibilityLabel("Page \(index + 1) of \(count)")
    }
}

// MARK: - Phone & Country Picker

/// Tappable flag + dial code chip inside phone fields.
struct CountryCodeButton: View {
    var country: PhoneCountry
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Text(country.flag).font(.system(size: 18))
                Text(country.dialCode).nova(17, .semibold).foregroundStyle(.black).monospacedDigit()
                Image(systemName: "chevron.down")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(Nova.secondary)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(country.name), \(country.dialCode)")
        .accessibilityHint("Change country code")
    }
}

/// Modal sheet for choosing the phone country code (NZ, AU, IN).
struct CountryPickerSheet: View {
    var selected: PhoneCountry
    var onPick: (PhoneCountry) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack {
                Text("Select country").nova(22, .bold, tracking: -0.4)
                Spacer()
                Button { dismiss() } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(Nova.secondary)
                        .frame(width: 30, height: 30)
                        .background(Circle().fill(Nova.fill))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
            }

            VStack(spacing: 0) {
                ForEach(Array(PhoneCountry.allCases.enumerated()), id: \.element.id) { index, country in
                    let isSelected = country == selected
                    Button { onPick(country) } label: {
                        HStack(spacing: 12) {
                            Text(country.flag).font(.system(size: 24))
                            Text(country.name)
                                .nova(17, isSelected ? .semibold : .regular)
                                .foregroundStyle(.black)
                            Spacer(minLength: 0)
                            Text(country.dialCode)
                                .nova(16, .semibold)
                                .foregroundStyle(isSelected ? Nova.cobalt : Nova.secondary)
                                .monospacedDigit()
                            if isSelected {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 15, weight: .semibold))
                                    .foregroundStyle(Nova.cobalt)
                            }
                        }
                        .padding(.horizontal, 16)
                        .frame(minHeight: 56)
                        .background(isSelected ? Nova.cobalt.opacity(0.06) : .white)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    if index < PhoneCountry.allCases.count - 1 {
                        Hairline().padding(.leading, 52)
                    }
                }
            }
            .background(.white)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))

            Spacer(minLength: 0)
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(Nova.groupedBackground.ignoresSafeArea())
        .presentationDetents([.height(310), .medium])
        .presentationDragIndicator(.visible)
    }
}

// MARK: - Fields

/// Label + 52pt rounded field (#F2F2F7, radius 16, focus ring 2pt Cobalt).
struct NovaField<Content: View>: View {
    var label: String
    var focused: Bool = false
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label)
                .nova(13, .semibold)
                .foregroundStyle(Nova.secondary)
                .padding(.leading, 4)
            HStack(spacing: 10) { content }
                .padding(.horizontal, 14)
                .frame(height: 52)
                .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Nova.field))
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .strokeBorder(Nova.cobalt, lineWidth: focused ? 2 : 0)
                )
        }
    }
}

struct Hairline: View {
    var body: some View { Rectangle().fill(Nova.separator).frame(height: 0.5) }
}

/// 36×5 sheet grabber.
struct Grabber: View {
    var body: some View {
        Capsule().fill(Nova.grabber).frame(width: 36, height: 5)
    }
}

// MARK: - Bits used across screens

/// Yellow NZ number plate chip (e.g. NVA204).
struct PlateChip: View {
    var plate: String
    var size: CGFloat = 13
    var body: some View {
        Text(plate)
            .font(.system(size: size, weight: .heavy, design: .rounded))
            .tracking(0.6)
            .foregroundStyle(.black)
            .padding(.horizontal, 7)
            .padding(.vertical, 3)
            .background(RoundedRectangle(cornerRadius: 5).fill(Nova.plate))
            .overlay(RoundedRectangle(cornerRadius: 5).strokeBorder(Nova.plateBorder, lineWidth: 1.5))
    }
}

/// Circle avatar with initial (#D9DEFF / #0A1A7A).
struct InitialAvatar: View {
    var name: String
    var size: CGFloat = 44
    var body: some View {
        Text(String(name.prefix(1)).uppercased())
            .font(.system(size: size * 0.42, weight: .bold))
            .foregroundStyle(Nova.onTint)
            .frame(width: size, height: size)
            .background(Circle().fill(Nova.avatar))
    }
}

/// Rounded square icon tile used in lists (e.g. 36×36 r10).
struct IconTile: View {
    var systemImage: String
    var tint: Color = Nova.tint
    var foreground: Color = Nova.cobalt
    var size: CGFloat = 36
    var radius: CGFloat = 10
    var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: size * 0.47, weight: .semibold))
            .foregroundStyle(foreground)
            .frame(width: size, height: size)
            .background(RoundedRectangle(cornerRadius: radius, style: .continuous).fill(tint))
    }
}

/// Inline error banner.
struct ErrorText: View {
    var message: String?
    var body: some View {
        if let message {
            Text(message)
                .nova(13, .medium)
                .foregroundStyle(Nova.red)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.leading, 4)
                .transition(.opacity)
        }
    }
}

/// Keeps a 393-wide canvas layout honest on other widths: horizontal insets stay fixed,
/// vertical positions are measured from the safe area like the canvas (top 58 ≈ safe top).
struct ScreenInsets {
    static let side: CGFloat = 24
    static let bottom: CGFloat = 6     // canvas bottom 40 = home indicator 34 + 6
}

extension View {
    /// Fills the screen with a white background and hides the system nav bar.
    func novaScreen(_ background: Color = .white) -> some View {
        self.frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(background.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
    }
}
