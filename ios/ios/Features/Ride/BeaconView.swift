import SwiftUI
import UIKit

/// Full-screen lime glow with the Trip PIN, so rider and driver spot each other (canvas: Beacon).
struct BeaconView: View {
    var ride: Ride
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pulse = false

    private let ink = Color(hex: 0x1A2400)

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height + geo.safeAreaInsets.top + geo.safeAreaInsets.bottom
            let cy = h * (466.5 / 852)
            ZStack {
                Nova.lime
                Group {
                    Circle().stroke(ink.opacity(0.12), lineWidth: 2).frame(width: 633, height: 633)
                        .scaleEffect(pulse ? 1.03 : 1)
                    Circle().stroke(ink.opacity(0.18), lineWidth: 2).frame(width: 473, height: 473)
                        .scaleEffect(pulse ? 1.04 : 1)
                    Circle().fill(.white.opacity(0.35)).frame(width: 301, height: 301)
                }
                .position(x: w / 2, y: cy)
                .accessibilityHidden(true)

                VStack(spacing: 0) {
                    Text("NOVA BEACON").nova(15, .bold, tracking: 0.4)
                    Text("Hold up your phone").nova(30, .heavy, line: 35, tracking: -0.6).padding(.top, 8)
                    Text("\(ride.driverName) will see this bright screen and your PIN, so you can find each other fast.")
                        .nova(17, line: 23).padding(.top, 8)
                }
                .multilineTextAlignment(.center)
                .foregroundStyle(ink)
                .padding(.horizontal, 24)
                .frame(maxHeight: .infinity, alignment: .top)
                .padding(.top, h * (120 / 852))

                VStack(spacing: 0) {
                    Text("Trip PIN").nova(15, .bold)
                    Text(ride.tripPin ?? "----")
                        .font(.system(size: 84, weight: .heavy)).tracking(8)
                        .frame(height: 96)
                        .minimumScaleFactor(0.6)
                }
                .foregroundStyle(ink)
                .frame(width: 301)
                .position(x: w / 2, y: cy)
                .accessibilityElement(children: .combine)
                .accessibilityLabel("Trip PIN \((ride.tripPin ?? "").map(String.init).joined(separator: " "))")

                VStack(spacing: 10) {
                    Spacer()
                    Text("Screen brightness is turned up while Beacon is on.").nova(13).foregroundStyle(ink)
                        .multilineTextAlignment(.center)
                    Button("Done") { dismiss() }
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Capsule().fill(ink))
                }
                .padding(.horizontal, 24)
                .padding(.bottom, 40)

                VStack {
                    HStack {
                        Spacer()
                        Button { dismiss() } label: {
                            Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(ink)
                                .frame(width: 44, height: 44).background(Circle().fill(ink.opacity(0.1)))
                        }
                        .accessibilityLabel("Close Beacon")
                    }
                    Spacer()
                }
                .padding(.top, h * (58 / 852))
                .padding(.horizontal, 16)
            }
            .frame(width: w, height: h)
        }
        .ignoresSafeArea()
        .statusBarHidden()
        .onAppear {
            Brightness.boost()
            guard !reduceMotion else { return }
            withAnimation(.easeInOut(duration: 1.4).repeatForever(autoreverses: true)) { pulse = true }
        }
        .onDisappear { Brightness.restore() }
    }
}
