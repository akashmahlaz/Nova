import Foundation
import CoreLocation

nonisolated struct User: Codable, Equatable, Sendable {
    var id: String
    var phoneE164: String?
    var email: String?
    var firstName: String?
    var lastName: String?
    var role: String?
    var phoneVerifiedAt: String?
    var emailVerifiedAt: String?
    var createdAt: String?

    var displayName: String {
        [firstName, lastName].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " ")
    }
}

nonisolated struct Session: Codable, Equatable, Sendable {
    var accessToken: String
    var refreshToken: String
    var expiresIn: Int?
    var user: User?
}

nonisolated struct OtpSent: Codable, Sendable { var destinationHint: String?; var resendIn: Int? }
nonisolated struct OtpProof: Codable, Sendable { var otpProof: String }

nonisolated struct LatLng: Codable, Hashable, Sendable {
    var lat: Double
    var lng: Double
    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lng) }
    init(lat: Double, lng: Double) { self.lat = lat; self.lng = lng }
    init(_ c: CLLocationCoordinate2D) { lat = c.latitude; lng = c.longitude }
}

nonisolated struct Place: Codable, Hashable, Sendable, Identifiable {
    var id: String { placeId ?? "\(lat),\(lng)" }
    var placeId: String?
    var name: String
    var address: String?
    var lat: Double
    var lng: Double
    var point: LatLng { .init(lat: lat, lng: lng) }
}

nonisolated struct Suggestion: Codable, Hashable, Sendable, Identifiable {
    var id: String { placeId }
    var placeId: String
    var primaryText: String
    var secondaryText: String?
    var distanceMeters: Double?
}

nonisolated struct SavedPlace: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var kind: String        // home | work | other
    var label: String?
    var address: String
    var lat: Double
    var lng: Double
}

nonisolated struct NearbyCar: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var lat: Double
    var lng: Double
    var heading: Double?
    var products: [String]?
}

nonisolated struct NearbyDrivers: Codable, Sendable {
    var cars: [NearbyCar]
    var etaSeconds: [String: Int]?
}

nonisolated struct RideOption: Codable, Hashable, Sendable, Identifiable {
    var id: String { productId }
    var productId: String
    var name: String
    var seats: Int?
    var description: String?
    var fareCents: Int
}

nonisolated struct Quote: Codable, Sendable {
    var quoteId: String
    var expiresIn: Int?
    var serviceArea: String?
    var currency: String?
    var distanceMeters: Int?
    var durationSeconds: Int?
    var polyline: String?
    var surgeMultiplier: Double?
    var options: [RideOption]
}

nonisolated struct RideStop: Codable, Hashable, Sendable { var name: String?; var address: String?; var lat: Double; var lng: Double }

nonisolated struct Vehicle: Codable, Hashable, Sendable {
    var make: String?; var model: String?; var color: String?; var plate: String?
    var summary: String { [color, make, model].compactMap { $0 }.joined(separator: " ") }
}

nonisolated struct Driver: Codable, Hashable, Sendable {
    var firstName: String?
    var phone: String?
    var rating: Double?
    var vehicle: Vehicle?
    var location: LatLng?
}

nonisolated struct Passenger: Codable, Hashable, Sendable { var name: String; var phone: String; var onNova: Bool? }

nonisolated enum RideStatus: String, Codable, Sendable {
    case scheduled, requested, accepted, arriving, inProgress = "in_progress", completed, cancelled, noDrivers = "no_drivers"
    case unknown
    init(from decoder: Decoder) throws {
        let raw = try decoder.singleValueContainer().decode(String.self)
        self = RideStatus(rawValue: raw) ?? .unknown
    }
    var isLive: Bool { [.requested, .accepted, .arriving, .inProgress].contains(self) }
}

