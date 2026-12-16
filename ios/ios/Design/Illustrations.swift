import SwiftUI

/// The stylised Auckland map behind the Welcome screen (canvas SVG 393×520).
struct WelcomeMap: View {
    var body: some View {
        Board {
            Rectangle().fill(Nova.mapLand).frame(width: 393, height: 520)
            SVGPath("M0 0H393V70C320 95 250 60 180 85S60 70 0 100Z").fill(Nova.mapWater).frame(width: 393, height: 520)
            RoundedRectangle(cornerRadius: 22).fill(Nova.mapPark).frame(width: 130, height: 110).at(250, 330)
            RoundedRectangle(cornerRadius: 16).fill(Nova.mapPark).frame(width: 90, height: 70).at(14, 160)
            Group {
                SVGPath("M-10 200 L410 170").svgStroke(.white, 12)
                SVGPath("M160 90 L180 540").svgStroke(.white, 10)
                SVGPath("M-10 380 L410 410").svgStroke(.white, 9)
                SVGPath("M300 90 L320 540").svgStroke(.white, 7)
                SVGPath("M40 470 C120 420 140 330 230 300 S350 180 360 110").svgStroke(Nova.cobalt, 5)
                SVGPath("M20 250 C90 260 130 200 200 210 S300 280 380 250").svgStroke(Color(hex: 0xB8C3FF), 4, dash: [1, 9])
                SVGPath("M60 120 C120 160 180 120 250 150").svgStroke(Color(hex: 0xB8C3FF), 4, dash: [1, 9])
            }
            .frame(width: 393, height: 520)
            Circle().fill(.white).frame(width: 18, height: 18).at(31, 461)
            Circle().fill(Nova.cobalt).frame(width: 12, height: 12).at(34, 464)
            RoundedRectangle(cornerRadius: 4).fill(.black)
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(.white, lineWidth: 3))
                .frame(width: 18, height: 18).at(351, 101)
            LinearGradient(colors: [.white.opacity(0), .white], startPoint: .top, endPoint: .bottom)
                .frame(width: 393, height: 100).at(0, 420)
        }
        .frame(width: 393, height: 520)
        .clipped()
    }
}

/// Top-down car glyph (14×26, r5) with a windscreen highlight.
struct CarGlyph: View {
    var heading: Double = 0
    var color: Color = Nova.car
    var body: some View {
        RoundedRectangle(cornerRadius: 5)
            .fill(color)
            .overlay(alignment: .top) {
                RoundedRectangle(cornerRadius: 2).fill(.white.opacity(0.35)).frame(height: 5).padding(.horizontal, 2).padding(.top, 5)
            }
            .frame(width: 14, height: 26)
            .shadow(color: .black.opacity(0.25), radius: 2, y: 2)
            .rotationEffect(.degrees(heading))
    }
}

/// Blue "you are here" dot with halo.
struct UserDot: View {
    var body: some View {
        ZStack {
            Circle().fill(Nova.userDot.opacity(0.16)).frame(width: 56, height: 56)
            Circle().fill(.white).frame(width: 22, height: 22).shadow(color: .black.opacity(0.2), radius: 3, y: 1)
            Circle().fill(Nova.userDot).frame(width: 16, height: 16)
        }
    }
}

/// The canvas's stylised Auckland CBD (used behind primers, receipts and widgets).
/// Drawn in map coordinates; `window` picks the visible rectangle (the SVG viewBox).
struct CityMapArt: View {
    var window: CGRect = CGRect(x: 0, y: 0, width: 393, height: 852)
    var labels = true

    var body: some View {
        GeometryReader { geo in
            let sx = geo.size.width / window.width
            let sy = geo.size.height / window.height
            Board {
                art
            }
            .frame(width: 900, height: 1500, alignment: .topLeading)
            .offset(x: -window.minX - 400, y: -window.minY - 400)
            .scaleEffect(x: sx, y: sy, anchor: .topLeading)
        }
        .background(Nova.mapLand)
        .clipped()
    }

