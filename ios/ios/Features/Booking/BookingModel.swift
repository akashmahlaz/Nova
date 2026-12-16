import CoreLocation
import Foundation
import Observation
import SwiftUI

/// Screens pushed on the Home tab while booking and riding.
enum BookingRoute: Hashable {
    case pickup
    /// Drop a pin for the destination.
    case pin
    case options
    case finding(String)
    case trip(String)
    case noDrivers(String)
    case receipt(String)
    case lowRating(String, Int)
    case fareReview(String)
    case lostItem(String)
    case support(String, String)
}

/// Extras the rider can tick on the ride options sheet.
enum RideNote: String, CaseIterable, Identifiable {
    case quiet, bags, cool
    var id: String { rawValue }
    var title: String {
        switch self {
        case .quiet: "Quiet ride"
        case .bags: "Help with bags"
        case .cool: "Cool cabin"
        }
    }
    var systemImage: String {
        switch self {
        case .quiet: "speaker.slash"
        case .bags: "bag"
        case .cool: "thermometer.low"
        }
    }
}

/// One booking from "Where to?" to a matched driver. Lives for the whole Home tab.
@Observable
final class BookingModel {
    static let shared = BookingModel()

    var path: [BookingRoute] = []

    // Trip
    var pickup: Place?
    var pickupIsCurrentLocation = true
    var dropoff: Place?
    var stops: [Place] = []
    /// nil = as soon as possible.
    var scheduledAt: Date?

    // Fare
    var quote: Quote?
    var quotedAt: Date?
    var selectedProductId: String?
    var etaSeconds: [String: Int] = [:]
    var nearbyCars: [NearbyCar] = []
    var notes: Set<RideNote> = BookingModel.defaultNoteSet
    var defaultNotes: [RideNote] { Preferences.defaultNoteIds.compactMap(RideNote.init(rawValue:)) }
    static var defaultNoteSet: Set<RideNote> { Set(Preferences.defaultNoteIds.compactMap(RideNote.init(rawValue:))) }
    var cards: [SavedCard] = []
    /// "apple_pay" or "card"; both are charged through the saved Stripe card.
    var paymentChoice = Preferences.paymentChoice {
        didSet { Preferences.paymentChoice = paymentChoice }
    }

    var isQuoting = false
    var isRequesting = false
    var error: String?

    /// Search session token for Google Places billing (one per search sheet).
    var searchSession = UUID().uuidString

    var selectedOption: RideOption? {
        quote?.options.first { $0.productId == selectedProductId } ?? quote?.options.first
    }

    /// The option whose nearest car is closest.
    var fastestProductId: String? {
        guard let quote else { return nil }
        return quote.options.compactMap { o in etaSeconds[o.productId].map { (o.productId, $0) } }
            .min { $0.1 < $1.1 }?.0
    }

    func minutesAway(_ productId: String) -> Int? {
        etaSeconds[productId].map { max(1, Int((Double($0) / 60).rounded())) }
    }

    /// Seconds the fare stays held, counted from when the quote arrived.
    func heldRemaining(at now: Date = .now) -> Int {
        guard let quote, let quotedAt else { return 0 }
        let total = quote.expiresIn ?? 300
        return max(0, total - Int(now.timeIntervalSince(quotedAt)))
    }

    var heldTotal: Int { quote?.expiresIn ?? 300 }

    // MARK: Places

    func usePickupAtCurrentLocation() async {
        // With location off there's no "current location": the rider picks the spot on the map.
        guard LocationService.shared.isAuthorized else { return }
        let point = LocationService.shared.point
        pickupIsCurrentLocation = true
        if let place = try? await NovaAPI.reverse(point) {
            pickup = place
        } else {
            pickup = Place(placeId: nil, name: "Current location", address: nil, lat: point.lat, lng: point.lng)
        }
    }

    func ensurePickup() async {
        if pickup == nil { await usePickupAtCurrentLocation() }
    }

    /// Starts a ride to `place` from the current pickup.
    func book(to place: Place) async {
        dropoff = place
        Preferences.remember(place)
        quote = nil
        await ensurePickup()
        if pickup == nil {
            if !path.contains(.pickup) { path.append(.pickup) }
            return
        }
        if !path.contains(.options) { path.append(.options) }
    }

    func reset() {
        path = []
        dropoff = nil
        stops = []
        scheduledAt = nil
        quote = nil
        quotedAt = nil
        notes = BookingModel.defaultNoteSet
        error = nil
        pickup = nil
        pickupIsCurrentLocation = true
        searchSession = UUID().uuidString
        keepLookingUntil = nil
    }

    /// "Wait and tell me" after no driver was found: rebook on our own until this time.
    var keepLookingUntil: Date?

