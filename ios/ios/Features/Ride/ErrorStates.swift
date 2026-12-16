import CoreLocation
import MapKit
import PassKit
import SwiftUI
import UIKit

/// Amber used for "still working on it" states (canvas: DriverCancelled, Offline).
enum AmberColors {
    static let soft = Color(hex: 0xFFF1D6)
    static let text = Color(hex: 0x8A5300)
}

/// Option row with an icon, title, subtitle and chevron (canvas: NoDrivers).
private struct ChoiceRow: View {
    var systemImage: String
    var title: String
    var subtitle: String
    var selected = false
    var busy = false
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: systemImage)
                    .font(.system(size: 20, weight: .medium))
                    .foregroundStyle(selected ? Nova.cobalt : .black)
                    .frame(width: 24)
                VStack(alignment: .leading, spacing: 0) {
                    Text(title).nova(16, .semibold)
                    Text(subtitle).nova(13).foregroundStyle(Nova.secondary)
                }
                Spacer(minLength: 0)
                if busy {
                    ProgressView()
                } else {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(Color(hex: 0xAEAEB2))
                }
            }
            .foregroundStyle(.black)
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(selected ? Color.white : Nova.field))
            .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(selected ? Nova.cobalt : .clear, lineWidth: 2))
            .contentShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Grey info row with an icon (#F2F2F7, radius 20).
struct InfoRow: View {
    var systemImage: String
    var text: String
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: systemImage).font(.system(size: 18, weight: .medium)).frame(width: 22)
            Text(text).nova(15, line: 20).frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))
        .accessibilityElement(children: .combine)
    }
}

// MARK: - No drivers

/// Nobody accepted in time (canvas: NoDrivers).
struct NoDriversView: View {
    var rideId: String

    @State private var booking = BookingModel.shared
    @State private var ride: Ride?
    @State private var camera: MapCameraPosition = .automatic
    @State private var busyRow: String?
    @State private var error: String?
    @State private var showSchedule = false

    var body: some View {
        ZStack(alignment: .topLeading) {
            map
            Button { back() } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundStyle(Color(hex: 0x1C1C1E))
                    .frame(width: 44, height: 44)
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .glassControl(Circle())
            .padding(.leading, 16)
            .padding(.top, 4)
            .accessibilityLabel("Back")
            VStack(spacing: 0) {
                Spacer()
                sheet
            }
            .ignoresSafeArea(edges: .bottom)
        }
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
        .navigationBarBackButtonHidden()
        .task { await load() }
        .sheet(isPresented: $showSchedule) {
            ScheduleView(mode: .booking) { showSchedule = false }
        }
    }

