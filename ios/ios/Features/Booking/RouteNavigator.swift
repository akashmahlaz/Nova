import SwiftUI

/// How the after-ride screens (receipt, fare review, lost item, rating, support chat) move on.
/// On the Home tab they push onto the booking path; from Activity or Help they push onto
/// that tab's own stack, so the same screens work from every tab.
nonisolated struct RouteNavigator: Sendable {
    var push: @MainActor @Sendable (BookingRoute) -> Void
    var finish: @MainActor @Sendable () -> Void
}

private nonisolated struct RouteNavigatorKey: EnvironmentKey {
    static let defaultValue = RouteNavigator(
        push: { BookingModel.shared.path.append($0) },
        finish: { BookingModel.shared.reset() }
    )
}

extension EnvironmentValues {
    nonisolated var routeNav: RouteNavigator {
        get { self[RouteNavigatorKey.self] }
        set { self[RouteNavigatorKey.self] = newValue }
    }
}

/// The screen for a booking route, shared by every tab's navigation stack.
struct BookingDestination: View {
    var route: BookingRoute
    var body: some View {
        switch route {
        case .pickup: PickupView(target: .pickup)
        case .pin: PickupView(target: .dropoff)
        case .options: RideOptionsView()
        case .finding(let id): FindingView(rideId: id)
        case .trip(let id): TripHostView(rideId: id)
        case .noDrivers(let id): NoDriversView(rideId: id)
        case .receipt(let id): ReceiptView(rideId: id)
        case .lowRating(let id, let stars): LowRatingView(rideId: id, stars: stars)
        case .fareReview(let id): FareReviewView(rideId: id)
        case .lostItem(let id): LostItemView(rideId: id)
        case .support(let id, let title): SupportChatView(ticketId: id, title: title)
        }
    }
}