    /// Puts a ride's trip back into the booking (after the app restarted, for instance).
    func restore(from ride: Ride) async {
        if pickup == nil {
            pickup = Place(placeId: nil, name: ride.pickup.name ?? ride.pickupTitle, address: ride.pickup.address, lat: ride.pickup.lat, lng: ride.pickup.lng)
            pickupIsCurrentLocation = false
        }
        if dropoff == nil {
            dropoff = Place(placeId: nil, name: ride.dropoff.name ?? ride.dropoffTitle, address: ride.dropoff.address, lat: ride.dropoff.lat, lng: ride.dropoff.lng)
        }
        if selectedProductId == nil { selectedProductId = ride.productId }
        if quote == nil || heldRemaining() == 0 { await refreshQuote() }
    }

    /// Books the same trip again with `productId` (or the current choice). Returns the new ride.
    func rebook(productId: String? = nil) async -> Ride? {
        if let productId { selectedProductId = productId }
        if quote == nil || heldRemaining() == 0 { await refreshQuote() }
        return await request()
    }

    // MARK: Fare

    func refreshQuote() async {
        guard let pickup, let dropoff else { return }
        isQuoting = true
        error = nil
        defer { isQuoting = false }
        do {
            let q = try await NovaAPI.quote(pickup: pickup.point, dropoff: dropoff.point, stops: stops.map(\.point))
            quote = q
            quotedAt = .now
            if selectedProductId == nil || !q.options.contains(where: { $0.productId == selectedProductId }) {
                selectedProductId = q.options.first?.productId
            }
        } catch {
            self.error = error.localizedDescription
        }
        if let nearby = try? await NovaAPI.nearbyDrivers(pickup.point) {
            etaSeconds = nearby.etaSeconds ?? [:]
            nearbyCars = nearby.cars
        }
    }

    func loadCards() async {
        if let list = try? await NovaAPI.cards() { cards = list }
    }

    var paymentLabel: String {
        if paymentChoice == "apple_pay" { return "Apple Pay" }
        if let card = cards.first {
            return "\((card.brand ?? "Card").capitalized) •• \(card.last4 ?? "")"
        }
        return "Add a card"
    }

    var paysWithApplePay: Bool { paymentChoice == "apple_pay" }

    // MARK: Request

    /// Books the selected option. Returns the new ride, or nil with `error` set.
    func request() async -> Ride? {
        guard let pickup, let dropoff, let option = selectedOption else { return nil }
        if heldRemaining() == 0 { await refreshQuote() }
        guard let quote else { return nil }
        isRequesting = true
        error = nil
        defer { isRequesting = false }
        let body = NovaAPI.RideRequest(
            quoteId: quote.quoteId,
            productId: option.productId,
            paymentMethod: "card",
            pickupName: pickup.name,
            pickupAddress: pickup.address ?? pickup.name,
            dropoffName: dropoff.name,
            dropoffAddress: dropoff.address ?? dropoff.name,
            stopNames: stops.map(\.name),
            scheduledAt: scheduledAt,
            passenger: nil
        )
        do {
            let ride = try await NovaAPI.requestRide(body)
            if notes.contains(.quiet) { await setQuietRide(true) }
            return ride
        } catch let e as APIError where e.code == "quote_expired" {
            await refreshQuote()
            self.error = e.localizedDescription
        } catch {
            self.error = error.localizedDescription
        }
        return nil
    }

    private func setQuietRide(_ on: Bool) async {
        guard var s = try? await NovaAPI.settings(), s.quietRide != on else { return }
        s.quietRide = on
        _ = try? await NovaAPI.saveSettings(s)
    }

    /// Sends the "help with bags / cool cabin" notes to the driver once they accept.
    func sendNotes(to rideId: String) async {
        let asks = notes.filter { $0 != .quiet }.map { $0 == .bags ? "help with my bags" : "a cool cabin" }
        guard !asks.isEmpty else { return }
        let text = "Hi! Could I please have " + asks.sorted().joined(separator: " and ") + "? Thank you."
        _ = try? await NovaAPI.sendMessage(rideId, text: text)
    }
}

extension Place {
    /// "Ponsonby" from "12 Franklin Rd, Ponsonby, Auckland 1011".
    var suburb: String {
        let parts = (address ?? "").split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
        return parts.count > 1 ? parts[1] : (parts.first ?? name)
    }

    func distance(from p: CLLocationCoordinate2D) -> CLLocationDistance {
        CLLocation(latitude: lat, longitude: lng).distance(from: CLLocation(latitude: p.latitude, longitude: p.longitude))
    }
}

extension CLLocationDistance {
    /// "1.1 km" / "350 m".
    var distanceText: String {
        self < 1000 ? "\(Int((self / 10).rounded() * 10)) m" : String(format: "%.1f km", self / 1000)
    }
}