    private var map: some View {
        Map(position: $camera) {
            if let ride {
                let route = Polyline.decode(ride.polyline)
                if route.count > 1 {
                    MapPolyline(coordinates: route).stroke(.white, style: StrokeStyle(lineWidth: 11, lineCap: .round, lineJoin: .round))
                    MapPolyline(coordinates: route).stroke(Nova.cobalt, style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
                }
                Annotation("Pickup", coordinate: ride.pickupCoordinate, anchor: .center) { PickupMarker() }
                    .annotationTitles(.hidden)
                Annotation("Drop-off", coordinate: ride.dropoffCoordinate, anchor: .center) { DropoffMarker(label: ride.dropoffTitle) }
                    .annotationTitles(.hidden)
            }
        }
        .mapStyle(.nova)
        .mapControls { }
        .ignoresSafeArea()
    }

    private var sheet: some View {
        RideSheet(spacing: 12) {
            HStack(spacing: 14) {
                ZStack {
                    Circle().fill(Color(hex: 0xD6DAF7))
                    Image(systemName: "car.2.fill").font(.system(size: 24, weight: .semibold)).foregroundStyle(Nova.onTint)
                }
                .frame(width: 64, height: 64)
                .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 0) {
                    Text("BUSY RIGHT NOW").nova(13, .bold, tracking: 0.2).foregroundStyle(Nova.cobalt)
                    Text("All nearby drivers are on trips").nova(22, .heavy, line: 25, tracking: -0.6)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            Text(bodyText).nova(15, line: 21).foregroundStyle(Nova.secondary)
                .fixedSize(horizontal: false, vertical: true)
            VStack(spacing: 6) {
                ChoiceRow(systemImage: "bell", title: "Wait and tell me",
                          subtitle: "We keep looking for 10 min while Nova is open",
                          selected: true, busy: busyRow == "wait") { Task { await waitAndTell() } }
                if let other = otherOption {
                    ChoiceRow(systemImage: "car", title: "Try \(other.name)", subtitle: otherLine(other)) {
                        booking.selectedProductId = other.productId
                        booking.path = [.options]
                    }
                }
                ChoiceRow(systemImage: "calendar", title: "Schedule for \(suggestedTime.clock)",
                          subtitle: "When more drivers are online") {
                    booking.scheduledAt = suggestedTime
                    showSchedule = true
                }
            }
            .disabled(busyRow != nil)
            ErrorText(message: error)
            if let note = NovaCompany.busyPricingNote {
                Text(note).nova(13, line: 18).foregroundStyle(Nova.secondary)
                    .multilineTextAlignment(.center).frame(maxWidth: .infinity)
            }
        }
    }

    private var bodyText: String {
        var text = "Drivers usually free up within a few minutes."
        let held = booking.heldRemaining()
        if held > 0, let fare = booking.selectedOption?.fareCents {
            text += " Your fare of \(fare.dollars) stays held until \(Date.now.addingTimeInterval(TimeInterval(held)).clock)."
        }
        return text
    }

    /// The fastest other ride type on the same quote.
    private var otherOption: RideOption? {
        let others = (booking.quote?.options ?? []).filter { $0.productId != (ride?.productId ?? booking.selectedProductId) }
        return others.min { (booking.minutesAway($0.productId) ?? 999) < (booking.minutesAway($1.productId) ?? 999) }
    }

    private func otherLine(_ o: RideOption) -> String {
        if let m = booking.minutesAway(o.productId) { return "\(m) min away · \(o.fareCents.dollars)" }
        return o.fareCents.dollars
    }

    /// Next quarter hour at least 30 minutes from now.
    private var suggestedTime: Date {
        let t = Date.now.addingTimeInterval(30 * 60).timeIntervalSinceReferenceDate
        return Date(timeIntervalSinceReferenceDate: (t / 900).rounded(.up) * 900)
    }

    private func load() async {
        guard let r = try? await NovaAPI.ride(rideId) else { return }
        ride = r
        await booking.restore(from: r)
        let coords = Polyline.decode(r.polyline) + [r.pickupCoordinate, r.dropoffCoordinate]
        if let region = MKCoordinateRegion.fitting(coords, padding: 1.4) {
            camera = .region(region.shiftedForSheet(fraction: 0.55))
        }
    }

    private func waitAndTell() async {
        busyRow = "wait"
        error = nil
        defer { busyRow = nil }
        booking.keepLookingUntil = Date.now.addingTimeInterval(10 * 60)
        if let again = await booking.rebook() {
            booking.path = [.finding(again.id)]
        } else {
            booking.keepLookingUntil = nil
            error = booking.error ?? "We couldn't book again. Try once more."
        }
    }

    private func back() {
        booking.path = booking.dropoff == nil ? [] : [.options]
    }
}

// MARK: - Driver cancelled

/// The driver cancelled and the server is already finding someone else (canvas: DriverCancelled).
struct DriverCancelledView: View {
    var trip: TripModel

    @State private var booking = BookingModel.shared
    @State private var camera: MapCameraPosition = .automatic
    @State private var confirmEdit = false
    @State private var cancelling = false
    @State private var error: String?
    @State private var pulse = false
    @State private var startedAt = Date.now

    var body: some View {
        ZStack {
            map
            VStack(spacing: 0) {
                Spacer()
                sheet
            }
            .ignoresSafeArea(edges: .bottom)
        }
        .task { await pollCars() }
        .onAppear {
            if let at = trip.ride?.requestedAt { startedAt = min(at, .now) }
            if let p = trip.ride?.pickupCoordinate {
                camera = .region(MKCoordinateRegion(center: p, latitudinalMeters: 1400, longitudinalMeters: 1400).shiftedForSheet(fraction: 0.3))
            }
            withAnimation(.easeInOut(duration: 1.6).repeatForever(autoreverses: true)) { pulse = true }
        }
        .confirmationDialog("Change your pickup?", isPresented: $confirmEdit, titleVisibility: .visible) {
            Button("Cancel request and edit pickup", role: .destructive) { Task { await cancel(thenEdit: true) } }
        } message: {
            Text("To move the pickup we cancel this request. It's free while we're still finding a driver.")
        }
    }

    private var name: String { trip.previousDriverName ?? "Your driver" }

    private var map: some View {
        Map(position: $camera) {
            if let ride = trip.ride {
                Annotation("Searching", coordinate: ride.pickupCoordinate, anchor: .center) {
                    ZStack {
                        Circle().fill(Nova.cobalt.opacity(0.10)).frame(width: 240, height: 240).scaleEffect(pulse ? 1 : 0.88)
                        Circle().fill(Nova.cobalt.opacity(0.18)).frame(width: 140, height: 140).scaleEffect(pulse ? 1 : 0.92)
                        PickupMarker()
                    }
                    .allowsHitTesting(false)
                }
                .annotationTitles(.hidden)
                Annotation("Drop-off", coordinate: ride.dropoffCoordinate, anchor: .center) { DropoffMarker() }
                    .annotationTitles(.hidden)
            }
            ForEach(booking.nearbyCars) { car in
                Annotation("Nova car", coordinate: .init(latitude: car.lat, longitude: car.lng), anchor: .center) {
                    CarGlyph(heading: car.heading ?? 0)
                }
                .annotationTitles(.hidden)
            }
        }
        .mapStyle(.nova)
        .mapControls { }
        .ignoresSafeArea()
    }

    private var sheet: some View {
        RideSheet {
            HStack(spacing: 12) {
                Image(systemName: "car")
                    .font(.system(size: 20, weight: .medium))
                    .foregroundStyle(AmberColors.text)
                    .frame(width: 48, height: 48)
                    .background(Circle().fill(AmberColors.soft))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 0) {
                    Text("FINDING ANOTHER DRIVER").nova(13, .bold, tracking: 0.2).foregroundStyle(AmberColors.text)
                    Text("\(name) had to cancel").nova(24, .heavy, tracking: -0.6)
                }
            }
            Text(message).nova(15, line: 21).foregroundStyle(Nova.secondary)
                .fixedSize(horizontal: false, vertical: true)
            TimelineView(.periodic(from: startedAt, by: 0.5)) { ctx in
                let t = ctx.date.timeIntervalSince(startedAt)
                RideProgressBar(progress: min(0.95, max(0.08, 1 - exp(-t / 40))), label: "Matching")
            }
            .frame(height: 6)
            InfoRow(systemImage: "bell", text: "We'll show your new driver here the moment one accepts.")
            ErrorText(message: error)
            HStack(spacing: 8) {
                Button("Edit pickup") { confirmEdit = true }
                    .buttonStyle(.novaGray)
                Button { Task { await cancel(thenEdit: false) } } label: {
                    if cancelling { ProgressView().tint(RideColors.red) } else { Text("Cancel request") }
                }
                .buttonStyle(RedSoftButtonStyle())
            }
            .disabled(cancelling)
        }
    }

    private var message: String {
        var text = "We're asking drivers near you now"
        if let fare = trip.ride?.fareCents { text += ", and your fare stays at \(fare.dollars)" }
        return text + ". You won't be charged for the cancelled ride."
    }

    private func pollCars() async {
        while !Task.isCancelled {
            if let p = trip.ride?.pickupCoordinate, let near = try? await NovaAPI.nearbyDrivers(LatLng(p)) {
                withAnimation(.linear(duration: 1)) { booking.nearbyCars = near.cars }
            }
            try? await Task.sleep(for: .seconds(4))
        }
    }

    private func cancel(thenEdit: Bool) async {
        cancelling = true
        error = nil
        defer { cancelling = false }
        do {
            _ = try await NovaAPI.cancel(trip.rideId, reason: thenEdit ? "Rider changed the pickup after the driver cancelled" : "Rider cancelled after the driver cancelled")
            if thenEdit, let ride = trip.ride {
                await booking.restore(from: ride)
                booking.quote = nil
                booking.path = [.options, .pickup]
            } else {
                booking.reset()
            }
        } catch {
            self.error = error.localizedDescription
        }
    }
}

// MARK: - Offline

/// "No internet connection" glass status card (canvas: Offline, top).
struct OfflineBanner: View {
    var updatedAt: Date?
    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "globe")
                .font(.system(size: 16, weight: .medium))
                .foregroundStyle(AmberColors.text)
                .frame(width: 32, height: 32)
                .background(Circle().fill(AmberColors.soft))
            VStack(alignment: .leading, spacing: 0) {
                Text("No internet connection").nova(14, .semibold, line: 18)
                Text(updatedAt.map { "Trying again. Last update \($0.clock)." } ?? "Trying again.")
                    .nova(14, line: 18).foregroundStyle(Nova.secondary)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .glassCard(radius: 22)
        .padding(.horizontal, 16)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.updatesFrequently)
    }
}

