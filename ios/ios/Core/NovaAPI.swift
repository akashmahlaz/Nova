import Foundation

/// Typed calls to the Nova server. Shapes mirror the Android client (NovaApi.kt).
enum NovaAPI {
    private static var api: APIClient { .shared }

    // MARK: Auth

    enum OtpPurpose: String, Encodable { case signup, login }

    static func sendOtp(phone: String, purpose: OtpPurpose) async throws -> OtpSent {
        struct B: Encodable { var channel = "phone"; var destination: String; var purpose: String }
        return try await api.send("POST", "/v1/auth/otp/send", body: B(destination: phone, purpose: purpose.rawValue), auth: false)
    }

    enum VerifyResult { case proof(String), signedIn(Session) }

    static func verifyOtp(phone: String, code: String, purpose: OtpPurpose) async throws -> VerifyResult {
        struct B: Encodable { var channel = "phone"; var destination: String; var purpose: String; var code: String }
        let body = B(destination: phone, purpose: purpose.rawValue, code: code)
        switch purpose {
        case .signup:
            let p: OtpProof = try await api.send("POST", "/v1/auth/otp/verify", body: body, auth: false)
            return .proof(p.otpProof)
        case .login:
            let s: Session = try await api.send("POST", "/v1/auth/otp/verify", body: body, auth: false)
            return .signedIn(s)
        }
    }

    static func sendEmailOtp(email: String) async throws -> OtpSent {
        struct B: Encodable { var channel = "email"; var destination: String; var purpose = "signup" }
        return try await api.send("POST", "/v1/auth/otp/send", body: B(destination: email), auth: false)
    }

    static func verifyEmailOtp(email: String, code: String) async throws -> String {
        struct B: Encodable { var channel = "email"; var destination: String; var purpose = "signup"; var code: String }
        let p: OtpProof = try await api.send("POST", "/v1/auth/otp/verify", body: B(destination: email, code: code), auth: false)
        return p.otpProof
    }

    static func verifyContact(proof: String) async throws -> User {
        struct B: Encodable { var otpProof: String }
        return try await api.send("POST", "/v1/me/verify-contact", body: B(otpProof: proof))
    }

    static func signup(firstName: String, lastName: String, phone: String, phoneProof: String) async throws -> Session {
        struct B: Encodable { var firstName: String; var lastName: String; var phone: String; var phoneProof: String }
        return try await api.send("POST", "/v1/auth/signup", body: B(firstName: firstName, lastName: lastName, phone: phone, phoneProof: phoneProof), auth: false)
    }

    static func logout() async {
        struct B: Encodable { var refreshToken: String }
        if let token = SessionStore.shared.refreshToken {
            try? await api.send("POST", "/v1/auth/logout", body: B(refreshToken: token))
        }
    }

    // Passkeys (WebAuthn). The server returns standard publicKey options.
    struct PasskeyLoginOptions: Decodable { var options: PasskeyOptions; var stateToken: String }
    struct PasskeyOptions: Decodable { var publicKey: PublicKeyOptions }
    struct PublicKeyOptions: Decodable {
        var challenge: String
        var rpId: String?
        var rp: RP?
        var user: PKUser?
        struct RP: Decodable { var id: String?; var name: String? }
        struct PKUser: Decodable { var id: String; var name: String; var displayName: String? }
    }

    static func passkeyLoginOptions() async throws -> PasskeyLoginOptions {
        try await api.send("POST", "/v1/auth/passkey/login/options", body: Empty(), auth: false)
    }

    static func passkeyLoginVerify(credential: [String: Any], stateToken: String) async throws -> Session {
        let json = try JSONSerialization.data(withJSONObject: ["credential": credential, "state_token": stateToken])
        return try await api.sendJSON("POST", "/v1/auth/passkey/login/verify", json: json, auth: false)
    }

    static func passkeyRegisterOptions() async throws -> PasskeyOptions {
        try await api.send("POST", "/v1/auth/passkey/register/options", body: Empty())
    }

    static func passkeyRegisterVerify(credential: [String: Any]) async throws {
        let json = try JSONSerialization.data(withJSONObject: ["credential": credential])
        _ = try await api.sendJSON("POST", "/v1/auth/passkey/register/verify", json: json, as: Empty.self)
    }

    // MARK: Me

    static func me() async throws -> User { try await api.send("GET", "/v1/me") }

    static func updateMe(firstName: String, lastName: String) async throws -> User {
        struct B: Encodable { var firstName: String; var lastName: String }
        return try await api.send("PATCH", "/v1/me", body: B(firstName: firstName, lastName: lastName))
    }

    static func settings() async throws -> RiderSettings { try await api.send("GET", "/v1/me/settings") }
    static func saveSettings(_ s: RiderSettings) async throws -> RiderSettings { try await api.send("PUT", "/v1/me/settings", body: s) }

    struct DeleteResult: Decodable { var deleteAfter: String? }
    static func requestDeletion() async throws -> DeleteResult { try await api.send("POST", "/v1/me/delete", body: Empty()) }

