import MapKit
import SwiftUI

/// The live ride: map with the driver, and the card for where the trip is
/// (canvas: EnRoute, Arrived, OnTrip, with Safety, Share, Cancel, Chat, Beacon and Change destination).
struct TripHostView: View {
    var rideId: String

    @Environment(AppModel.self) private var app
    @State private var trip: TripModel
    @State private var booking = BookingModel.shared
    @State private var network = NetworkMonitor.shared
    @State private var camera: MapCameraPosition = .automatic
    @State private var overlay: Overlay?
    @State private var showChat = false
    @State private var showBeacon = false
    @State private var showPickupInfo = false
    @State private var showSplit = false
    @State private var inCar = false
    @State private var cancelling = false
    @State private var cancelError: String?
    @State private var offeredShare = false

    enum Overlay: Equatable { case safety, share, cancel, changeDestination }

    init(rideId: String) {
        self.rideId = rideId
        _trip = State(initialValue: TripModel(rideId: rideId))
    }

    var body: some View {
        Group {
            switch trip.phase {
            case .ended:
                if let ride = trip.ride { TripEndView(ride: ride) }
            case .cancelled:
                if let ride = trip.ride { RideCancelledView(ride: ride) }
            case .driverCancelled:
                DriverCancelledView(trip: trip)
            case .noDrivers:
                NoDriversView(rideId: rideId)
            default:
                live
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
        .navigationBarBackButtonHidden()
        .task { await trip.run() }
        .onChange(of: DeepLinkRouter.shared.pendingTrip?.rideId, initial: true) { _, id in
            guard id == rideId, let action = DeepLinkRouter.shared.pendingTrip?.action else { return }
            DeepLinkRouter.shared.pendingTrip = nil
            switch action {
            case .chat: showChat = true
            case .share: overlay = .share
            }
        }
        .navigationDestination(isPresented: $showChat) { ChatView(trip: trip) }
        .fullScreenCover(isPresented: $showBeacon) {
            if let ride = trip.ride { BeaconView(ride: ride) }
        }
        .sheet(isPresented: $showPickupInfo) {
            if let ride = trip.ride {
                PickupInfoSheet(ride: ride) { showPickupInfo = false; showChat = true }
                    .presentationDetents([.height(330)])
                    .presentationCornerRadius(38)
            }
        }
        .sheet(isPresented: $showSplit) {
            if let ride = trip.ride {
                SplitFareSheet(ride: ride).presentationDetents([.height(420)]).presentationCornerRadius(38)
            }
        }
    }

    // MARK: Live

    private var live: some View {
        ZStack(alignment: .top) {
            map
            if overlay == .safety || overlay == .share || overlay == .cancel {
                Color.black.opacity(overlay == .cancel ? 0.28 : 0.2).ignoresSafeArea()
                    .onTapGesture { withAnimation(.smooth) { overlay = nil } }
                    .transition(.opacity)
            }
            if overlay != .safety && overlay != .share {
                if network.isOnline {
                    topBar
                } else {
                    OfflineBanner(updatedAt: trip.updatedAt).padding(.top, 4).transition(.move(edge: .top).combined(with: .opacity))
                }
            }
            VStack(spacing: 0) {
                Spacer()
                bottom
            }
            .ignoresSafeArea(edges: .bottom)
        }
        .animation(.smooth(duration: 0.35), value: overlay)
        .animation(.smooth, value: trip.phase)
        .animation(.smooth, value: network.isOnline)
        .onChange(of: network.isOnline) { _, online in if online { Task { await trip.reload() } } }
        .onChange(of: trip.phase) { _, p in
            fitCamera()
            if p == .onTrip { inCar = false; showBeacon = false }
        }
        .onChange(of: trip.driverCoordinate?.latitude) { _, _ in if camera.positionedByUser == false { fitCamera() } }
        .onAppear { fitCamera(); offerNightShare() }
    }

    @ViewBuilder private var bottom: some View {
        switch overlay {
        case .safety:
            if let ride = trip.ride {
                SafetySheetView(ride: ride, trip: trip,
                                onClose: { overlay = nil },
                                onShare: { overlay = .share })
                .transition(.move(edge: .bottom))
            }
        case .share:
            if let ride = trip.ride {
                ShareTripSheet(ride: ride, etaText: etaClock) { overlay = nil }
                    .transition(.move(edge: .bottom))
            }
        case .cancel:
            cancelDialog
                .padding(.horizontal, 16)
                .padding(.bottom, 40)
                .transition(.scale(scale: 0.95).combined(with: .opacity))
        case .changeDestination:
            if let ride = trip.ride {
                ChangeDestinationSheet(ride: ride, trip: trip) { overlay = nil }
                    .transition(.move(edge: .bottom))
            }
        case nil:
            if !network.isOnline, let ride = trip.ride {
                OfflineRideCard(ride: ride, onTrip: trip.phase == .onTrip) { showBeacon = true }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            } else {
                card.transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
    }

    // MARK: Map

    private var map: some View {
        Map(position: $camera) {
            if let ride = trip.ride {
                if trip.phase == .onTrip {
                    let route = Polyline.decode(ride.polyline)
                    if route.count > 1 {
                        MapPolyline(coordinates: route).stroke(.white, style: StrokeStyle(lineWidth: 11, lineCap: .round, lineJoin: .round))
                        MapPolyline(coordinates: route).stroke(Nova.cobalt, style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
                    }
                    Annotation("Drop-off", coordinate: ride.dropoffCoordinate, anchor: .center) {
                        DropoffMarker(label: ride.dropoff.name)
                    }
                    .annotationTitles(.hidden)
                } else if trip.phase == .arrived {
                    Annotation("You", coordinate: app.location.location?.coordinate ?? ride.pickupCoordinate, anchor: .center) {
                        UserDot()
                    }
                    .annotationTitles(.hidden)
                } else {
                    Annotation("You", coordinate: ride.pickupCoordinate, anchor: .center) {
                        PickupMarker()
                            .overlay(alignment: .bottom) {
                                Text("You").nova(13, .semibold).fixedSize()
                                    .padding(.horizontal, 10).padding(.vertical, 6)
                                    .glassCard(radius: 14)
                                    .offset(y: -34)
                            }
                    }
                    .annotationTitles(.hidden)
                }
                if let c = trip.driverCoordinate {
                    Annotation(ride.driverName, coordinate: c, anchor: .center) {
                        CarGlyph(heading: trip.driverHeading, color: network.isOnline ? Nova.cobalt : Color(hex: 0x8E8E93))
                            .animation(.linear(duration: 1), value: trip.driverHeading)
                    }
                    .annotationTitles(.hidden)
                }
            }
        }
        .mapStyle(.nova)
        .mapControls { }
        .ignoresSafeArea()
    }

    private func fitCamera() {
        guard let ride = trip.ride else { return }
        var coords: [CLLocationCoordinate2D] = []
        switch trip.phase {
        case .onTrip: coords = [trip.driverCoordinate ?? ride.pickupCoordinate, ride.dropoffCoordinate]
        case .arrived: coords = [trip.driverCoordinate ?? ride.pickupCoordinate, ride.pickupCoordinate]
        default: coords = [trip.driverCoordinate, ride.pickupCoordinate].compactMap { $0 }
        }
        if coords.count == 1, let c = coords.first {
            withAnimation(.smooth) {
                camera = .region(MKCoordinateRegion(center: c, latitudinalMeters: 700, longitudinalMeters: 700).shiftedForSheet(fraction: 0.6))
            }
        } else if let r = MKCoordinateRegion.fitting(coords, padding: 1.8) {
            withAnimation(.smooth) { camera = .region(r.shiftedForSheet(fraction: 0.6)) }
        }
    }

    // MARK: Top bar

    private var etaClock: String? { trip.arrivalTime?.clock }

    private var topBar: some View {
        HStack {
            if trip.phase == .enRoute, let t = etaClock {
                Text("Arriving \(t)").nova(15, .semibold)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .glassControl(RoundedRectangle(cornerRadius: 22, style: .continuous))
            }
            Spacer()
            SafetyPill { overlay = .safety }
        }
        .padding(.horizontal, 16)
        .padding(.top, 4)
    }

    // MARK: Cards

    @ViewBuilder private var card: some View {
        if let ride = trip.ride {
            switch trip.phase {
            case .arrived: arrivedCard(ride)
            case .onTrip: onTripCard(ride)
            default: enRouteCard(ride)
            }
        } else {
            RideSheet {
                if let e = trip.loadError {
                    ErrorText(message: e)
                    Button("Try again") { Task { await trip.reload() } }.buttonStyle(.novaGray)
                } else {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 160)
                }
            }
        }
    }

    private func enRouteCard(_ ride: Ride) -> some View {
        RideSheet {
            HStack(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 0) {
                    Text("DRIVER ON THE WAY").nova(13, .semibold).foregroundStyle(Nova.cobalt)
                    Text(trip.etaSeconds == nil ? "On the way" : "\(trip.minutesAway) min away")
                        .nova(28, .heavy, tracking: -0.6)
                        .contentTransition(.numericText())
                }
                Spacer()
                if let pin = ride.tripPin { pinBlock(pin) }
            }
            RideProgressBar(progress: trip.progress, label: "Driver progress")
            DriverRow(ride: ride)
            messageCall(ride)
            HStack(spacing: 8) {
                ActionTile(title: "Share trip", systemImage: "square.and.arrow.up") { overlay = .share }
                ActionTile(title: "Pickup", systemImage: "mappin") { showPickupInfo = true }
                ActionTile(title: "Cancel", systemImage: "xmark", color: RideColors.red) { overlay = .cancel }
            }
            Text("Meet at \(ride.pickupTitle). \(ride.driverName) waits \(TripModel.freeWaitSeconds / 60) min after arriving.")
                .nova(13).foregroundStyle(Nova.secondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
        }
    }

    private func pinBlock(_ pin: String) -> some View {
        VStack(alignment: .trailing, spacing: 0) {
            Text("Trip PIN").nova(12).foregroundStyle(Nova.secondary)
            Text(pin).font(.system(size: 22, weight: .heavy)).tracking(3).foregroundStyle(Nova.onTint)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Trip PIN \(pin.map(String.init).joined(separator: " "))")
    }

    private func messageCall(_ ride: Ride) -> some View {
        MessageCallRow(name: ride.driverName, unread: trip.unread, canCall: ride.driver?.phone != nil,
                       onMessage: { showChat = true },
                       onCall: { Dialer.call(ride.driver?.phone) })
    }

    private func arrivedCard(_ ride: Ride) -> some View {
        RideSheet {
            VStack(alignment: .leading, spacing: 0) {
                Text("YOUR DRIVER IS HERE").nova(13, .semibold).foregroundStyle(Nova.green)
                Text("Look for this plate").nova(28, .heavy, tracking: -0.6)
            }
            VStack(spacing: 10) {
                RidePlate(plate: ride.plateSpaced, size: 36)
                Text([ride.carDescription, ride.driverName].filter { !$0.isEmpty }.joined(separator: " · "))
                    .nova(15).foregroundStyle(Nova.tertiary)
            }
            .frame(maxWidth: .infinity)
            .padding(18)
            .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Nova.field))
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 0) {
                    Text("Trip PIN").nova(12, .semibold).foregroundStyle(Nova.onTint)
                    Text(ride.tripPin ?? "----").font(.system(size: 26, weight: .heavy)).tracking(4).foregroundStyle(Nova.onTint)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 14).padding(.vertical, 12)
                .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.tint))
                .accessibilityElement(children: .combine)
                TimelineView(.periodic(from: .now, by: 1)) { ctx in
                    let left = trip.freeWaitLeft(at: ctx.date)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(left > 0 ? "Free wait" : "Waiting time").nova(12, .semibold).foregroundStyle(Nova.secondary)
                        Text("\(left / 60):\(String(format: "%02d", left % 60))")
                            .font(.system(size: 26, weight: .heavy)).monospacedDigit()
                            .contentTransition(.numericText(countsDown: true))
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 14).padding(.vertical, 12)
                    .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))
                    .accessibilityElement(children: .combine)
                }
            }
            Button { showBeacon = true } label: {
                IconLabel(title: "Show my Beacon", systemImage: "sun.max")
            }
            .buttonStyle(.novaLime)
            messageCall(ride)
            if inCar {
                Text("Tell \(ride.driverName) your PIN \(ride.tripPin ?? "") to start the trip.")
                    .nova(15, .medium).foregroundStyle(Nova.onTint)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity, minHeight: 44)
            } else {
                Button("I'm in the car") { withAnimation(.smooth) { inCar = true } }
                    .buttonStyle(.novaText)
            }
        }
    }

    private func onTripCard(_ ride: Ride) -> some View {
        RideSheet {
            HStack(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 0) {
                    Text("ON YOUR WAY").nova(13, .semibold).foregroundStyle(Nova.cobalt)
                    Text(etaClock.map { "Arrive \($0)" } ?? "On your way").nova(28, .heavy, tracking: -0.6)
                }
                Spacer()
                if let s = trip.etaSeconds {
                    Text("\(max(1, s / 60)) min · \(Double(trip.remainingMeters ?? 0).distanceText)")
                        .nova(15).foregroundStyle(Nova.secondary)
                }
            }
            RideProgressBar(progress: trip.progress, label: "Trip progress")
            HStack(spacing: 12) {
                RoundedRectangle(cornerRadius: 2).fill(.black).frame(width: 10, height: 10)
                Text(destinationLine(ride)).nova(16, .semibold).lineLimit(1)
                Spacer(minLength: 0)
                Button("Change") { overlay = .changeDestination }
                    .font(.system(size: 15, weight: .semibold)).foregroundStyle(Nova.cobalt)
            }
            .padding(.horizontal, 14).padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))
            DriverRow(ride: ride)
            HStack(spacing: 8) {
                ActionTile(title: "Share trip", systemImage: "square.and.arrow.up") { overlay = .share }
                ActionTile(title: "Add stop", systemImage: "plus") { overlay = .changeDestination }
                ActionTile(title: "Split fare", systemImage: "person.2") { showSplit = true }
            }
        }
    }

    private func destinationLine(_ ride: Ride) -> String {
        guard let name = ride.dropoff.name else { return ride.dropoff.address ?? "Drop-off" }
        let street = ride.dropoff.address?.split(separator: ",").first.map(String.init)
        if let street, street != name { return "\(name), \(street)" }
        return name
    }

    // MARK: Cancel

    private var cancelDialog: some View {
        let ride = trip.ride
        return VStack(alignment: .leading, spacing: 10) {
            Image(systemName: "car")
                .font(.system(size: 22, weight: .medium))
                .foregroundStyle(RideColors.red)
                .frame(width: 52, height: 52)
                .background(Circle().fill(RideColors.redSoft))
            Text("Cancel this ride?").nova(22, .bold, tracking: -0.4)
            Text(cancelMessage(ride)).nova(15, line: 21).foregroundStyle(Nova.tertiary)
            ErrorText(message: cancelError)
            VStack(spacing: 8) {
                Button("Keep my ride") { overlay = nil }.buttonStyle(.novaPrimary)
                Button { Task { await cancel() } } label: {
                    if cancelling { ProgressView().tint(RideColors.red) } else { Text("Cancel ride") }
                }
                .buttonStyle(RedSoftButtonStyle())
                .disabled(cancelling)
            }
            .padding(.top, 8)
        }
        .padding(.horizontal, 20)
        .padding(.top, 24)
        .padding(.bottom, 20)
        .glassCard(radius: 36)
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
    }

    private func cancelMessage(_ ride: Ride?) -> String {
        guard let ride else { return "" }
        let lead: String
        if trip.phase == .arrived {
            lead = "\(ride.driverName) is here and waiting for you."
        } else {
            let m = trip.minutesAway
            lead = "\(ride.driverName) is \(m) minute\(m == 1 ? "" : "s") away and already driving to you."
        }
        let fee: String
        if let free = ride.cancelFreeUntil, free > .now {
            fee = "Cancelling is free until \(free.clock)."
        } else if let cents = ride.cancelFeePreviewCents, cents > 0 {
            fee = "Cancelling now costs \(cents.dollars)."
        } else {
            fee = "There's no charge to cancel now."
        }
        return lead + " " + fee
    }

    private func cancel() async {
        cancelling = true
        cancelError = nil
        defer { cancelling = false }
        do {
            _ = try await NovaAPI.cancel(rideId, reason: trip.phase == .arrived ? "Rider cancelled after the driver arrived" : "Rider cancelled while the driver was on the way")
            booking.reset()
        } catch {
            cancelError = error.localizedDescription
        }
    }

    // MARK: Share after 9 PM

    private func offerNightShare() {
        guard !offeredShare, Preferences.shareAfterNine else { return }
        offeredShare = true
        let hour = Calendar.current.component(.hour, from: .now)
        if hour >= 21 || hour < 5 { overlay = .share }
    }
}