/// The ride card while the phone is offline (canvas: Offline, sheet).
struct OfflineRideCard: View {
    var ride: Ride
    var onTrip: Bool
    var onPin: () -> Void

    var body: some View {
        RideSheet {
            VStack(alignment: .leading, spacing: 0) {
                Text(onTrip ? "STILL ON YOUR TRIP" : "STILL BOOKED").nova(13, .bold, tracking: 0.2).foregroundStyle(Nova.cobalt)
                Text(onTrip ? "You're still on your way" : "\(ride.driverName) is still coming").nova(26, .heavy, tracking: -0.6)
            }
            Text("Your ride is safe on Nova's side. The map will catch up as soon as you're back online.")
                .nova(15, line: 21).foregroundStyle(Nova.secondary)
                .fixedSize(horizontal: false, vertical: true)
            DriverRow(ride: ride)
            InfoRow(systemImage: "phone", text: "Calls still work over the phone network.")
            HStack(spacing: 8) {
                Button { Dialer.call(ride.driver?.phone) } label: {
                    IconLabel(title: "Call \(ride.driverName)", systemImage: "phone.fill")
                }
                .buttonStyle(.novaPrimary)
                .disabled(ride.driver?.phone == nil)
                if let pin = ride.tripPin {
                    Button("Trip PIN \(pin)", action: onPin)
                        .buttonStyle(.novaGray)
                        .accessibilityLabel("Trip PIN \(pin.map(String.init).joined(separator: " ")). Show my Beacon")
                }
            }
        }
    }
}