    static func config() async throws -> AppConfig { try await api.send("GET", "/v1/config", auth: false) }

    static func registerPush(token: String) async throws {
        struct B: Encodable { var token: String; var kind = "rider" }
        try await api.send("POST", "/v1/push/token", body: B(token: token))
    }

    // MARK: Places

    static func savedPlaces() async throws -> [SavedPlace] { try await api.send("GET", "/v1/places") }

    static func addPlace(kind: String, label: String?, address: String, at p: LatLng) async throws -> SavedPlace {
        struct B: Encodable { var kind: String; var label: String?; var address: String; var lat: Double; var lng: Double }
        return try await api.send("POST", "/v1/places", body: B(kind: kind, label: label, address: address, lat: p.lat, lng: p.lng))
    }

    static func deletePlace(_ id: String) async throws { try await api.send("DELETE", "/v1/places/\(id)") }

    static func updatePlace(_ id: String, label: String, address: String, at p: LatLng) async throws -> SavedPlace {
        struct B: Encodable { var label: String; var address: String; var lat: Double; var lng: Double }
        return try await api.send("PATCH", "/v1/places/\(id)", body: B(label: label, address: address, lat: p.lat, lng: p.lng))
    }

    /// Everything Nova holds about the rider, as JSON (Settings → Download my data).
    static func exportData() async throws -> Data { try await api.data("GET", "/v1/me/export") }

    // MARK: Media (profile photo)

    nonisolated struct MediaUpload: Decodable, Sendable { var mediaId: String; var uploadUrl: String }
    nonisolated struct MediaItem: Decodable, Sendable { var id: String; var category: String; var status: String; var viewUrl: String }

