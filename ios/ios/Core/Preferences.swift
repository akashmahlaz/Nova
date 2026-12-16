import Foundation

/// Small local flags (not secrets).
enum Preferences {
    private static let d = UserDefaults.standard

    static var setupDone: Bool {
        get { d.bool(forKey: "setupDone") }
        set { d.set(newValue, forKey: "setupDone") }
    }
    static var paymentChoice: String {
        get { d.string(forKey: "paymentChoice") ?? "apple_pay" }
        set { d.set(newValue, forKey: "paymentChoice") }
    }
    static var recentPlaces: [Place] {
        get { (d.data(forKey: "recentPlaces")).flatMap { try? JSONDecoder().decode([Place].self, from: $0) } ?? [] }
        set { d.set(try? JSONEncoder().encode(Array(newValue.prefix(8))), forKey: "recentPlaces") }
    }
    static func remember(_ place: Place) {
        var list = recentPlaces.filter { $0.id != place.id && $0.name != place.name }
        list.insert(place, at: 0)
        recentPlaces = list
    }
    /// Ride check: we check in if the car stops for a long time on a trip.
    static var rideCheck: Bool {
        get { d.object(forKey: "rideCheck") as? Bool ?? true }
        set { d.set(newValue, forKey: "rideCheck") }
    }
    /// Offer to share every ride that starts after 9 PM.
    static var shareAfterNine: Bool {
        get { d.bool(forKey: "shareAfterNine") }
        set { d.set(newValue, forKey: "shareAfterNine") }
    }
    /// Ride notes ticked by default on every booking (Ride preferences).
    static var defaultNoteIds: [String] {
        get { d.stringArray(forKey: "defaultNoteIds") ?? [] }
        set { d.set(newValue, forKey: "defaultNoteIds") }
    }
    /// Account → Settings switches kept on this phone.
    static var liveActivities: Bool {
        get { d.object(forKey: "liveActivities") as? Bool ?? true }
        set { d.set(newValue, forKey: "liveActivities") }
    }
    static var arrivingAlerts: Bool {
        get { d.object(forKey: "arrivingAlerts") as? Bool ?? true }
        set { d.set(newValue, forKey: "arrivingAlerts") }
    }
    static var receiptAlerts: Bool {
        get { d.object(forKey: "receiptAlerts") as? Bool ?? true }
        set { d.set(newValue, forKey: "receiptAlerts") }
    }
    static var offerAlerts: Bool {
        get { d.bool(forKey: "offerAlerts") }
        set { d.set(newValue, forKey: "offerAlerts") }
    }
    static var faceIDForPayments: Bool {
        get { d.object(forKey: "faceIDForPayments") as? Bool ?? true }
        set { d.set(newValue, forKey: "faceIDForPayments") }
    }
    /// Tell emergency contacts if Ride check gets no answer.
    static var rideCheckAlertsContacts: Bool {
        get { d.object(forKey: "rideCheckAlertsContacts") as? Bool ?? true }
        set { d.set(newValue, forKey: "rideCheckAlertsContacts") }
    }
    /// Contact ids that get every ride after 9 PM.
    static var nightContactIds: [String] {
        get { d.stringArray(forKey: "nightContactIds") ?? [] }
        set { d.set(newValue, forKey: "nightContactIds") }
    }
    /// Contact ids last chosen on Share your trip.
    static var shareContactIds: [String] {
        get { d.stringArray(forKey: "shareContactIds") ?? [] }
        set { d.set(newValue, forKey: "shareContactIds") }
    }
    /// Set after the rider adds a passkey on this phone (the server has no list of passkeys).
    static var passkeyOnDevice: Bool {
        get { d.bool(forKey: "passkeyOnDevice") }
        set { d.set(newValue, forKey: "passkeyOnDevice") }
    }
}

/// Tips the rider sent from this phone, by ride id. The ride JSON doesn't carry the tip,
/// so the receipt shows it only when it was sent here.
enum TipMemory {
    private static let key = "tipsByRide"
    static func tip(for rideId: String) -> Int? {
        (UserDefaults.standard.dictionary(forKey: key) as? [String: Int])?[rideId]
    }
    static func remember(_ cents: Int, for rideId: String) {
        var all = (UserDefaults.standard.dictionary(forKey: key) as? [String: Int]) ?? [:]
        all[rideId] = cents
        if all.count > 200 { all = Dictionary(uniqueKeysWithValues: all.suffix(200).map { ($0.key, $0.value) }) }
        UserDefaults.standard.set(all, forKey: key)
    }
}

/// Company details printed on tax invoices. Nova still has to supply these.
enum NovaCompany {
    static let legalName: String? = nil
    static let gstNumber: String? = nil
    /// Shown under the busy-time choices once Nova supplies its wording.
    static let busyPricingNote: String? = nil
    /// Shown under a failed payment once Nova supplies its unpaid-fare policy.
    static let unpaidFareNote: String? = nil
}
