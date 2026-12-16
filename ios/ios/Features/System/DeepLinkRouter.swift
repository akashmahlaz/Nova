import CoreSpotlight
import Foundation
import Observation

/// Opens `novarider://` links from widgets, controls, Live Activities, Siri and Spotlight.
@Observable
final class DeepLinkRouter {
    static let shared = DeepLinkRouter()

    enum TripAction: Equatable { case chat, share }

    /// A chat or share sheet to open once the trip screen for this ride is on screen.
    var pendingTrip: (rideId: String, action: TripAction)?

    func handle(_ url: URL, app: AppModel) async {
        guard url.scheme == NovaLink.scheme, app.phase == .main else { return }
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let value: (String) -> String? = { name in items.first { $0.name == name }?.value }
        let booking = BookingModel.shared

        switch url.host() {
        case "ride":
            app.tab = .home
            guard let target = value("to") else { return }
            await rideTo(target)
        case "trip", "chat", "share":
            guard let id = value("id") else { return }
            app.tab = .home
            if !booking.path.contains(.trip(id)) { booking.path = [.trip(id)] }
            if url.host() == "chat" { pendingTrip = (id, .chat) }
            if url.host() == "share" { pendingTrip = (id, .share) }
        case "receipt":
            guard let id = value("id") else { return }
            app.tab = .home
            booking.path = [.receipt(id)]
        default:
            app.tab = .home
        }
    }

    /// Books from the current location to a saved place ("home", "work" or a saved place id).
    func rideTo(_ target: String) async {
        let booking = BookingModel.shared
        guard booking.path.isEmpty || !(booking.path.contains { if case .trip = $0 { true } else { false } }) else { return }
        guard let places = try? await NovaAPI.savedPlaces(),
              let place = places.first(where: { $0.kind == target || $0.id == target }) else { return }
        booking.reset()
        let name = place.label ?? (place.kind == "home" ? "Home" : place.kind == "work" ? "Work" : place.address)
        await booking.book(to: Place(placeId: nil, name: name, address: place.address, lat: place.lat, lng: place.lng))
    }

    /// Spotlight results carry a `novarider://` link as their identifier.
    func handle(_ activity: NSUserActivity, app: AppModel) async {
        if activity.activityType == CSSearchableItemActionType,
           let id = activity.userInfo?[CSSearchableItemActivityIdentifier] as? String,
           let url = URL(string: id) {
            await handle(url, app: app)
        } else if let url = activity.webpageURL {
            await handle(url, app: app)
        }
    }
}
