import SwiftUI
import UIKit

// Shared parts of the live ride screens (EnRoute, Arrived, OnTrip, Chat).

enum RideColors {
    static let driverAvatar = Color(hex: 0xFFE3D3)
    static let onDriverAvatar = Color(hex: 0x7A2E0C)
    static let progressTrack = Color(hex: 0xE5E5EA)
    static let red = Color(hex: 0xC4161C)
    static let redSoft = Color(hex: 0xFDECEC)
    static let doneGreen = Color(hex: 0xB7F1CC)
    static let onDoneGreen = Color(hex: 0x0B4D27)
    static let star = Color(hex: 0xFFC40C)
    static let starStroke = Color(hex: 0xE0A100)
    static let starOff = Color(hex: 0xC7C7CC)
    static let radioOff = Color(hex: 0xC7C7CC)
    static let toggleOn = Color(hex: 0x34C759)
}

/// Driver initial on peach, with a white rating badge (52pt on ride cards, 40pt in chat).
struct DriverAvatar: View {
    var name: String
    var rating: Double?
    var size: CGFloat = 52

    var body: some View {
        Text(String(name.prefix(1)).uppercased())
            .font(.system(size: size * 0.385, weight: .bold))
            .foregroundStyle(RideColors.onDriverAvatar)
            .frame(width: size, height: size)
            .background(Circle().fill(RideColors.driverAvatar))
            .overlay(alignment: .bottomTrailing) {
                if let rating {
                    Text(String(format: "%.1f", rating))
                        .font(.system(size: 11, weight: .bold))
                        .padding(.horizontal, 5)
                        .padding(.vertical, 1)
                        .background(Capsule().fill(.white).shadow(color: .black.opacity(0.2), radius: 1.5, y: 1))
                        .offset(x: 4, y: 2)
                }
            }
            .accessibilityHidden(true)
    }
}

/// NZ plate in the canvas sizes: 16pt on ride cards, 36pt on the Arrived screen.
struct RidePlate: View {
    var plate: String
    var size: CGFloat = 16

    private var big: Bool { size > 20 }
    var body: some View {
        Text(plate)
            .font(.system(size: size, weight: .heavy))
            .tracking(size * (big ? 0.08 : 0.081))
            .foregroundStyle(.black)
            .padding(.horizontal, big ? 18 : 8)
            .frame(height: big ? 61 : 27)
            .background(RoundedRectangle(cornerRadius: big ? 12 : 5, style: .continuous).fill(Nova.plate))
            .overlay(RoundedRectangle(cornerRadius: big ? 12 : 5, style: .continuous).strokeBorder(Nova.plateBorder, lineWidth: 1.5))
            .accessibilityLabel("Plate \(plate.map(String.init).joined(separator: " "))")
    }
}

/// Avatar, name, car and plate.
struct DriverRow: View {
    var ride: Ride
    var body: some View {
        HStack(spacing: 12) {
            DriverAvatar(name: ride.driverName, rating: ride.driver?.rating)
            VStack(alignment: .leading, spacing: 0) {
                Text(ride.driverName).nova(17, .semibold)
                Text(ride.carDescription).nova(13).foregroundStyle(Nova.secondary)
            }
            Spacer(minLength: 0)
            if !ride.plate.isEmpty { RidePlate(plate: ride.plate) }
        }
    }
}

/// 6pt cobalt progress bar on #E5E5EA.
struct RideProgressBar: View {
    var progress: Double
    var label: String
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(RideColors.progressTrack)
                Capsule().fill(Nova.cobalt).frame(width: max(6, g.size.width * progress))
            }
        }
        .frame(height: 6)
        .animation(.smooth(duration: 0.6), value: progress)
        .accessibilityElement()
        .accessibilityLabel(label)
        .accessibilityValue("\(Int(progress * 100)) percent")
    }
}

/// "Message Aroha" capsule and a round call button.
struct MessageCallRow: View {
    var name: String
    var unread: Int
    var canCall: Bool
    var onMessage: () -> Void
    var onCall: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Button(action: onMessage) {
                HStack(spacing: 10) {
                    Image(systemName: "message").font(.system(size: 17))
                    Text("Message \(name)").nova(16)
                    Spacer(minLength: 0)
                    if unread > 0 {
                        Text("\(unread)").font(.system(size: 13, weight: .bold)).foregroundStyle(.white)
                            .frame(minWidth: 20, minHeight: 20).background(Capsule().fill(Nova.cobalt))
                    }
                }
                .foregroundStyle(Nova.tertiary)
                .padding(.horizontal, 16)
                .frame(maxWidth: .infinity, minHeight: 48, maxHeight: 48)
                .background(Capsule().fill(Nova.fill))
                .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(unread > 0 ? "Message \(name), \(unread) new" : "Message \(name)")
            Button(action: onCall) {
                Image(systemName: "phone").font(.system(size: 18, weight: .medium)).foregroundStyle(.black)
                    .frame(width: 48, height: 48).background(Circle().fill(Nova.fill))
            }
            .buttonStyle(.plain)
            .disabled(!canCall)
            .opacity(canCall ? 1 : 0.4)
            .accessibilityLabel("Call \(name)")
        }
    }
}

