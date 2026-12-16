import ActivityKit
import AppIntents
import CoreLocation
import Foundation

// Siri, Shortcuts, Spotlight and the Action button (canvas: Siri).
// Siri always reads the fare and waits for Request before booking.

// MARK: Saved places

nonisolated struct SavedPlaceEntity: AppEntity, Sendable {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Saved place")
    static let defaultQuery = SavedPlaceQuery()

    var id: String
    var name: String
    var address: String
    var kind: String
    var lat: Double
    var lng: Double

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)", subtitle: "\(address)",
                              image: .init(systemName: kind == "home" ? "house" : kind == "work" ? "briefcase" : "mappin"))
    }

    init(_ p: SavedPlace) {
        id = p.id
        kind = p.kind
        name = p.label ?? (p.kind == "home" ? "Home" : p.kind == "work" ? "Work" : p.address)
        address = p.address
        lat = p.lat
        lng = p.lng
    }
}

nonisolated struct SavedPlaceQuery: EntityStringQuery, Sendable {
    @MainActor func entities(for identifiers: [String]) async throws -> [SavedPlaceEntity] {
        try await all().filter { identifiers.contains($0.id) }
    }

    @MainActor func entities(matching string: String) async throws -> [SavedPlaceEntity] {
        let q = string.lowercased()
        return try await all().filter { $0.name.lowercased().contains(q) || $0.address.lowercased().contains(q) || $0.kind == q }
    }

    @MainActor func suggestedEntities() async throws -> [SavedPlaceEntity] { try await all() }

    @MainActor private func all() async throws -> [SavedPlaceEntity] {
        guard SessionStore.shared.isSignedIn else { return [] }
        let places = try await NovaAPI.savedPlaces()
        let order = ["home": 0, "work": 1]
        return places.sorted { (order[$0.kind] ?? 2) < (order[$1.kind] ?? 2) }.map(SavedPlaceEntity.init)
    }
}

// MARK: Request a ride

struct RequestRideIntent: AppIntent {
    static let title: LocalizedStringResource = "Get a Nova"
    static let description = IntentDescription("Books a Nova from where you are to a saved place, after you hear the fare and say Request.")
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication

    @Parameter(title: "To") var place: SavedPlaceEntity

    static var parameterSummary: some ParameterSummary { Summary("Get a Nova to \(\.$place)") }

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        guard SessionStore.shared.isSignedIn else {
            return .result(dialog: "Open Nova and sign in first.")
        }
        guard let pickupPoint = await IntentLocation.current() else {
            return .result(dialog: "Nova needs your location to set the pickup. Open Nova to turn it on.")
        }
        let dropoff = LatLng(lat: place.lat, lng: place.lng)
        let quote = try await NovaAPI.quote(pickup: pickupPoint, dropoff: dropoff)
        guard let option = quote.options.min(by: { $0.fareCents < $1.fareCents }) else {
            return .result(dialog: "No Nova rides are available here right now.")
        }
        let pickup = (try? await NovaAPI.reverse(pickupPoint))
            ?? Place(placeId: nil, name: "Current location", address: nil, lat: pickupPoint.lat, lng: pickupPoint.lng)
        let nearby = try? await NovaAPI.nearbyDrivers(pickupPoint)
        let pickupMinutes = (nearby?.etaSeconds?[option.productId] ?? nearby?.etaSeconds?.values.min()).map { max(1, Int((Double($0) / 60).rounded())) }
        let tripMinutes = (quote.durationSeconds ?? 0) / 60
        let arrive = Date.now.addingTimeInterval(TimeInterval(((pickupMinutes ?? 5) + tripMinutes) * 60))

        var line = "Nova to \(place.name), \(option.fareCents.dollars)."
        if let m = pickupMinutes { line += " Pickup in about \(m) min at \(pickup.name)" } else { line += " Pickup at \(pickup.name)" }
        line += ", there by \(arrive.formatted(date: .omitted, time: .shortened))"
        if case .rainFrom(let d) = WeatherWatch.shared.hint, arrive < d { line += ", before the rain" }
        line += ". Should I request it?"

        try await requestConfirmation(actionName: .request, dialog: IntentDialog(stringLiteral: line))

        let ride = try await NovaAPI.requestRide(.init(
            quoteId: quote.quoteId, productId: option.productId, paymentMethod: "card",
            pickupName: pickup.name, pickupAddress: pickup.address ?? pickup.name,
            dropoffName: place.name, dropoffAddress: place.address))
        BookingModel.shared.path = [.finding(ride.id)]
        return .result(dialog: "Requested. Nova will show your driver once you're matched.")
    }
}

