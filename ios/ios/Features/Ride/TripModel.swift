import CoreLocation
import Foundation
import MapKit
import Observation
import UserNotifications

/// State for one live ride: the ride itself, where the driver is, and how far along things are.
/// Updates come from the live socket the moment they happen, with an HTTP poll as a fallback.
@Observable
final class TripModel {
    enum Phase: Equatable { case waiting, enRoute, arrived, onTrip, ended, cancelled, noDrivers, driverCancelled }

    let rideId: String
    private(set) var ride: Ride?
    private(set) var loadError: String?
    /// Seconds until the driver reaches the next point (pickup, then drop-off).
    private(set) var etaSeconds: Int?
    private(set) var remainingMeters: Int?
    private(set) var driverCoordinate: CLLocationCoordinate2D?
    private(set) var driverHeading: Double = 0
    /// Last time fresh news about the ride arrived (server reply or driver position).
    private(set) var updatedAt: Date?
    /// The driver who last had this ride. When the ride goes back to `requested`, they cancelled
    /// and the server is already finding someone else.
    private(set) var previousDriverName: String?
    /// Driver messages that arrived while the chat was closed.
    var unread = 0
    var chatOpen = false { didSet { if chatOpen { unread = 0 } } }

    private var legStartMeters: Int?
    private var legPhase: Phase?
    private var lastMoveAt = Date.now
    private var lastMovePoint: CLLocationCoordinate2D?
    private var rideCheckSent = false
    private var seenMessages = 0
    private var lastETAEstimate = Date.distantPast
    private let socket = LiveSocket.shared

    init(rideId: String) { self.rideId = rideId }

    var phase: Phase {
        switch ride?.status {
        case .accepted: return ride?.arrivedAt != nil ? .arrived : .enRoute
        case .arriving: return .arrived
        case .inProgress: return .onTrip
        case .completed: return .ended
        case .cancelled: return .cancelled
        case .noDrivers: return .noDrivers
        case .requested: return previousDriverName != nil ? .driverCancelled : .waiting
        default: return .waiting
        }
    }

    /// Clock time the driver should reach the next point.
    var arrivalTime: Date? { etaSeconds.map { Date.now.addingTimeInterval(TimeInterval($0)) } }

    var minutesAway: Int { max(1, Int((Double(etaSeconds ?? 60) / 60).rounded())) }

    /// 0…1 along the current leg (driver to pickup, or pickup to drop-off).
    var progress: Double {
        guard let start = legStartMeters, start > 0, let left = remainingMeters else {
            return phase == .arrived ? 1 : 0.05
        }
        return min(1, max(0.05, 1 - Double(left) / Double(start)))
    }

    /// Free waiting at pickup counts down from the driver's arrival (2 min, the server default).
    static let freeWaitSeconds = 120
    func freeWaitLeft(at now: Date) -> Int {
        guard let arrived = ride?.arrivedAt else { return Self.freeWaitSeconds }
        return max(0, Self.freeWaitSeconds - Int(now.timeIntervalSince(arrived)))
    }

    // MARK: Updates

