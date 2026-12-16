import MapKit
import SwiftUI
import UserNotifications

/// Matching with a driver (canvas: Finding).
struct FindingView: View {
    var rideId: String

    @State private var booking = BookingModel.shared
    @State private var ride: Ride?
    @State private var camera: MapCameraPosition = .automatic
    @State private var startedAt = Date.now
    @State private var confirmEdit = false
    @State private var cancelling = false
    @State private var error: String?
    @State private var pulse = false

    var body: some View {
        ZStack {
            map
            VStack { Spacer(); card }
        }
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
        .navigationBarBackButtonHidden()
        .task { await poll() }
        .onAppear { withAnimation(.easeInOut(duration: 1.6).repeatForever(autoreverses: true)) { pulse = true } }
        .confirmationDialog("Change your pickup?", isPresented: $confirmEdit, titleVisibility: .visible) {
            Button("Cancel request and edit pickup", role: .destructive) { Task { await cancel(thenEdit: true) } }
        } message: {
            Text("To move the pickup we cancel this request. It's free while we're still finding a driver.")
        }
    }

    private var pickup: CLLocationCoordinate2D? {
        ride.map { CLLocationCoordinate2D(latitude: $0.pickup.lat, longitude: $0.pickup.lng) } ?? booking.pickup?.point.coordinate
    }

    private var map: some View {
        Map(position: $camera) {
            if let p = pickup {
                Annotation("Searching", coordinate: p, anchor: .center) {
                    ZStack {
                        Circle().fill(Nova.cobalt.opacity(0.10)).frame(width: 300, height: 300).scaleEffect(pulse ? 1 : 0.85)
                        Circle().fill(Nova.cobalt.opacity(0.16)).frame(width: 210, height: 210).scaleEffect(pulse ? 1 : 0.9)
                        Circle().fill(Nova.cobalt.opacity(0.24)).frame(width: 120, height: 120)
                        PickupMarker()
                    }
                    .allowsHitTesting(false)
                }
                .annotationTitles(.hidden)
            }
            ForEach(booking.nearbyCars) { car in
                Annotation("Nova car", coordinate: .init(latitude: car.lat, longitude: car.lng), anchor: .center) {
                    CarGlyph(heading: car.heading ?? 0)
                }
                .annotationTitles(.hidden)
            }
            if let r = ride {
                Annotation("Drop-off", coordinate: .init(latitude: r.dropoff.lat, longitude: r.dropoff.lng), anchor: .center) { DropoffMarker() }
                    .annotationTitles(.hidden)
            }
        }
        .mapStyle(.nova)
        .ignoresSafeArea()
    }

    private var card: some View {
        VStack(alignment: .leading, spacing: 14) {
            Grabber().frame(maxWidth: .infinity)
            VStack(alignment: .leading, spacing: 2) {
                Text("Finding your driver").nova(24, .bold, tracking: -0.5)
                Text(nearbyLine).nova(15).foregroundStyle(Nova.secondary)
            }
            TimelineView(.periodic(from: startedAt, by: 0.5)) { ctx in
                let t = ctx.date.timeIntervalSince(startedAt)
                let progress = min(0.95, 1 - exp(-t / 40))
                GeometryReader { g in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color(hex: 0xE5E5EA))
                        Capsule().fill(Nova.cobalt).frame(width: max(12, g.size.width * progress))
                    }
                }
                .frame(height: 6)
                .animation(.linear(duration: 0.5), value: progress)
                .accessibilityElement()
                .accessibilityLabel("Matching")
                .accessibilityValue("\(Int(progress * 100)) percent")
            }
            .frame(height: 6)

