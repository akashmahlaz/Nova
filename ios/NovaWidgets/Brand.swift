import SwiftUI

/// Nova colours for the widget extension (the app's theme file isn't part of this target).
enum Brand {
    static let cobalt = Color(red: 0x35 / 255, green: 0x49 / 255, blue: 0xD6 / 255)
    static let lime = Color(red: 0xCF / 255, green: 0xF2 / 255, blue: 0x4A / 255)
    static let tint = Color(red: 0xE9 / 255, green: 0xEB / 255, blue: 0xFF / 255)
    static let onTint = Color(red: 0x0A / 255, green: 0x1A / 255, blue: 0x7A / 255)
    static let secondary = Color(red: 0x6C / 255, green: 0x6C / 255, blue: 0x70 / 255)
    static let grouped = Color(red: 0xF2 / 255, green: 0xF2 / 255, blue: 0xF7 / 255)
    static let fill = Color(red: 120 / 255, green: 120 / 255, blue: 128 / 255).opacity(0.12)
    static let track = Color(red: 0xE3 / 255, green: 0xE6 / 255, blue: 0xEE / 255)
    static let periwinkle = Color(red: 0xB8 / 255, green: 0xC3 / 255, blue: 0xFF / 255)
    static let islandGrey = Color(red: 0xB0 / 255, green: 0xB0 / 255, blue: 0xB8 / 255)
    static let islandTrack = Color(red: 0x33 / 255, green: 0x33 / 255, blue: 0x38 / 255)
    static let plate = Color(red: 0xFF / 255, green: 0xF6 / 255, blue: 0xCC / 255)
    static let plateEdge = Color(red: 0x1C / 255, green: 0x1C / 255, blue: 0x1E / 255)
    static let peach = Color(red: 0xFF / 255, green: 0xE3 / 255, blue: 0xD3 / 255)
    static let onPeach = Color(red: 0x7A / 255, green: 0x2E / 255, blue: 0x0C / 255)
}

/// The cobalt square with the lime dot, Nova's small mark.
struct NovaMark: View {
    var size: CGFloat = 18
    var body: some View {
        RoundedRectangle(cornerRadius: size * 0.27, style: .continuous).fill(Brand.cobalt)
            .frame(width: size, height: size)
            .overlay(Circle().fill(Brand.lime).frame(width: size / 3, height: size / 3))
            .accessibilityHidden(true)
    }
}

/// NZ number plate: pale yellow with a dark edge ("NVA204").
struct PlateTag: View {
    var plate: String
    var size: CGFloat = 12
    var body: some View {
        Text(plate.uppercased())
            .font(.system(size: size, weight: .heavy)).tracking(size * 0.08)
            .foregroundStyle(.black)
            .padding(.horizontal, size * 0.5)
            .frame(height: size * 1.66)
            .background(RoundedRectangle(cornerRadius: 4).fill(Brand.plate))
            .overlay(RoundedRectangle(cornerRadius: 4).stroke(Brand.plateEdge, lineWidth: 1.5))
            .accessibilityLabel("Plate \(plate)")
    }
}

/// Thin progress bar with an optional car knob.
struct LegBar: View {
    var progress: Double
    var height: CGFloat = 6
    var track: Color = Brand.track
    var fill: Color = Brand.cobalt
    var knob = false

    var body: some View {
        GeometryReader { geo in
            let p = min(1, max(0.04, progress))
            ZStack(alignment: .leading) {
                Capsule().fill(track)
                Capsule().fill(fill).frame(width: geo.size.width * p)
                if knob {
                    Circle().fill(.white).frame(width: 24, height: 24)
                        .shadow(color: .black.opacity(0.25), radius: 2, y: 1)
                        .overlay(Image(systemName: "car.side.fill").font(.system(size: 11)).foregroundStyle(Brand.cobalt))
                        .offset(x: geo.size.width * p - 12)
                }
            }
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }
}

extension Int {
    /// Cents as "$21" (widgets round to the dollar, as the canvas does).
    var wholeDollars: String { "$\(Int((Double(self) / 100).rounded()))" }
}