/// 64pt rounded action tile (Share trip, Pickup, Cancel, Add stop, Split fare).
struct ActionTile: View {
    var title: String
    var systemImage: String
    var color: Color = .black
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: systemImage).font(.system(size: 19, weight: .regular))
                Text(title).nova(13, .semibold)
            }
            .foregroundStyle(color)
            .frame(maxWidth: .infinity, minHeight: 64, maxHeight: 64)
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Nova.fill))
            .contentShape(RoundedRectangle(cornerRadius: 18))
        }
        .buttonStyle(.plain)
    }
}

/// Glass pill on the map ("Arriving 3:58 PM", "Safety").
struct MapPill<Label: View>: View {
    @ViewBuilder var label: Label
    var body: some View {
        label
            .padding(.horizontal, 14)
            .frame(height: 44)
            .glassControl(Capsule())
    }
}

struct SafetyPill: View {
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: "checkmark.shield").font(.system(size: 17, weight: .semibold))
                Text("Safety").nova(15, .semibold)
            }
            .foregroundStyle(Nova.cobalt)
            .padding(.horizontal, 14)
            .frame(height: 44)
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .glassControl(Capsule())
    }
}

/// Bottom glass sheet used by the ride screens (inset 8, radius 38, padding 8/18/26).
struct RideSheet<Content: View>: View {
    var spacing: CGFloat = 14
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: spacing) {
            Grabber().frame(maxWidth: .infinity)
            content
        }
        .padding(.horizontal, 18)
        .padding(.top, 8)
        .padding(.bottom, 26)
        .glassCard(radius: 38)
        .padding(.horizontal, 8)
        .padding(.bottom, 8)
    }
}

/// Grey bottom sheet (#F2F2F7) used by Safety and Share your trip.
struct GreySheet<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Grabber().frame(maxWidth: .infinity)
            content
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 28)
        .background(
            RoundedRectangle(cornerRadius: 38, style: .continuous).fill(Nova.groupedBackground)
                .shadow(color: .black.opacity(0.14), radius: 15, y: -6)
        )
        .padding(.horizontal, 8)
        .padding(.bottom, 8)
    }
}

/// iOS-style list row with a tinted icon tile (Safety, Share your trip).
struct SheetRow<Trailing: View>: View {
    var systemImage: String
    var title: String
    var subtitle: String?
    var divider = true
    var minHeight: CGFloat = 60
    var tileFill: Color = Nova.tint
    var tileInk: Color = Nova.cobalt
    var titleColor: Color = .black
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(spacing: 12) {
            IconTile(systemImage: systemImage, tint: tileFill, foreground: tileInk, size: 32, radius: 9)
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).nova(17).foregroundStyle(titleColor)
                    if let subtitle { Text(subtitle).nova(13).foregroundStyle(Nova.secondary) }
                }
                Spacer(minLength: 0)
                trailing
            }
            .frame(maxHeight: .infinity)
            .overlay(alignment: .bottom) { if divider { Hairline() } }
        }
        .padding(.horizontal, 16)
        .frame(minHeight: minHeight)
        .foregroundStyle(.black)
        .contentShape(Rectangle())
    }
}

struct Chevron: View {
    var color: Color = Nova.chevron
    var body: some View {
        Image(systemName: "chevron.right").font(.system(size: 14, weight: .semibold)).foregroundStyle(color)
    }
}

/// Five gold stars (34pt on Trip end, 32pt on Rate your ride).
struct StarRow: View {
    var value: Int
    var size: CGFloat = 34
    var cell: CGFloat = 48
    var onPick: ((Int) -> Void)?

    var body: some View {
        HStack(spacing: 0) {
            ForEach(1...5, id: \.self) { i in
                Button { onPick?(i) } label: {
                    Image(systemName: "star.fill")
                        .font(.system(size: size * 0.82))
                        .foregroundStyle(i <= value ? RideColors.star : .white)
                        .overlay(
                            Image(systemName: "star").font(.system(size: size * 0.82, weight: .medium))
                                .foregroundStyle(i <= value ? RideColors.starStroke : RideColors.starOff)
                        )
                        .frame(width: cell, height: cell)
                }
                .buttonStyle(.plain)
                .disabled(onPick == nil)
                .accessibilityLabel("\(i) star\(i == 1 ? "" : "s")")
                .accessibilityAddTraits(i == value ? .isSelected : [])
            }
        }
    }
}

/// Toggle styled like the canvas (green 62×28 track).
struct CanvasToggle: View {
    @Binding var isOn: Bool
    var label: String
    var body: some View {
        Toggle(label, isOn: $isOn).labelsHidden().tint(RideColors.toggleOn)
    }
}

/// Opens the phone dialer (the user places the call themselves).
enum Dialer {
    static func call(_ number: String?) {
        guard let number, let url = URL(string: "tel://" + number.filter { "+0123456789".contains($0) }) else { return }
        UIApplication.shared.open(url)
    }
}

/// Raises screen brightness while shown (Beacon), and restores it after.
enum Brightness {
    private static var saved: CGFloat?
    private static var screen: UIScreen? {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first?.screen
    }
    static func boost() {
        guard let screen else { return }
        if saved == nil { saved = screen.brightness }
        screen.brightness = 1
        UIApplication.shared.isIdleTimerDisabled = true
    }
    static func restore() {
        if let saved, let screen { screen.brightness = saved }
        saved = nil
        UIApplication.shared.isIdleTimerDisabled = false
    }
}
