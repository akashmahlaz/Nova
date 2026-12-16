import CoreLocation
import MapKit
import SwiftUI

/// Where to meet the driver, opened from the Pickup tile on the en-route card.
struct PickupInfoSheet: View {
    var ride: Ride
    var onMessage: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Pickup spot").nova(22, .heavy, tracking: -0.5).padding(.top, 24)
            HStack(spacing: 12) {
                IconTile(systemImage: "mappin", tint: Nova.tint, foreground: Nova.cobalt, size: 40, radius: 12)
                VStack(alignment: .leading, spacing: 0) {
                    Text(ride.pickupTitle).nova(17, .semibold).lineLimit(1)
                    if let a = ride.pickup.address, a != ride.pickupTitle {
                        Text(a).nova(13).foregroundStyle(Nova.secondary).lineLimit(2)
                    }
                }
            }
            Text("\(ride.driverName) is driving to this spot. To meet somewhere else nearby, send a message.")
                .nova(15, line: 21).foregroundStyle(Nova.tertiary)
            Spacer(minLength: 0)
            Button(action: onMessage) { IconLabel(title: "Message \(ride.driverName)", systemImage: "message") }
                .buttonStyle(.novaPrimary)
            Button { walk() } label: { IconLabel(title: "Walking directions", systemImage: "figure.walk") }
                .buttonStyle(.novaGray)
        }
        .padding(.horizontal, 20)
        .padding(.bottom, 20)
    }

    private func walk() {
        let item = MKMapItem(location: CLLocation(latitude: ride.pickup.lat, longitude: ride.pickup.lng), address: nil)
        item.name = ride.pickupTitle
        item.openInMaps(launchOptions: [MKLaunchOptionsDirectionsModeKey: MKLaunchOptionsDirectionsModeWalking])
    }
}

/// Work out each person's share and send it to friends. Nova charges the whole fare to the rider.
struct SplitFareSheet: View {
    var ride: Ride
    @State private var people = 2

    private var share: Int { ((ride.fareCents ?? 0) + people - 1) / max(1, people) }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Split the fare").nova(22, .heavy, tracking: -0.5).padding(.top, 24)
            Text("Nova charges the whole fare to you. Send your friends their share so they can pay you back.")
                .nova(15, line: 21).foregroundStyle(Nova.tertiary)
            HStack(spacing: 8) {
                ForEach(2...5, id: \.self) { n in
                    Button { people = n } label: {
                        Text("\(n) people")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(people == n ? .white : .black)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .background(Capsule().fill(people == n ? Color.black : Nova.fill))
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(people == n ? .isSelected : [])
                }
            }
            VStack(spacing: 2) {
                Text("Each person pays about").nova(13).foregroundStyle(Nova.secondary)
                Text(share.dollars).nova(34, .heavy, tracking: -0.6).contentTransition(.numericText())
                Text("of \((ride.fareCents ?? 0).dollars) total").nova(13).foregroundStyle(Nova.secondary)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 14)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Nova.field))
            .animation(.smooth, value: people)
            Spacer(minLength: 0)
            ShareLink(item: message) { IconLabel(title: "Send to friends", systemImage: "square.and.arrow.up") }
                .buttonStyle(.novaPrimary)
        }
        .padding(.horizontal, 20)
        .padding(.bottom, 20)
    }

    private var message: String {
        "Our Nova ride to \(ride.dropoffTitle) is \((ride.fareCents ?? 0).dollars). Split \(people) ways, your share is \(share.dollars)."
    }
}