nonisolated struct Ride: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var status: RideStatus
    var productId: String?
    var productName: String?
    var currency: String?
    var fareCents: Int?
    var distanceMeters: Int?
    var durationSeconds: Int?
    var polyline: String?
    var trackUrl: String?
    var shareToken: String?
    var surgeMultiplier: Double?
    var pickup: RideStop
    var dropoff: RideStop
    var stops: [RideStop]?
    var paymentMethod: String?
    var passenger: Passenger?
    var driver: Driver?
    var tripPin: String?
    var scheduledAt: Date?
    var requestedAt: Date?
    var acceptedAt: Date?
    var arrivedAt: Date?
    var startedAt: Date?
    var endedAt: Date?
    var cancelReason: String?
    var createdAt: Date?
    var upfrontFareCents: Int?
    var fareBasis: String?
    var fareChangeReason: String?
    var waitFeeCents: Int?
    var cancelFeeCents: Int?
    var cancelFreeUntil: Date?
    var cancelFeePreviewCents: Int?
}

nonisolated struct ActiveRide: Codable, Sendable { var ride: Ride? }
nonisolated struct RideList: Codable, Sendable { var rides: [Ride] }

nonisolated struct ChatMessage: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var from: String   // rider | driver
    var text: String
    var sentAt: Date?
    var readAt: Date?
}

nonisolated struct RideRating: Codable, Sendable {
    var stars: Int
    var tags: [String]
    var comment: String?
    var tipCents: Int?
}

nonisolated struct AppConfig: Codable, Sendable {
    var supportPhone: String?
    var supportEmail: String?
    var privacyUrl: String?
    var termsUrl: String?
    var minRiderVersion: String?
}

nonisolated struct RiderSettings: Codable, Sendable {
    var wheelchairAccess: Bool
    var quietRide: Bool
    var tripLocationOnly: Bool
}

nonisolated struct EmergencyContact: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var name: String
    var phone: String
    var relationship: String?
}

nonisolated struct SavedCard: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var brand: String?
    var last4: String?
    var expMonth: Int?
    var expYear: Int?
}

nonisolated struct PaymentsConfig: Codable, Sendable { var enabled: Bool?; var publishableKey: String?; var currencies: [String]? }

nonisolated struct PaymentDue: Codable, Hashable, Sendable, Identifiable {
    var id: String { rideId }
    var rideId: String
    var amountCents: Int
    var currency: String?
    var failureCode: String?
    var dropoffName: String?
    var endedAt: Date?
}

nonisolated struct NovaNotification: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var kind: String?      // trip | offer | account
    var event: String?
    var title: String
    var body: String?
    var rideId: String?
    var shareToken: String?
    var readAt: Date?
    var createdAt: Date?
}

nonisolated struct NotificationPage: Codable, Sendable { var notifications: [NovaNotification]; var unread: Int? }

nonisolated struct SupportTicket: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var rideId: String?
    var category: String?
    var subject: String?
    var status: String?
    var updatedAt: Date?
}

nonisolated struct SupportMessage: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var senderRole: String
    var body: String?
    var mediaId: String?
    var createdAt: Date?
    var fromRider: Bool { senderRole == "rider" || senderRole == "user" }
}

extension Int {
    /// Formats cents as NZD, e.g. 1840 → "$18.40".
    var dollars: String {
        let sign = self < 0 ? "-" : ""
        let v = abs(self)
        return "\(sign)$\(v / 100).\(String(format: "%02d", v % 100))"
    }
}

extension Ride {
    var driverName: String { driver?.firstName ?? "Your driver" }
    var plate: String { driver?.vehicle?.plate ?? "" }
    /// "NVA 204": the plate split after its letters, as printed on the big Arrived plate.
    var plateSpaced: String {
        let p = plate
        guard let i = p.firstIndex(where: { $0.isNumber }), i != p.startIndex else { return p }
        return p[..<i] + " " + p[i...]
    }
    /// "White Toyota Corolla".
    var carDescription: String {
        guard let v = driver?.vehicle else { return "" }
        return [v.color?.capitalized, v.make, v.model].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " ")
    }
    var pickupCoordinate: CLLocationCoordinate2D { .init(latitude: pickup.lat, longitude: pickup.lng) }
    var dropoffCoordinate: CLLocationCoordinate2D { .init(latitude: dropoff.lat, longitude: dropoff.lng) }
    var pickupTitle: String { pickup.name ?? pickup.address ?? "Pickup" }
    var dropoffTitle: String { dropoff.name ?? dropoff.address ?? "Drop-off" }
    var totalCents: Int { (fareCents ?? 0) }
}

extension Date {
    /// "3:58 PM" in the rider's locale.
    var clock: String { formatted(date: .omitted, time: .shortened) }
}
