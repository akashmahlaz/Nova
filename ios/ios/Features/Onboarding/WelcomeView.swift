import SwiftUI

/// Canvas 1 · Welcome.
struct WelcomeView: View {
    var onStart: () -> Void
    var onSignIn: () -> Void

    var body: some View {
        ZStack(alignment: .bottom) {
            CanvasSpace(height: 520) {
                Board {
                    WelcomeMap()
                    HStack(spacing: 8) {
                        Image(systemName: "lock").font(.system(size: 14, weight: .semibold)).foregroundStyle(Nova.cobalt)
                        Text("Fare $18.40, held for you").nova(14, .semibold)
                    }
                    .padding(.horizontal, 12).padding(.vertical, 9)
                    .glassCard(radius: 16)
                    .at(24, 126)

                    CarGlyph(heading: 60).at(110, 340)

                    HStack(spacing: 10) {
                        InitialAvatar(name: "Aroha", size: 34)
                        VStack(alignment: .leading, spacing: 0) {
                            Text("Aroha · 2 min").nova(15, .semibold)
                            Text("White Corolla · NVA204").nova(13).foregroundStyle(Nova.secondary)
                        }
                    }
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .glassCard(radius: 18)
                    .at(150, 250)
                }
            }
            .frame(maxHeight: .infinity, alignment: .top)
            .ignoresSafeArea(edges: .top)
            .accessibilityHidden(true)

            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    Circle().fill(Nova.cobalt).frame(width: 10, height: 10)
                    Text("Nova").nova(15, .bold).foregroundStyle(Nova.cobalt)
                }
                Text("Kia ora.\nWhere to today?")
                    .nova(38, .heavy, line: 42, tracking: -1)
                    .accessibilityAddTraits(.isHeader)
                Text("Rides across Aotearoa with the fare shown before you book and your driver live on your Lock Screen.")
                    .nova(17, line: 23)
                    .foregroundStyle(Nova.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.bottom, 14)
                Button("Get started", action: onStart).buttonStyle(.novaPrimary)
                Button("I already have an account", action: onSignIn).buttonStyle(.novaText)
            }
            .padding(.horizontal, 24)
            .padding(.bottom, ScreenInsets.bottom)
        }
        .novaScreen()
    }
}
