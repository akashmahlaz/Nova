import CoreLocation
import Foundation
import WidgetKit

/// Refreshes what the widgets show: minutes and a fare estimate to Home and Work, the nearest car,
/// and rain. Runs when Home loads; widgets read the result from the App Group.
enum WidgetSync {
    private static var lastRun = Date.distantPast

    static func refresh(places: [SavedPlace], minutes: [String: Int], from point: LatLng) async {
        guard Date.now.timeIntervalSince(lastRun) > 120 else { return }
        lastRun = .now

        var snap = SharedStore.read() ?? WidgetSnapshot(updatedAt: .now)
        snap.home = await trip(places.first { $0.kind == "home" }, name: "Home", minutes: minutes, from: point)
        snap.work = await trip(places.first { $0.kind == "work" }, name: "Work", minutes: minutes, from: point)
        if let near = try? await NovaAPI.nearbyDrivers(point), let best = near.etaSeconds?.values.min() {
            snap.nearestCarMinutes = max(1, Int((Double(best) / 60).rounded()))
        } else {
            snap.nearestCarMinutes = nil
        }
        snap.weatherNote = switch WeatherWatch.shared.hint {
        case .rainingNow: "Raining now"
        case .rainFrom(let d): "Rain from \(d.formatted(.dateTime.hour()))"
        case nil: nil
        }
        snap.updatedAt = .now
        SharedStore.write(snap)
        WidgetCenter.shared.reloadAllTimelines()
        SpotlightIndex.indexPlaces(places)
    }

    private static func trip(_ place: SavedPlace?, name: String, minutes: [String: Int], from point: LatLng) async -> WidgetSnapshot.Trip? {
        guard let place else { return nil }
        let area = Place(placeId: nil, name: place.label ?? name, address: place.address, lat: place.lat, lng: place.lng).suburb
        let fare = (try? await NovaAPI.quote(pickup: point, dropoff: LatLng(lat: place.lat, lng: place.lng)))?.options.map(\.fareCents).min()
        return .init(name: name, area: area, minutes: minutes[place.id], fareCents: fare)
    }

    /// Clears everything when the rider signs out.
    static func clear() {
        SharedStore.write(WidgetSnapshot(updatedAt: .distantPast))
        WidgetCenter.shared.reloadAllTimelines()
    }
}
