import Combine
import SwiftUI

/// Canvas 2–4 · the three onboarding pages, swipeable, with Skip.
struct OnboardingPagesView: View {
    var onBack: () -> Void
    var onFinish: () -> Void
    @State private var page = 0

    var body: some View {
        ZStack(alignment: .top) {
        TabView(selection: $page) {
            page(0, title: "See your fare before you book",
                 body: "Pick a ride and the fare is right there. Nova holds it for a few minutes while you decide.",
                 button: "Continue") { FareDemo() }
                .tag(0)
            page(1, title: "Follow your ride from the Lock Screen",
                 body: "Your driver, plate and arrival time stay on the Lock Screen and in the Dynamic Island until you arrive.",
                 button: "Continue") { LockScreenDemo() }
                .tag(1)
            page(2, title: "Safety comes with every ride",
                 body: "Check the plate and your trip PIN before you get in, and share your live trip with people you trust.",
                 button: "Get started") { SafetyDemo() }
                .tag(2)
        }
        .tabViewStyle(.page(indexDisplayMode: .never))
        .ignoresSafeArea(edges: .top)

            HStack {
                GlassCircleButton(systemImage: "chevron.left", label: "Back") {
                    if page == 0 { onBack() } else { withAnimation(.smooth) { page -= 1 } }
                }
                .opacity(page == 0 ? 0 : 1)
                .disabled(page == 0)
                Spacer()
                GlassPillButton(title: "Skip", action: onFinish)
            }
            .padding(.horizontal, 16)
        }
        .novaScreen()
        .sensoryFeedback(.selection, trigger: page)
    }

    private func page<Art: View>(_ index: Int, title: String, body: String, button: String, @ViewBuilder art: () -> Art) -> some View {
        ZStack(alignment: .bottom) {
            CanvasSpace(height: 560) { art() }
                .frame(maxHeight: .infinity, alignment: .top)
                .accessibilityElement(children: .combine)

            VStack(alignment: .leading, spacing: 14) {
                PageDots(count: 3, index: index).frame(maxWidth: .infinity)
                Text(title)
                    .nova(30, .bold, line: 35, tracking: -0.6)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 10)
                    .accessibilityAddTraits(.isHeader)
                Text(body)
                    .nova(17, line: 23).foregroundStyle(Nova.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.bottom, 12)
                Button(button) {
                    if index == 2 { onFinish() } else { withAnimation(.smooth) { page = index + 1 } }
                }
                .buttonStyle(.novaPrimary)
            }
            .padding(.horizontal, 24)
            .padding(.bottom, ScreenInsets.bottom)
        }
    }
}

// MARK: - Page 1 art: ride options with a held fare

private struct FareDemo: View {
    @State private var selected = 0
    @State private var remaining = 299
    private let rides = [("Nova", "4 seats · 3 min away", "$18.40"), ("Nova Comfort", "Newer cars · 5 min", "$22.10"), ("Nova XL", "6 seats · 7 min", "$26.90")]
    private let timer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        Board {
            VStack(spacing: 8) {
                HStack(spacing: 10) {
                    ZStack {
                        Circle().stroke(Color(hex: 0xE4E6F5), lineWidth: 5)
                        Circle()
                            .trim(from: 0, to: CGFloat(remaining) / 299 * 0.805)
                            .stroke(Nova.cobalt, style: StrokeStyle(lineWidth: 5, lineCap: .round))
                            .rotationEffect(.degrees(-90))
                    }
                    .frame(width: 36, height: 36)
                    .frame(width: 44, height: 44)
                    VStack(alignment: .leading, spacing: 0) {
                        Text("Fare held for \(remaining / 60):\(String(format: "%02d", remaining % 60))").nova(15, .bold).monospacedDigit()
                        Text("Book in time and this is your fare").nova(13).foregroundStyle(Nova.secondary)
                    }
                    Spacer(minLength: 0)
                }
                .padding(EdgeInsets(top: 4, leading: 4, bottom: 8, trailing: 4))

                ForEach(rides.indices, id: \.self) { i in
                    Button { withAnimation(.snappy) { selected = i } } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "car.side")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundStyle(Color(hex: 0x1C1C1E))
                                .frame(width: 44, height: 30)
                                .background(RoundedRectangle(cornerRadius: 8).fill(Nova.field))
                            VStack(alignment: .leading, spacing: 0) {
                                Text(rides[i].0).nova(16, .semibold)
                                Text(rides[i].1).nova(13).foregroundStyle(Nova.secondary)
                            }
                            Spacer(minLength: 0)
                            Text(rides[i].2).nova(17, .bold)
                        }
                        .foregroundStyle(.black)
                        .padding(.horizontal, 14).padding(.vertical, 12)
                        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(selected == i ? .white : .white.opacity(0.7)))
                        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(selected == i ? Nova.cobalt : .clear, lineWidth: 2))
                    }
                    .buttonStyle(.plain)
                    .sensoryFeedback(.selection, trigger: selected)
                }
            }
            .padding(16)
            .frame(width: 337)
            .background(RoundedRectangle(cornerRadius: 30, style: .continuous).fill(Nova.field))
            .shadow(color: Nova.cobalt.opacity(0.14), radius: 25, y: 20)
            .at(28, 150)

            Text("Try it: tap a ride")
                .nova(13, .bold)
                .foregroundStyle(Nova.onLime)
                .padding(.horizontal, 11).padding(.vertical, 7)
                .background(RoundedRectangle(cornerRadius: 14).fill(Nova.lime))
                .rotationEffect(.degrees(4))
                .at(250, 124)
        }
        .onReceive(timer) { _ in if remaining > 0 { remaining -= 1 } else { remaining = 299 } }
    }
}