// MARK: - Location off

/// Home when Nova can't use the rider's location (canvas: LocationOff).
struct LocationOffCard: View {
    var onMap: () -> Void
    var onType: () -> Void

    var body: some View {
        RideSheet(spacing: 12) {
            HStack(alignment: .top, spacing: 14) {
                Image(systemName: "location")
                    .font(.system(size: 22, weight: .medium))
                    .foregroundStyle(Nova.cobalt)
                    .frame(width: 52, height: 52)
                    .background(Circle().fill(Nova.tint))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Nova can't see where you are").nova(22, .heavy, line: 25, tracking: -0.6)
                    Text("Location is off for Nova, so you choose the pickup. Drivers still see the exact spot you pick.")
                        .nova(15, line: 21).foregroundStyle(Nova.secondary)
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            .padding(.top, 4)
            Button(action: onMap) { IconLabel(title: "Set pickup on the map", systemImage: "mappin") }
                .buttonStyle(.novaPrimary)
            Button(action: onType) { IconLabel(title: "Type an address", systemImage: "magnifyingglass") }
                .buttonStyle(.novaGray)
            Button("Turn on location in Settings") {
                if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
            }
            .buttonStyle(.novaText)
        }
    }
}

/// "Move the map to set pickup" pill over a centred pin.
struct MovePinHint: View {
    var body: some View {
        VStack(spacing: 16) {
            Text("Move the map to set pickup").nova(13, .semibold)
                .padding(.horizontal, 12).padding(.vertical, 7)
                .glassCard(radius: 16)
            VStack(spacing: 0) {
                Circle().fill(Nova.cobalt).frame(width: 30, height: 30)
                    .overlay(Circle().strokeBorder(.white, lineWidth: 4))
                    .shadow(color: .black.opacity(0.3), radius: 4, y: 3)
                Rectangle().fill(Nova.cobalt).frame(width: 3, height: 16)
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

// MARK: - Payment failed

/// Shown over the trip summary when the card charge for this ride failed (canvas: PaymentFailed).
struct PaymentDueOverlay: View {
    var ride: Ride

    @Environment(AppModel.self) private var app
    @State private var booking = BookingModel.shared
    @State private var due: PaymentDue?
    @State private var paying = false
    @State private var error: String?
    @State private var chooseCard = false
    @State private var service = DuePaymentService()

    var body: some View {
        ZStack(alignment: .bottom) {
            Color.clear
            if let due {
                Color.black.opacity(0.28).ignoresSafeArea().transition(.opacity)
                sheet(due).transition(.move(edge: .bottom))
            }
        }
        .ignoresSafeArea(edges: .bottom)
        .allowsHitTesting(due != nil)
        .animation(.smooth, value: due?.rideId)
        .task(id: LiveSocket.shared.paymentDueTick) { await load() }
        .confirmationDialog("Pay \(due?.amountCents.dollars ?? "") with", isPresented: $chooseCard, titleVisibility: .visible) {
            ForEach(booking.cards) { card in
                Button(cardTitle(card)) { Task { await pay(card: card) } }
            }
            Button("Manage cards in Account") { app.tab = .account }
        }
    }

    private func sheet(_ due: PaymentDue) -> some View {
        RideSheet {
            HStack(spacing: 12) {
                Image(systemName: "creditcard")
                    .font(.system(size: 20, weight: .medium))
                    .foregroundStyle(RideColors.red)
                    .frame(width: 48, height: 48)
                    .background(Circle().fill(RideColors.redSoft))
                    .accessibilityHidden(true)
                Text("Payment didn't go through").nova(22, .heavy, tracking: -0.6)
                Spacer(minLength: 0)
                if paying { ProgressView() }
            }
            Text(message(due)).nova(15, line: 21).foregroundStyle(Nova.secondary)
                .fixedSize(horizontal: false, vertical: true)
            cardRow(due)
            ErrorText(message: error)
            if DuePaymentService.canUseApplePay {
                PayWithApplePayButton(.plain) { Task { await payWithApplePay(due) } }
                    .payWithApplePayButtonStyle(.black)
                    .frame(height: 52)
                    .clipShape(Capsule())
                    .disabled(paying)
            }
            Button { chooseCard = true } label: { IconLabel(title: "Use another card", systemImage: "creditcard") }
                .buttonStyle(.novaGray)
                .disabled(paying)
            if let note = NovaCompany.unpaidFareNote {
                Text(note).nova(13, line: 18).foregroundStyle(Nova.secondary)
                    .multilineTextAlignment(.center).frame(maxWidth: .infinity)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
    }

    private var failedCard: SavedCard? { booking.cards.first }

    private func message(_ due: PaymentDue) -> String {
        let place = due.dropoffName ?? ride.dropoffTitle
        let lead = "Choose another way to pay for your ride to \(place)."
        if due.amountCents >= (ride.fareCents ?? due.amountCents) {
            let card = failedCard.map { ($0.brand ?? "card").capitalized } ?? "card"
            return lead + " Nothing was taken from your \(card)."
        }
        return lead + " \(due.amountCents.dollars) of it is still to pay."
    }

    private func cardRow(_ due: PaymentDue) -> some View {
        HStack(spacing: 12) {
            CardBadge(brand: failedCard?.brand)
            VStack(alignment: .leading, spacing: 0) {
                Text(failedCard.map(cardTitle) ?? "Your card").nova(16, .semibold)
                Text(Self.reason(due.failureCode)).nova(13).foregroundStyle(RideColors.red)
            }
            Spacer(minLength: 0)
            Text(due.amountCents.dollars).nova(17, .bold)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))
        .accessibilityElement(children: .combine)
    }

    private func cardTitle(_ card: SavedCard) -> String {
        "\((card.brand ?? "Card").capitalized) ···· \(card.last4 ?? "")"
    }

    static func reason(_ code: String?) -> String {
        switch code {
        case "insufficient_funds": "Not enough money on the card"
        case "expired_card": "This card has expired"
        case "authentication_required": "Your bank wants to confirm it"
        case "incorrect_cvc", "invalid_cvc": "The security code didn't match"
        case "card_declined", "generic_decline", "do_not_honor", nil: "Declined by your bank"
        default: "The charge didn't go through"
        }
    }

    // MARK: Logic

    private func load() async {
        if booking.cards.isEmpty { await booking.loadCards() }
        guard let list = try? await NovaAPI.paymentsDue() else { return }
        due = list.first { $0.rideId == ride.id }
    }

    private func payWithApplePay(_ due: PaymentDue) async {
        await run { try await service.payWithApplePay(rideId: due.rideId, label: "Ride to \(due.dropoffName ?? ride.dropoffTitle)") }
    }

    private func pay(card: SavedCard) async {
        guard let due else { return }
        await run { try await service.pay(rideId: due.rideId, cardId: card.id) }
    }

    private func run(_ work: () async throws -> [PaymentDue]) async {
        paying = true
        error = nil
        defer { paying = false }
        do {
            let left = try await work()
            due = left.first { $0.rideId == ride.id }
        } catch DuePaymentService.Failure.cancelled {
            return
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// Small card network badge (VISA on navy, others on black).
struct CardBadge: View {
    var brand: String?
    var body: some View {
        let b = (brand ?? "").lowercased()
        Group {
            if b.isEmpty {
                Image(systemName: "creditcard").font(.system(size: 15, weight: .semibold)).foregroundStyle(.white)
            } else {
                Text(b == "visa" ? "VISA" : b == "mastercard" ? "MC" : b == "amex" ? "AMEX" : String(b.prefix(4)).uppercased())
                    .font(.system(size: 11, weight: .heavy)).italic()
                    .foregroundStyle(.white)
            }
        }
        .frame(width: 44, height: 30)
        .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(b == "visa" ? Color(hex: 0x1A1F71) : Color(hex: 0x1C1C1E)))
        .accessibilityHidden(true)
    }
}

// MARK: - Ride cancelled by the driver after waiting

/// The trip ended without a ride, usually a no-show after the driver waited at pickup.
struct RideCancelledView: View {
    var ride: Ride
    @State private var booking = BookingModel.shared

    var body: some View {
        VStack(spacing: 16) {
            Spacer()
            Image(systemName: "car")
                .font(.system(size: 26, weight: .medium))
                .foregroundStyle(RideColors.red)
                .frame(width: 64, height: 64)
                .background(Circle().fill(RideColors.redSoft))
                .accessibilityHidden(true)
            Text(noShow ? "Your driver couldn't find you" : "Your ride was cancelled")
                .nova(26, .heavy, tracking: -0.6)
            Text(detail).nova(15, line: 21).foregroundStyle(Nova.secondary)
            Spacer()
            VStack(spacing: 8) {
                Button("Book again") {
                    Task {
                        await booking.restore(from: ride)
                        booking.path = [.options]
                    }
                }
                .buttonStyle(.novaPrimary)
                Button("Done") { booking.reset() }.buttonStyle(.novaText)
            }
        }
        .multilineTextAlignment(.center)
        .padding(.horizontal, 24)
        .padding(.bottom, 24)
        .novaScreen()
    }

    private var noShow: Bool { ride.cancelReason == "rider_no_show" }

    private var detail: String {
        var text = noShow
            ? "\(ride.driverName) waited at \(ride.pickupTitle), so the trip was cancelled."
            : "This trip to \(ride.dropoffTitle) didn't go ahead."
        if let fee = ride.cancelFeeCents, fee > 0 { text += " A fee of \(fee.dollars) applies." }
        return text
    }
}
