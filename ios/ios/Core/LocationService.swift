import CoreLocation
import Observation

/// Wraps CLLocationManager for SwiftUI. Auckland CBD is the fallback before a fix arrives.
@Observable
final class LocationService: NSObject, CLLocationManagerDelegate {
    static let shared = LocationService()
    static let fallback = CLLocationCoordinate2D(latitude: -36.8485, longitude: 174.7633)

    private(set) var status: CLAuthorizationStatus
    private(set) var location: CLLocation?
    private let manager = CLLocationManager()
    private var authContinuation: CheckedContinuation<CLAuthorizationStatus, Never>?

    override init() {
        status = manager.authorizationStatus
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = 10
        if isAuthorized { manager.startUpdatingLocation() }
    }

    var isAuthorized: Bool { status == .authorizedWhenInUse || status == .authorizedAlways }
    var isDenied: Bool { status == .denied || status == .restricted }
    var coordinate: CLLocationCoordinate2D { location?.coordinate ?? Self.fallback }
    var point: LatLng { LatLng(coordinate) }

    /// Shows the system prompt (only once per install) and waits for the answer.
    @discardableResult
    func requestPermission() async -> CLAuthorizationStatus {
        guard status == .notDetermined else { return status }
        return await withCheckedContinuation { c in
            authContinuation = c
            manager.requestWhenInUseAuthorization()
        }
    }

    func start() { if isAuthorized { manager.startUpdatingLocation() } }
    func stop() { manager.stopUpdatingLocation() }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let s = manager.authorizationStatus
        Task { @MainActor in
            self.status = s
            if self.isAuthorized { self.manager.startUpdatingLocation() }
            if s != .notDetermined, let c = self.authContinuation {
                self.authContinuation = nil
                c.resume(returning: s)
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let last = locations.last else { return }
        Task { @MainActor in self.location = last }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}
}