    /// Runs for as long as the ride screen is on screen.
    func run() async {
        socket.connect()
        await reload()
        var tick = 0
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(1))
            tick += 1
            applySocket()
            RideActivityController.shared.sync(with: self)
            if tick % (socket.isConnected ? 15 : 5) == 0 { await reload() }
            if tick % 30 == 0 { await estimateETAIfNeeded() }
            checkRideCheck()
        }
    }

    func reload() async {
        do {
            let r = try await NovaAPI.ride(rideId)
            if let d = r.driver?.firstName { previousDriverName = d } else if r.driver != nil { previousDriverName = r.driverName }
            if r.status == .requested, ride?.driver != nil { driverCoordinate = nil; lastMovePoint = nil }
            ride = r
            loadError = nil
            updatedAt = .now
            if fix == nil, let loc = r.driver?.location { moveDriver(to: loc.coordinate, heading: nil) }
            if phase != legPhase { startLeg() }
            if etaSeconds == nil { await estimateETAIfNeeded() }
        } catch {
            loadError = (error as? LocalizedError)?.errorDescription
        }
    }

    private var fix: DriverFix? { socket.fixes[rideId] }
    private var seenChanges = 0
    private var lastFixAt: Date?

    private func applySocket() {
        if let f = fix, phase != .driverCancelled {
            if lastFixAt != f.at { lastFixAt = f.at; updatedAt = .now }
            moveDriver(to: .init(latitude: f.lat, longitude: f.lng), heading: f.heading)
            if let e = f.etaSeconds { etaSeconds = e }
            if let m = f.remainingMeters {
                remainingMeters = m
                if legStartMeters == nil || m > (legStartMeters ?? 0) { legStartMeters = m }
            }
        }
        let changes = socket.rideChanges[rideId] ?? 0
        if changes != seenChanges {
            seenChanges = changes
            Task { await reload() }
        }
        let messages = socket.incoming[rideId] ?? []
        if messages.count > seenMessages {
            let new = messages[seenMessages...].filter { $0.from == "driver" }.count
            seenMessages = messages.count
            if !chatOpen { unread += new }
        }
    }

    private func moveDriver(to c: CLLocationCoordinate2D, heading: Double?) {
        if let prev = driverCoordinate, heading == nil {
            let dy = c.latitude - prev.latitude, dx = (c.longitude - prev.longitude) * cos(c.latitude * .pi / 180)
            if abs(dx) + abs(dy) > 0.00002 { driverHeading = atan2(dx, dy) * 180 / .pi }
        } else if let heading {
            driverHeading = heading
        }
        driverCoordinate = c
        if let last = lastMovePoint {
            let moved = CLLocation(latitude: c.latitude, longitude: c.longitude)
                .distance(from: CLLocation(latitude: last.latitude, longitude: last.longitude))
            if moved > 25 { lastMoveAt = .now; lastMovePoint = c }
        } else {
            lastMovePoint = c
            lastMoveAt = .now
        }
    }

    private func startLeg() {
        legPhase = phase
        legStartMeters = nil
        remainingMeters = nil
        etaSeconds = nil
        if phase == .onTrip, let d = ride?.distanceMeters { legStartMeters = d }
    }

    /// When the socket gives no ETA, ask Apple Maps how long the drive is.
    private func estimateETAIfNeeded() async {
        guard fix?.etaSeconds == nil, let ride, let from = driverCoordinate,
              Date.now.timeIntervalSince(lastETAEstimate) > 25 else { return }
        let target: CLLocationCoordinate2D
        switch phase {
        case .enRoute: target = ride.pickupCoordinate
        case .onTrip: target = ride.dropoffCoordinate
        default: return
        }
        lastETAEstimate = .now
        let request = MKDirections.Request()
        request.source = MKMapItem(location: CLLocation(latitude: from.latitude, longitude: from.longitude), address: nil)
        request.destination = MKMapItem(location: CLLocation(latitude: target.latitude, longitude: target.longitude), address: nil)
        request.transportType = .automobile
        if let eta = try? await MKDirections(request: request).calculateETA() {
            etaSeconds = Int(eta.expectedTravelTime)
            remainingMeters = Int(eta.distance)
            if legStartMeters == nil || Int(eta.distance) > (legStartMeters ?? 0) { legStartMeters = Int(eta.distance) }
        }
    }

    // MARK: Ride check

    /// If the car has not moved for 5 minutes mid-trip, ask the rider whether they're OK.
    private func checkRideCheck() {
        guard phase == .onTrip, Preferences.rideCheck, !rideCheckSent,
              Date.now.timeIntervalSince(lastMoveAt) > 300 else { return }
        rideCheckSent = true
        let content = UNMutableNotificationContent()
        content.title = "Is everything OK?"
        content.body = "Your car hasn't moved for a while. Open Nova to get help or share your trip."
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "ridecheck-\(rideId)", content: content, trigger: nil))
    }
}