    /// Uploads a JPEG profile photo straight to storage, then confirms it with the server.
    static func uploadAvatar(_ jpeg: Data) async throws -> MediaItem {
        struct B: Encodable { var category = "avatar"; var contentType = "image/jpeg"; var fileName = "avatar.jpg" }
        let up: MediaUpload = try await api.send("POST", "/v1/media/presign-upload", body: B())
        guard let url = URL(string: up.uploadUrl) else { throw APIError(code: "upload_failed", status: 0) }
        var req = URLRequest(url: url)
        req.httpMethod = "PUT"
        req.setValue("image/jpeg", forHTTPHeaderField: "Content-Type")
        let (_, resp) = try await URLSession.shared.upload(for: req, from: jpeg)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw APIError(code: "upload_failed", status: (resp as? HTTPURLResponse)?.statusCode ?? 0)
        }
        return try await api.send("POST", "/v1/media/\(up.mediaId)/confirm", body: Empty())
    }

    /// The newest profile photo, if any.
    static func avatar() async throws -> MediaItem? {
        let items: [MediaItem] = try await api.send("GET", "/v1/media/mine")
        return items.first { $0.category == "avatar" && $0.status != "rejected" }
    }

    // MARK: Geo

    struct Suggestions: Decodable { var suggestions: [Suggestion] }

    static func autocomplete(_ input: String, session: String, near: LatLng?) async throws -> [Suggestion] {
        struct B: Encodable { var input: String; var sessionToken: String; var near: LatLng? }
        let r: Suggestions = try await api.send("POST", "/v1/geo/autocomplete", body: B(input: input, sessionToken: session, near: near))
        return r.suggestions
    }

    static func place(_ placeId: String, session: String) async throws -> Place {
        try await api.send("GET", "/v1/geo/places/\(placeId.urlPath)?session_token=\(session)")
    }

    static func reverse(_ p: LatLng) async throws -> Place {
        try await api.send("GET", "/v1/geo/reverse?lat=\(p.lat)&lng=\(p.lng)")
    }

    struct NearbyPlaces: Decodable { var places: [Place] }
    static func nearby(_ p: LatLng) async throws -> [Place] {
        let r: NearbyPlaces = try await api.send("GET", "/v1/geo/nearby?lat=\(p.lat)&lng=\(p.lng)")
        return r.places
    }

    static func nearbyDrivers(_ p: LatLng) async throws -> NearbyDrivers {
        try await api.send("GET", "/v1/drivers/nearby?lat=\(p.lat)&lng=\(p.lng)")
    }

    // MARK: Rides

    struct QuoteStop: Encodable { var lat: Double; var lng: Double }

    static func quote(pickup: LatLng, dropoff: LatLng, stops: [LatLng] = []) async throws -> Quote {
        struct B: Encodable { var pickup: LatLng; var dropoff: LatLng; var stops: [LatLng] }
        return try await api.send("POST", "/v1/rides/quote", body: B(pickup: pickup, dropoff: dropoff, stops: stops))
    }

    struct RideRequest: Encodable {
        var quoteId: String
        var productId: String
        var paymentMethod: String
        var pickupName: String
        var pickupAddress: String
        var dropoffName: String
        var dropoffAddress: String
        var stopNames: [String] = []
        var scheduledAt: Date?
        var passenger: Passenger?
    }

    static func requestRide(_ r: RideRequest) async throws -> Ride { try await api.send("POST", "/v1/rides", body: r) }
    static func ride(_ id: String) async throws -> Ride { try await api.send("GET", "/v1/rides/\(id)") }
    static func activeRide() async throws -> Ride? { (try await api.send("GET", "/v1/rides/active", as: ActiveRide.self)).ride }

    static func rides(limit: Int = 30, before: String? = nil) async throws -> [Ride] {
        var path = "/v1/rides?limit=\(limit)"
        if let before { path += "&before=\(before.urlQuery)" }
        return (try await api.send("GET", path, as: RideList.self)).rides
    }

    static func cancel(_ id: String, reason: String?) async throws -> Ride {
        struct B: Encodable { var reason: String? }
        return try await api.send("POST", "/v1/rides/\(id)/cancel", body: B(reason: reason))
    }

    static func messages(_ rideId: String) async throws -> [ChatMessage] { try await api.send("GET", "/v1/rides/\(rideId)/messages") }

    static func sendMessage(_ rideId: String, text: String) async throws -> ChatMessage {
        struct B: Encodable { var text: String }
        return try await api.send("POST", "/v1/rides/\(rideId)/messages", body: B(text: text))
    }

    static func rate(_ rideId: String, _ rating: RideRating) async throws { try await api.send("POST", "/v1/rides/\(rideId)/rating", body: rating) }

    struct LostItemTicket: Decodable { var ticketId: String }
    static func reportLostItem(_ rideId: String, kind: String, description: String) async throws -> LostItemTicket {
        struct B: Encodable { var itemKind: String; var description: String }
        return try await api.send("POST", "/v1/rides/\(rideId)/lost-item", body: B(itemKind: kind, description: description))
    }

    // MARK: Safety

    struct SOS: Decodable { var id: String }
    static func sos(rideId: String?, at p: LatLng) async throws -> SOS {
        struct B: Encodable { var rideId: String?; var lat: Double; var lng: Double }
        return try await api.send("POST", "/v1/safety/sos", body: B(rideId: rideId, lat: p.lat, lng: p.lng))
    }
    static func markSafe(_ sosId: String) async throws { try await api.send("POST", "/v1/safety/sos/\(sosId)/safe", body: Empty()) }

    static func emergencyContacts() async throws -> [EmergencyContact] { try await api.send("GET", "/v1/emergency-contacts") }
    static func addEmergencyContact(name: String, phone: String, relationship: String?) async throws -> EmergencyContact {
        struct B: Encodable { var name: String; var phone: String; var relationship: String? }
        return try await api.send("POST", "/v1/emergency-contacts", body: B(name: name, phone: phone, relationship: relationship))
    }
    static func deleteEmergencyContact(_ id: String) async throws { try await api.send("DELETE", "/v1/emergency-contacts/\(id)") }

    // MARK: Payments

    static func paymentsConfig() async throws -> PaymentsConfig { try await api.send("GET", "/v1/payments/config") }

    struct Methods: Decodable {
        var methods: [SavedCard]
        init(from decoder: Decoder) throws {
            if let list = try? decoder.singleValueContainer().decode([SavedCard].self) { methods = list; return }
            struct W: Decodable { var methods: [SavedCard] }
            methods = try W(from: decoder).methods
        }
    }
    static func cards() async throws -> [SavedCard] { (try await api.send("GET", "/v1/payments/methods", as: Methods.self)).methods }
    static func deleteCard(_ id: String) async throws { try await api.send("DELETE", "/v1/payments/methods/\(id)") }

    struct Dues: Decodable { var due: [PaymentDue] }
    static func paymentsDue() async throws -> [PaymentDue] { (try await api.send("GET", "/v1/payments/due", as: Dues.self)).due }

    // MARK: Notifications, support, promos

    static func notifications() async throws -> NotificationPage { try await api.send("GET", "/v1/notifications") }
    static func readAllNotifications() async throws { try await api.send("POST", "/v1/notifications/read-all", body: Empty()) }

    static func tickets() async throws -> [SupportTicket] { try await api.send("GET", "/v1/support/tickets") }
    static func createTicket(rideId: String?, category: String, subject: String, message: String?) async throws -> SupportTicket {
        struct B: Encodable { var rideId: String?; var category: String; var subject: String; var message: String? }
        return try await api.send("POST", "/v1/support/tickets", body: B(rideId: rideId, category: category, subject: subject, message: message))
    }
    static func ticketMessages(_ id: String) async throws -> [SupportMessage] { try await api.send("GET", "/v1/support/tickets/\(id)/messages") }
    static func sendTicketMessage(_ id: String, body: String) async throws -> SupportMessage {
        struct B: Encodable { var body: String }
        return try await api.send("POST", "/v1/support/tickets/\(id)/messages", body: B(body: body))
    }

    struct PromoResult: Decodable { var code: String; var title: String; var discountCents: Int; var currency: String }
    static func redeemPromo(_ code: String) async throws -> PromoResult {
        struct B: Encodable { var code: String }
        return try await api.send("POST", "/v1/promos/redeem", body: B(code: code))
    }
}

extension String {
    var urlPath: String { addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? self }
    var urlQuery: String { addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? self }
}
