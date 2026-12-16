import Foundation

/// What the Home Screen, Lock Screen and Control Center widgets show. The app writes it to the
/// shared App Group whenever Home loads; widgets only read it, so they never need the rider's token.
nonisolated struct WidgetSnapshot: Codable, Sendable {
    nonisolated struct Trip: Codable, Sendable {
        var name: String        // "Home"
        var area: String?       // "Ponsonby"
        var minutes: Int?
        var fareCents: Int?
    }

    nonisolated struct LiveRide: Codable, Sendable {
        var rideId: String
        var driverName: String?
        var minutes: Int
        var plate: String?
        var pin: String?
        var updatedAt: Date
    }

    var home: Trip?
    var work: Trip?
    /// Minutes for the nearest Nova car.
    var nearestCarMinutes: Int?
    /// "Rain from 5 PM"
    var weatherNote: String?
    var liveRide: LiveRide?
    var updatedAt: Date

    static let placeholder = WidgetSnapshot(
        home: Trip(name: "Home", area: "Ponsonby", minutes: 14, fareCents: 2100),
        work: Trip(name: "Work", area: "Britomart", minutes: 6, fareCents: 1200),
        nearestCarMinutes: 3, weatherNote: nil, liveRide: nil, updatedAt: .now)

    /// Numbers older than this are hidden rather than shown wrong.
    var isFresh: Bool { Date.now.timeIntervalSince(updatedAt) < 3600 }
}

/// App Group storage shared by the app and its extensions.
nonisolated enum SharedStore {
    /// Add this App Group to both the app and the NovaWidgets targets.
    static let appGroup = "group.nz.co.novataxis.rider"
    private static let key = "widgetSnapshot"

    static var defaults: UserDefaults { UserDefaults(suiteName: appGroup) ?? .standard }

    static func read() -> WidgetSnapshot? {
        guard let data = defaults.data(forKey: key) else { return nil }
        return try? JSONDecoder().decode(WidgetSnapshot.self, from: data)
    }

    static func write(_ snapshot: WidgetSnapshot) {
        guard let data = try? JSONEncoder().encode(snapshot) else { return }
        defaults.set(data, forKey: key)
    }
}

/// Links widgets, controls, Spotlight and Live Activities open in the app (scheme `novarider`).
nonisolated enum NovaLink {
    static let scheme = "novarider"

    /// Opens Ride options with a saved place filled in ("home", "work" or a place id).
    static func ride(to place: String) -> URL { URL(string: "\(scheme)://ride?to=\(place)")! }
    static func trip(_ rideId: String) -> URL { URL(string: "\(scheme)://trip?id=\(rideId)")! }
    static func chat(_ rideId: String) -> URL { URL(string: "\(scheme)://chat?id=\(rideId)")! }
    static func share(_ rideId: String) -> URL { URL(string: "\(scheme)://share?id=\(rideId)")! }
    static func receipt(_ rideId: String) -> URL { URL(string: "\(scheme)://receipt?id=\(rideId)")! }
    static let home = URL(string: "\(scheme)://home")!
}

extension WidgetSnapshot {
    init(updatedAt: Date) {
        self.init(home: nil, work: nil, nearestCarMinutes: nil, weatherNote: nil, liveRide: nil, updatedAt: updatedAt)
    }
}

/// Widget kinds, so the app can reload just the one that changed.
nonisolated enum NovaWidgetKind {
    static let rideHome = "NovaRideHome"
    static let lockScreen = "NovaLockScreen"
    static let control = "nz.co.novataxis.rider.ride-home"
}
