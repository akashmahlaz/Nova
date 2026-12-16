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
}