            VStack(spacing: 0) {
                RouteSummaryRows(pickup: ride?.pickup.name ?? booking.pickup?.name ?? "Pickup",
                                 dropoff: ride?.dropoff.name ?? booking.dropoff?.name ?? "Drop-off")
                    .overlay(alignment: .bottom) { Hairline() }
                HStack {
                    Text("\(ride?.productName ?? booking.selectedOption?.name ?? "Nova") · \(booking.paymentLabel)").nova(16)
                    Spacer()
                    Text((ride?.fareCents ?? booking.selectedOption?.fareCents ?? 0).dollars).nova(17, .bold)
                }
                .frame(height: 46)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 6)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))

            ErrorText(message: error)

            HStack(spacing: 8) {
                Button("Edit pickup") { confirmEdit = true }
                    .buttonStyle(.novaGray)
                Button { Task { await cancel(thenEdit: false) } } label: {
                    if cancelling { ProgressView().tint(Color(hex: 0xC4161C)) } else { Text("Cancel request") }
                }
                .buttonStyle(RedSoftButtonStyle())
            }
            .disabled(cancelling)
        }
        .padding(.horizontal, 20)
        .padding(.top, 8)
        .padding(.bottom, 26)
        .glassCard(radius: 38)
        .padding(.horizontal, 8)
        .padding(.bottom, 8)
        .ignoresSafeArea(edges: .bottom)
    }

    private var nearbyLine: String {
        if let until = booking.keepLookingUntil, until > .now {
            return "Still looking. We'll keep trying until \(until.clock)."
        }
        let n = booking.nearbyCars.count
        switch n {
        case 0: return "Asking drivers near you. Usually under a minute."
        case 1: return "1 driver nearby. Usually under a minute."
        default: return "\(n) drivers nearby. Usually under a minute."
        }
    }

    // MARK: Logic

    private func poll() async {
        if let p = pickup {
            camera = .region(MKCoordinateRegion(center: p, latitudinalMeters: 1400, longitudinalMeters: 1400).shiftedForSheet(fraction: 0.3))
        }
        while !Task.isCancelled {
            if let r = try? await NovaAPI.ride(rideId) {
                ride = r
                if let at = r.requestedAt, at < startedAt { startedAt = at }
                switch r.status {
                case .accepted, .arriving, .inProgress:
                    if booking.keepLookingUntil != nil {
                        booking.keepLookingUntil = nil
                        Self.tellFound(r)
                    }
                    await booking.sendNotes(to: r.id)
                    booking.path = [.trip(r.id)]
                    return
                case .noDrivers:
                    if let until = booking.keepLookingUntil, until > .now, let again = await booking.rebook() {
                        booking.path = [.finding(again.id)]
                        return
                    }
                    booking.keepLookingUntil = nil
                    booking.path = [.noDrivers(r.id)]
                    return
                case .cancelled, .completed:
                    booking.reset()
                    return
                default: break
                }
            }
            if let p = pickup, let near = try? await NovaAPI.nearbyDrivers(LatLng(p)) { booking.nearbyCars = near.cars }
            try? await Task.sleep(for: .seconds(3))
        }
    }

    /// "Wait and tell me": a driver accepted while the rider may be looking at something else.
    private static func tellFound(_ ride: Ride) {
        let content = UNMutableNotificationContent()
        content.title = "Found you a driver"
        content.body = "\(ride.driverName) is on the way to \(ride.pickupTitle)."
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "found-\(ride.id)", content: content, trigger: nil))
    }

    private func cancel(thenEdit: Bool) async {
        booking.keepLookingUntil = nil
        cancelling = true
        defer { cancelling = false }
        do {
            _ = try await NovaAPI.cancel(rideId, reason: thenEdit ? "Rider changed the pickup" : "Rider cancelled while finding a driver")
            booking.quote = nil
            booking.path = thenEdit ? [.options, .pickup] : [.options]
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// Soft red button (#FDECEC / #C4161C) used for "Cancel request".
struct RedSoftButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 17, weight: .semibold))
            .tracking(-0.2)
            .foregroundStyle(Color(hex: 0xC4161C))
            .frame(maxWidth: .infinity)
            .frame(height: 52)
            .background(Capsule().fill(Color(hex: 0xFDECEC).opacity(configuration.isPressed ? 0.7 : 1)))
            .contentShape(Capsule())
    }
}
