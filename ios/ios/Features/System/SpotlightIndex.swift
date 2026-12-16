import CoreSpotlight
import Foundation
import UniformTypeIdentifiers

/// Puts saved places, scheduled rides and receipts in Spotlight, so "airport tomorrow" finds the
/// scheduled ride. Each item's identifier is the `novarider://` link it opens.
enum SpotlightIndex {
    private static let placesDomain = "places"
    private static let ridesDomain = "rides"

    static func indexPlaces(_ places: [SavedPlace]) {
        let items = places.map { p -> CSSearchableItem in
            let a = CSSearchableItemAttributeSet(contentType: .content)
            let name = p.label ?? (p.kind == "home" ? "Home" : p.kind == "work" ? "Work" : p.address)
            a.title = "Nova to \(name)"
            a.contentDescription = p.address
            a.keywords = ["Nova", "ride", "taxi", name, p.kind]
            a.latitude = NSNumber(value: p.lat)
            a.longitude = NSNumber(value: p.lng)
            return CSSearchableItem(uniqueIdentifier: NovaLink.ride(to: p.id).absoluteString, domainIdentifier: placesDomain, attributeSet: a)
        }
        replace(domain: placesDomain, with: items)
    }

    static func indexRides(_ rides: [Ride]) {
        let items = rides.prefix(50).compactMap { r -> CSSearchableItem? in
            let a = CSSearchableItemAttributeSet(contentType: .content)
            let url: URL
            switch r.status {
            case .scheduled:
                guard let at = r.scheduledAt else { return nil }
                a.title = "Scheduled ride to \(r.dropoffTitle)"
                a.contentDescription = "Nova · \(at.formatted(date: .abbreviated, time: .shortened))"
                a.startDate = at
                url = NovaLink.home
            case .completed:
                let when = r.endedAt ?? r.createdAt ?? .now
                a.title = "Receipt · \(r.dropoffTitle)"
                a.contentDescription = "Nova · \(when.formatted(date: .abbreviated, time: .shortened)) · \(r.totalCents.dollars)"
                url = NovaLink.receipt(r.id)
            default:
                return nil
            }
            a.keywords = ["Nova", "ride", "receipt", r.dropoffTitle, r.pickupTitle]
            return CSSearchableItem(uniqueIdentifier: url.absoluteString + "#\(r.id)", domainIdentifier: ridesDomain, attributeSet: a)
        }
        replace(domain: ridesDomain, with: Array(items))
    }

    static func clear() {
        CSSearchableIndex.default().deleteAllSearchableItems { _ in }
    }

    private static func replace(domain: String, with items: [CSSearchableItem]) {
        let index = CSSearchableIndex.default()
        index.deleteSearchableItems(withDomainIdentifiers: [domain]) { _ in
            index.indexSearchableItems(items) { _ in }
        }
    }
}