// MARK: - Page 2 art: Lock Screen Live Activity

private struct LockScreenDemo: View {
    var body: some View {
        Board {
            ZStack(alignment: .top) {
                RoundedRectangle(cornerRadius: 36, style: .continuous).fill(Color(hex: 0xDDE6F4))

                HStack {
                    RoundedRectangle(cornerRadius: 3).fill(Nova.cobalt).frame(width: 10, height: 10)
                    Spacer()
                    Text("2 min").font(.system(size: 9, weight: .bold)).foregroundStyle(Nova.lime)
                }
                .padding(.horizontal, 8)
                .frame(width: 74, height: 22)
                .background(Capsule().fill(.black))
                .padding(.top, 10)

                VStack(spacing: 0) {
                    Text(Date.now, format: .dateTime.weekday(.wide).day().month(.wide)).nova(13, .semibold)
                    Text(Date.now, format: .dateTime.hour(.defaultDigits(amPM: .omitted)).minute())
                        .font(.system(size: 64, weight: .bold)).tracking(-2).frame(height: 66)
                }
                .foregroundStyle(Color(hex: 0x1C2B4A))
                .padding(.top, 48)

                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text("NOVA").font(.system(size: 12, weight: .bold)).foregroundStyle(Nova.cobalt)
                        Spacer()
                        PlateChip(plate: "NVA204", size: 10)
                    }
                    HStack(alignment: .firstTextBaseline) {
                        Text("Aroha is on the way").nova(15, .bold)
                        Spacer()
                        Text("2 min").nova(22, .heavy)
                    }
                    GeometryReader { g in
                        Capsule().fill(Color(hex: 0xE5E5EA))
                            .overlay(alignment: .leading) { Capsule().fill(Nova.cobalt).frame(width: g.size.width * 0.72) }
                    }
                    .frame(height: 5)
                    Text("White Toyota Corolla · Britomart, Queen St").nova(12).foregroundStyle(Nova.secondary).lineLimit(1)
                }
                .padding(12)
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white.opacity(0.9)))
                .padding(.horizontal, 10)
                .frame(maxHeight: .infinity, alignment: .bottom)
                .padding(.bottom, 26)
            }
            .frame(width: 265, height: 404)
            .clipShape(RoundedRectangle(cornerRadius: 36, style: .continuous))
            .padding(8)
            .background(RoundedRectangle(cornerRadius: 44, style: .continuous).fill(.white))
            .shadow(color: .black.opacity(0.16), radius: 30, y: 24)
            .at(56, 104)
        }
    }
}

// MARK: - Page 3 art: trip PIN, live sharing, plate check

private struct SafetyDemo: View {
    var body: some View {
        Board {
            VStack(alignment: .leading, spacing: 0) {
                Text("Your trip PIN").nova(13, .semibold).foregroundStyle(Nova.secondary)
                HStack(spacing: 8) {
                    ForEach(Array("4719"), id: \.self) { d in
                        Text(String(d))
                            .font(.system(size: 30, weight: .heavy))
                            .foregroundStyle(Nova.onTint)
                            .frame(maxWidth: .infinity).frame(height: 58)
                            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Nova.tint))
                    }
                }
                .padding(.top, 10)
                Text("Your driver says it before you get in.").nova(13).foregroundStyle(Nova.secondary).padding(.top, 10)
            }
            .padding(18)
            .frame(width: 313)
            .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(.white))
            .shadow(color: .black.opacity(0.10), radius: 22, y: 18)
            .at(40, 116)

            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    Text("M").font(.system(size: 12, weight: .bold)).foregroundStyle(Color(hex: 0x0B4D27))
                        .frame(width: 30, height: 30).background(Circle().fill(Color(hex: 0xB7F1CC)))
                    Text("Mum").nova(15, .semibold)
                }
                Text("Is following your trip live").nova(13).foregroundStyle(Nova.secondary)
            }
            .padding(14)
            .frame(width: 200, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
            .shadow(color: .black.opacity(0.10), radius: 18, y: 14)
            .rotationEffect(.degrees(-3))
            .at(24, 300)

            VStack(alignment: .leading, spacing: 0) {
                Image(systemName: "checkmark.shield").font(.system(size: 22, weight: .medium)).foregroundStyle(Nova.green)
                Text("Plate checked").nova(15, .semibold).padding(.top, 4)
                Text("NVA204 matches").nova(13).foregroundStyle(Nova.secondary)
            }
            .padding(14)
            .frame(width: 150, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
            .shadow(color: .black.opacity(0.10), radius: 18, y: 14)
            .rotationEffect(.degrees(3))
            .at(217, 330)
        }
    }
}
