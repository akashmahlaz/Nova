import ActivityKit
import SwiftUI
import WidgetKit

/// Lock Screen card, Dynamic Island, StandBy and the small family for Watch and CarPlay (canvas: LiveActivity).
struct RideLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RideActivityAttributes.self) { context in
            LockScreenCard(state: context.state, rideId: context.attributes.rideId)
                .activityBackgroundTint(Color.white.opacity(0.88))
                .activitySystemActionForegroundColor(.black)
                .widgetURL(NovaLink.trip(context.attributes.rideId))
        } dynamicIsland: { context in
            let s = context.state
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    HStack(spacing: 8) {
                        Text(String((s.driverName ?? "N").prefix(1)))
                            .font(.system(size: 13, weight: .bold)).foregroundStyle(Brand.onPeach)
                            .frame(width: 34, height: 34).background(Circle().fill(Brand.peach))
                            .accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 0) {
                            Text(s.driverName ?? "Nova").font(.system(size: 15, weight: .bold)).foregroundStyle(.white)
                            Text(carLine(s)).font(.system(size: 12)).foregroundStyle(Brand.islandGrey).lineLimit(1)
                        }
                    }
                    .padding(.leading, 4)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(s.minutesText).font(.system(size: 28, weight: .heavy)).foregroundStyle(Brand.lime)
                        .minimumScaleFactor(0.6).lineLimit(1)
                        .padding(.trailing, 4)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(spacing: 10) {
                        LegBar(progress: s.progress, height: 5, track: Brand.islandTrack, fill: Brand.periwinkle)
                        HStack {
                            Text(s.placeName ?? "").lineLimit(1)
                            Spacer()
                            if let pin = s.pin, s.phase != .onTrip { Text("PIN \(pin)") }
                        }
                        .font(.system(size: 13)).foregroundStyle(Brand.islandGrey)
                    }
                    .padding(.horizontal, 4)
                }
            } compactLeading: {
                Image(systemName: "car.side.fill").font(.system(size: 14)).foregroundStyle(Brand.periwinkle)
                    .accessibilityLabel("Nova ride")
            } compactTrailing: {
                // Landscape (iOS 27) leaves little width, so the short form "4m" fits both.
                ViewThatFits {
                    Text(s.minutesText)
                    Text(s.shortMinutes)
                }
                .font(.system(size: 15, weight: .bold)).foregroundStyle(Brand.lime)
            } minimal: {
                Text(s.phase == .arrived ? "Here" : "\(max(1, s.minutes))")
                    .font(.system(size: 12, weight: .heavy)).foregroundStyle(Brand.lime)
                    .minimumScaleFactor(0.6)
            }
            .widgetURL(NovaLink.trip(context.attributes.rideId))
            .keylineTint(Brand.periwinkle)
        }
        .supplementalActivityFamilies([.small])
    }

    private func carLine(_ s: RideActivityAttributes.ContentState) -> String {
        let car = (s.car ?? "").split(separator: " ").filter { !["toyota", "honda", "nissan", "mazda", "hyundai", "kia", "suzuki", "tesla", "ford", "mitsubishi", "byd"].contains($0.lowercased()) }.joined(separator: " ")
        return [car.isEmpty ? nil : car, s.plate].compactMap { $0 }.joined(separator: " · ")
    }
}

/// Light card on the Lock Screen; dark and 2× in StandBy; compact for Watch and CarPlay.
private struct LockScreenCard: View {
    var state: RideActivityAttributes.ContentState
    var rideId: String
    @Environment(\.activityFamily) private var family
    @Environment(\.isActivityFullscreen) private var standBy

    var body: some View {
        switch family {
        case .small: small
        default: standBy ? AnyView(standByView) : AnyView(lockScreen)
        }
    }

    private var lockScreen: some View {
        VStack(spacing: 10) {
            HStack {
                HStack(spacing: 6) {
                    NovaMark()
                    Text("Nova").font(.system(size: 13, weight: .bold)).foregroundStyle(Brand.cobalt)
                }
                Spacer()
                if let plate = state.plate { PlateTag(plate: plate) }
            }
            HStack(alignment: .firstTextBaseline) {
                Text(state.headline).font(.system(size: 17, weight: .bold)).lineLimit(1)
                Spacer(minLength: 8)
                Text(state.minutesText).font(.system(size: 30, weight: .heavy)).tracking(-0.5)
            }
            .foregroundStyle(.black)
            LegBar(progress: state.progress, knob: true).padding(.vertical, 3)
            HStack {
                Text(state.car ?? state.placeName ?? "").lineLimit(1)
                Spacer()
                if let pin = state.pin, state.phase != .onTrip { Text("PIN \(pin)") }
            }
            .font(.system(size: 13)).foregroundStyle(Brand.secondary)
            if state.phase != .ended {
                HStack(spacing: 8) {
                    actionButton("Message", "message", NovaLink.chat(rideId))
                    actionButton("Share", "square.and.arrow.up", NovaLink.share(rideId))
                }
            }
        }
        .padding(16)
    }

    private func actionButton(_ title: String, _ icon: String, _ url: URL) -> some View {
        Link(destination: url) {
            Label(title, systemImage: icon)
                .font(.system(size: 15, weight: .semibold)).foregroundStyle(.black)
                .frame(maxWidth: .infinity).frame(height: 40)
                .background(Capsule().fill(Brand.fill))
        }
    }

    private var standByView: some View {
        HStack {
            VStack(alignment: .leading, spacing: 0) {
                Text("NOVA · \((state.driverName ?? "your ride").uppercased())")
                    .font(.system(size: 13, weight: .bold)).foregroundStyle(Brand.periwinkle)
                Text(state.minutesText).font(.system(size: 44, weight: .heavy)).tracking(-1).foregroundStyle(.white)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 8) {
                if let plate = state.plate { PlateTag(plate: plate, size: 16) }
                if let pin = state.pin, state.phase != .onTrip {
                    Text("PIN \(pin)").font(.system(size: 13)).foregroundStyle(Brand.islandGrey)
                }
            }
        }
        .padding(.horizontal, 18).padding(.vertical, 14)
        .background(Color(red: 0x0B / 255, green: 0x0B / 255, blue: 0x0F / 255))
    }

    private var small: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("NOVA · \(state.minutesText)").font(.system(size: 12, weight: .bold)).foregroundStyle(Brand.cobalt)
            Text([state.driverName, state.plate].compactMap { $0 }.joined(separator: " · "))
                .font(.system(size: 14, weight: .semibold)).lineLimit(1)
            LegBar(progress: state.progress, height: 4).padding(.top, 4)
        }
        .padding(.horizontal, 12).padding(.vertical, 10)
    }
}
