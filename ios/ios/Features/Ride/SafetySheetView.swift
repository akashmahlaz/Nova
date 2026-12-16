import CoreLocation
import SwiftUI

/// Who a ride was shared with in this app session (the share itself goes by Messages).
enum TripShareMemory {
    static var sharedWith: [String: [String]] = [:]
}

/// Safety tools during a ride (canvas: SafetySheet).
struct SafetySheetView: View {
    var ride: Ride
    var trip: TripModel
    var onClose: () -> Void
    var onShare: () -> Void

    @Environment(AppModel.self) private var app
    @State private var booking = BookingModel.shared
    @State private var rideCheck = Preferences.rideCheck
    @State private var whereText: String?
    @State private var sosId: String?
    @State private var reporting = false
    @State private var error: String?

    var body: some View {
        GreySheet {
            HStack {
                Text("Safety").nova(24, .heavy, tracking: -0.5)
                Spacer()
                Button(action: onClose) {
                    Image(systemName: "xmark").font(.system(size: 16, weight: .semibold)).foregroundStyle(.black)
                        .frame(width: 44, height: 44).background(Circle().fill(Nova.fill))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
            }

            Button { Task { await callEmergency() } } label: {
                HStack(spacing: 12) {
                    Image(systemName: "phone.fill").font(.system(size: 17))
                        .frame(width: 38, height: 38).background(Circle().fill(.white.opacity(0.2)))
                    VStack(alignment: .leading, spacing: 0) {
                        Text("Call 111").nova(17, .bold)
                        Text("Your live location and plate are shown on screen to read out").nova(13)
                            .multilineTextAlignment(.leading)
                    }
                    Spacer(minLength: 0)
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 18)
                .frame(minHeight: 64)
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(RideColors.red))
                .contentShape(RoundedRectangle(cornerRadius: 22))
            }
            .buttonStyle(.plain)

            VStack(spacing: 0) {
                Button(action: onShare) {
                    SheetRow(systemImage: "square.and.arrow.up", title: "Share live trip", subtitle: shareLine) { Chevron() }
                }
                .buttonStyle(.plain)
                SheetRow(systemImage: "lock", title: "Trip PIN \(ride.tripPin ?? "")", subtitle: "Say it before you get in") { EmptyView() }
                    .accessibilityElement(children: .combine)
                SheetRow(systemImage: "exclamationmark", title: "Ride check", subtitle: "We check in if your car stops for a long time") {
                    CanvasToggle(isOn: $rideCheck, label: "Ride check")
                }
                Button { Task { await report() } } label: {
                    SheetRow(systemImage: "message", title: "Report a safety issue", subtitle: "Reach the Nova safety team", divider: false) {
                        if reporting { ProgressView() } else { Chevron() }
                    }
                }
                .buttonStyle(.plain)
                .disabled(reporting)
            }
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
            .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))

            HStack(alignment: .top, spacing: 10) {
                Image(systemName: "mappin").font(.system(size: 18, weight: .medium)).foregroundStyle(Nova.cobalt)
                Text(whereText ?? "Finding where you are…").nova(14, line: 19)
                Spacer(minLength: 0)
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
            .accessibilityElement(children: .combine)

            if sosId != nil {
                Button("I'm safe now") { Task { await markSafe() } }.buttonStyle(.novaText)
            }
            ErrorText(message: error)
        }
        .onChange(of: rideCheck) { _, on in Preferences.rideCheck = on }
        .task { await describeWhere() }
    }

    private var shareLine: String {
        let names = TripShareMemory.sharedWith[ride.id] ?? []
        if names.isEmpty { return "Send your live trip to someone" }
        return names.count == 1 ? "\(names[0]) is following" : "\(names.count) people are following"
    }

    /// "You're on Queen St near Wellesley St, in a white Toyota Corolla NVA204."
    private func describeWhere() async {
        let here = trip.phase == .onTrip ? (trip.driverCoordinate ?? app.location.coordinate) : app.location.coordinate
        let car = [ride.carDescription.lowercasedFirst, ride.plate].filter { !$0.isEmpty }.joined(separator: " ")
        let tail = car.isEmpty ? "." : (trip.phase == .onTrip ? ", in a \(car)." : ". Your driver is in a \(car).")
        if let place = try? await NovaAPI.reverse(LatLng(here)) {
            let street = place.address?.split(separator: ",").first.map(String.init) ?? place.name
            whereText = "You're near \(street)\(tail)"
        } else {
            whereText = String(format: "You're at %.5f, %.5f", here.latitude, here.longitude) + tail
        }
    }

    private func callEmergency() async {
        Dialer.call("111")
        if sosId == nil, let sos = try? await NovaAPI.sos(rideId: ride.id, at: app.location.point) {
            sosId = sos.id
        }
    }

    private func markSafe() async {
        guard let id = sosId else { return }
        do { try await NovaAPI.markSafe(id); sosId = nil } catch { self.error = error.localizedDescription }
    }

    private func report() async {
        reporting = true
        defer { reporting = false }
        do {
            let t = try await NovaAPI.createTicket(rideId: ride.id, category: "safety", subject: "Safety issue on a ride", message: nil)
            onClose()
            booking.path.append(.support(t.id, "Safety team"))
        } catch {
            self.error = error.localizedDescription
        }
    }
}

extension String {
    var lowercasedFirst: String { isEmpty ? self : prefix(1).lowercased() + dropFirst() }
}
