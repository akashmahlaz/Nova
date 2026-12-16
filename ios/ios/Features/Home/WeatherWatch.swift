import CoreLocation
import Foundation
import Observation
import WeatherKit

/// Rain hint for the home chip and pickup sheet, from Apple Weather.
/// Needs the WeatherKit capability on the App ID; without it the chip simply stays hidden.
@Observable
final class WeatherWatch {
    static let shared = WeatherWatch()

    enum Hint: Equatable {
        case rainingNow
        case rainFrom(Date)
    }

    private(set) var hint: Hint?
    private(set) var legalURL: URL?
    private var lastFetch: Date?

    func refresh(at coordinate: CLLocationCoordinate2D) async {
        if let lastFetch, Date.now.timeIntervalSince(lastFetch) < 900 { return }
        lastFetch = .now
        let location = CLLocation(latitude: coordinate.latitude, longitude: coordinate.longitude)
        do {
            let (current, hourly) = try await WeatherService.shared.weather(for: location, including: .current, .hourly)
            if Self.isWet(current.condition) {
                hint = .rainingNow
            } else if let wet = hourly.forecast.first(where: {
                $0.date > .now && $0.date < .now.addingTimeInterval(8 * 3600) && $0.precipitation == .rain && $0.precipitationChance >= 0.5
            }) {
                hint = .rainFrom(wet.date)
            } else {
                hint = nil
            }
            legalURL = try? await WeatherService.shared.attribution.legalPageURL
        } catch {
            hint = nil
        }
    }

    var isRainingNow: Bool { hint == .rainingNow }

    private static func isWet(_ c: WeatherCondition) -> Bool {
        [.rain, .drizzle, .heavyRain, .isolatedThunderstorms, .scatteredThunderstorms, .strongStorms, .thunderstorms, .sunShowers, .freezingRain, .freezingDrizzle].contains(c)
    }
}
