import ActivityKit
import Foundation
import WidgetKit

/// Starts, updates and ends the ride's Live Activity from the live trip screen.
/// Updates run while Nova is open or recently in the background; the server can't push
/// Live Activity updates yet, so a closed app shows the last known minutes.
final class RideActivityController {
    static let shared = RideActivityController()

    private var activity: Activity<RideActivityAttributes>?
    private var lastState: RideActivityAttributes.ContentState?
    private var lastPush = Date.distantPast

    private init() {
        // Pick up an activity left from an earlier launch.
        activity = Activity<RideActivityAttributes>.activities.first
    }

    var isEnabled: Bool { Preferences.liveActivities && ActivityAuthorizationInfo().areActivitiesEnabled }

    /// Call once a second from the trip loop; it only talks to the system when something changed.
    func sync(with trip: TripModel) {
        guard let ride = trip.ride else { return }
        let phase: RideActivityAttributes.ContentState.Phase? = switch trip.phase {
        case .enRoute: .enRoute
        case .arrived: .arrived
        case .onTrip: .onTrip
        case .ended: .ended
        case .waiting, .driverCancelled: .finding
        case .cancelled, .noDrivers: nil
        }
        guard let phase else { end(); return }
        if phase == .finding && activity == nil { return }

        let state = RideActivityAttributes.ContentState(
            phase: phase,
            driverName: ride.driver?.firstName,
            minutes: trip.minutesAway,
            progress: trip.progress,
            car: ride.driver?.vehicle?.summary,
            plate: ride.driver?.vehicle?.plate,
            pin: ride.tripPin,
            placeName: phase == .onTrip ? ride.dropoffTitle : ride.pickupTitle)

        writeWidgetRide(ride.id, state)

        if phase == .ended { end(final: state); return }
        guard isEnabled else { end(); return }

        if activity == nil || activity?.attributes.rideId != ride.id {
            end()
            do {
                activity = try Activity.request(attributes: RideActivityAttributes(rideId: ride.id),
                                                content: .init(state: state, staleDate: .now.addingTimeInterval(600)),
                                                pushType: nil)
                lastState = state
                lastPush = .now
            } catch {
                activity = nil
            }
            return
        }

        // Minutes and progress change often; send at most every 5 seconds unless the phase changed.
        let phaseChanged = lastState?.phase != state.phase
        guard state != lastState, phaseChanged || Date.now.timeIntervalSince(lastPush) >= 5 else { return }
        lastState = state
        lastPush = .now
        let current = activity
        Task { await current?.update(.init(state: state, staleDate: .now.addingTimeInterval(600))) }
    }

    /// Ends the activity. With a final state it stays on the Lock Screen for a few minutes.
    func end(final state: RideActivityAttributes.ContentState? = nil) {
        if state == nil { clearWidgetRide() }
        guard let current = activity else { return }
        activity = nil
        lastState = nil
        Task {
            if let state {
                await current.end(.init(state: state, staleDate: nil), dismissalPolicy: .after(.now.addingTimeInterval(300)))
            } else {
                await current.end(nil, dismissalPolicy: .immediate)
            }
        }
        if state != nil { clearWidgetRide() }
    }

    // MARK: Lock Screen widget

    private var lastWidgetMinutes: Int?

    private func writeWidgetRide(_ rideId: String, _ s: RideActivityAttributes.ContentState) {
        guard s.phase != .ended, s.phase != .finding else { return }
        guard lastWidgetMinutes != s.minutes else { return }
        lastWidgetMinutes = s.minutes
        var snap = SharedStore.read() ?? WidgetSnapshot(updatedAt: .now)
        snap.liveRide = .init(rideId: rideId, driverName: s.driverName, minutes: s.minutes, plate: s.plate, pin: s.pin, updatedAt: .now)
        SharedStore.write(snap)
        WidgetCenter.shared.reloadTimelines(ofKind: NovaWidgetKind.lockScreen)
    }

    private func clearWidgetRide() {
        lastWidgetMinutes = nil
        guard var snap = SharedStore.read(), snap.liveRide != nil else { return }
        snap.liveRide = nil
        SharedStore.write(snap)
        WidgetCenter.shared.reloadTimelines(ofKind: NovaWidgetKind.lockScreen)
    }
}