// MARK: Questions

nonisolated struct WhereIsMyDriverIntent: AppIntent {
    static let title: LocalizedStringResource = "Where's my Nova driver?"
    static let description = IntentDescription("Tells you how far away your driver is, with their car and plate.")

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        guard SessionStore.shared.isSignedIn, let ride = try await NovaAPI.activeRide(), ride.status.isLive else {
            return .result(dialog: "You don't have a Nova ride right now.")
        }
        guard let driver = ride.driver else { return .result(dialog: "Nova is still finding your driver.") }
        let name = driver.firstName ?? "Your driver"
        let car = [driver.vehicle?.summary, driver.vehicle?.plate].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: ", ")
        let state = Activity<RideActivityAttributes>.activities.first { $0.attributes.rideId == ride.id }?.content.state
        switch ride.status {
        case .inProgress:
            let m = state.map { " about \($0.minutes) min from \(ride.dropoffTitle)" } ?? " on the way to \(ride.dropoffTitle)"
            return .result(dialog: "You're\(m).")
        case .arriving:
            return .result(dialog: "\(name) is at your pickup\(car.isEmpty ? "" : " in a \(car)").")
        default:
            let m = state.map { " \($0.minutes) min away" } ?? " on the way"
            return .result(dialog: "\(name) is\(m)\(car.isEmpty ? "" : " in a \(car)").")
        }
    }
}

nonisolated struct LastRideCostIntent: AppIntent {
    static let title: LocalizedStringResource = "How much was my last Nova?"
    static let description = IntentDescription("Tells you the fare for your last completed ride.")

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        guard SessionStore.shared.isSignedIn,
              let ride = try await NovaAPI.rides(limit: 10).first(where: { $0.status == .completed }) else {
            return .result(dialog: "You haven't finished a Nova ride yet.")
        }
        let when = (ride.endedAt ?? ride.createdAt).map { " on \($0.formatted(.dateTime.weekday(.wide).day().month(.wide)))" } ?? ""
        return .result(dialog: "Your last ride, to \(ride.dropoffTitle)\(when), was \(ride.totalCents.dollars).")
    }
}

nonisolated struct ShareTripIntent: AppIntent {
    static let title: LocalizedStringResource = "Share my Nova trip"
    static let description = IntentDescription("Opens your live trip so you can send its link.")
    static let openAppWhenRun = true

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog {
        guard SessionStore.shared.isSignedIn, let ride = try await NovaAPI.activeRide(), ride.status.isLive else {
            return .result(dialog: "You don't have a Nova ride to share right now.")
        }
        BookingModel.shared.path = [.trip(ride.id)]
        DeepLinkRouter.shared.pendingTrip = (ride.id, .share)
        return .result(dialog: "Here's your trip. Pick who to send it to.")
    }
}

// MARK: Phrases

nonisolated struct NovaShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: RequestRideIntent(), phrases: [
            "Get a \(.applicationName) to \(\.$place)",
            "Get me a \(.applicationName) to \(\.$place)",
            "Book my usual \(.applicationName) to \(\.$place)",
            "Ride to \(\.$place) with \(.applicationName)",
        ], shortTitle: "Get a Nova", systemImageName: "car")
        AppShortcut(intent: WhereIsMyDriverIntent(), phrases: [
            "Where's my \(.applicationName) driver",
            "Where's my \(.applicationName)",
        ], shortTitle: "Where's my driver", systemImageName: "location")
        AppShortcut(intent: LastRideCostIntent(), phrases: [
            "How much was my last \(.applicationName)",
            "How much was my last \(.applicationName) ride",
        ], shortTitle: "Last fare", systemImageName: "receipt")
        AppShortcut(intent: ShareTripIntent(), phrases: [
            "Share my \(.applicationName) trip",
        ], shortTitle: "Share trip", systemImageName: "square.and.arrow.up")
    }
}

// MARK: Helpers

/// One fix for Siri, which can run before Nova's map has a location.
nonisolated enum IntentLocation {
    @MainActor static func current() async -> LatLng? {
        let service = LocationService.shared
        guard service.isAuthorized else { return nil }
        service.start()
        for _ in 0..<20 where service.location == nil { try? await Task.sleep(for: .milliseconds(250)) }
        return service.location.map { LatLng($0.coordinate) }
    }
}