    /// Everything is shifted by +400 so negative map coordinates stay on the board.
    @ViewBuilder private var art: some View {
        let o: CGFloat = 400
        Rectangle().fill(Nova.mapLand).frame(width: 1193, height: 2052)
        SVGPath("M0 0 H393 V130 C330 150 260 120 200 140 C130 165 60 130 0 150 Z M0 -200 H393 V0 H0 Z")
            .fill(Nova.mapWater).frame(width: 900, height: 1500).offset(x: o, y: o)
        Group {
            RoundedRectangle(cornerRadius: 18).fill(Nova.mapPark).frame(width: 120, height: 150).at(250 + o, 300 + o)
            RoundedRectangle(cornerRadius: 14).fill(Nova.mapPark).frame(width: 110, height: 90).at(20 + o, 520 + o)
            RoundedRectangle(cornerRadius: 16).fill(Nova.mapPark).frame(width: 140, height: 120).at(230 + o, 760 + o)
            ForEach(Array(CityMapArt.buildings.enumerated()), id: \.offset) { _, b in
                RoundedRectangle(cornerRadius: 4).fill(Nova.mapBuilding).frame(width: b.width, height: b.height).at(b.minX + o, b.minY + o)
            }
        }
        Group {
            SVGPath("M-10 230 L410 200").svgStroke(.white, 14)
            SVGPath("M150 140 L170 900").svgStroke(.white, 12)
            SVGPath("M-10 470 L410 500").svgStroke(.white, 10)
            SVGPath("M300 150 L330 900").svgStroke(.white, 8)
            SVGPath("M40 180 L70 900").svgStroke(.white, 7)
            SVGPath("M-10 690 L410 650").svgStroke(.white, 8)
            SVGPath("M170 380 L410 330").svgStroke(.white, 6)
            SVGPath("M-10 230 L410 200").stroke(Color(hex: 0xF7D774).opacity(0.7), lineWidth: 3)
        }
        .frame(width: 900, height: 1500)
        .offset(x: o, y: o)
        if labels {
            Group {
                label("Customs St", 196, 190, -4)
                label("Queen St", 176, 300, 88)
                label("Albert Park", 262, 384, 0, Nova.mapParkLabel)
                label("Wellesley St", 200, 488, 4)
                label("Waitematā Harbour", 150, 78, 0, Color(hex: 0x5C7EAD))
                label("Myers Park", 24, 560, 0, Nova.mapParkLabel)
            }
        }
    }

    private func label(_ text: String, _ x: CGFloat, _ y: CGFloat, _ angle: Double, _ color: Color = Color(hex: 0x7A7A82)) -> some View {
        Text(text)
            .font(.system(size: 10, weight: .medium))
            .foregroundStyle(color)
            .fixedSize()
            .alignmentGuide(.leading) { _ in 0 }
            .alignmentGuide(VerticalAlignment.firstTextBaseline) { _ in 0 }
            .rotationEffect(.degrees(angle), anchor: .bottomLeading)
            .at(x + 400, y + 400 - 12)
    }

    static let buildings: [CGRect] = [
        CGRect(x: 60, y: 250, width: 70, height: 60), CGRect(x: 190, y: 250, width: 40, height: 45),
        CGRect(x: 60, y: 330, width: 70, height: 120), CGRect(x: 190, y: 400, width: 45, height: 60),
        CGRect(x: 85, y: 630, width: 50, height: 40), CGRect(x: 190, y: 540, width: 90, height: 70),
    ]
}

/// A pin with a glass label above it ("Pickup here").
struct LabeledPin: View {
    var label: String
    var color: Color = Nova.cobalt
    var body: some View {
        VStack(spacing: 12) {
            Text(label)
                .nova(13, .semibold)
                .padding(.horizontal, 10).padding(.vertical, 6)
                .glassCard(radius: 14)
                .fixedSize()
            Circle().fill(color)
                .frame(width: 14, height: 14)
                .overlay(Circle().stroke(.white, lineWidth: 4))
                .frame(width: 22, height: 22)
                .shadow(color: .black.opacity(0.3), radius: 3, y: 2)
        }
    }
}
