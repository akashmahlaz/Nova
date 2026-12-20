import Foundation
import Observation

/// Driver position pushed by the server while a ride is live (map-matched onto the route).
nonisolated struct DriverFix: Equatable, Sendable {
    var rideId: String
    var status: String?
    var lat: Double
    var lng: Double
    var heading: Double?
    var etaSeconds: Int?
    var remainingMeters: Int?
    var at: Date
}

/// The live channel (`GET /v1/ws`). The server pushes ride status, driver location and chat
/// messages the moment they happen; screens still poll over HTTP as a fallback, so a dropped
/// socket only makes updates slower, never wrong.
@Observable
final class LiveSocket {
    static let shared = LiveSocket()

    private(set) var isConnected = false
    /// Latest driver fix per ride.
    private(set) var fixes: [String: DriverFix] = [:]
    /// Bumps whenever the server says a ride changed, so screens re-read it.
    private(set) var rideChanges: [String: Int] = [:]
    /// Chat messages received live, per ride.
    private(set) var incoming: [String: [ChatMessage]] = [:]
    /// Bumps when the server reports a payment problem.
    private(set) var paymentDueTick = 0

    private var task: URLSessionWebSocketTask?
    private var wanted = false
    private var backoff: Double = 1
    private let session = URLSession(configuration: .default)

    func connect() {
        wanted = true
        guard task == nil, let token = SessionStore.shared.accessToken else { return }
        var url = URLComponents(url: APIClient.baseURL, resolvingAgainstBaseURL: false)!
        url.scheme = APIClient.baseURL.scheme == "https" ? "wss" : "ws"
        url.path = "/v1/ws"
        var request = URLRequest(url: url.url!)
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        let t = session.webSocketTask(with: request)
        task = t
        t.resume()
        Task { await receive(on: t) }
    }

    func disconnect() {
        wanted = false
        task?.cancel(with: .goingAway, reason: nil)
        task = nil
        isConnected = false
    }

    private func receive(on t: URLSessionWebSocketTask) async {
        while true {
            do {
                let message = try await t.receive()
                isConnected = true
                backoff = 1
                switch message {
                case .string(let text): handle(Data(text.utf8))
                case .data(let data): handle(data)
                @unknown default: break
                }
            } catch {
                break
            }
        }
        guard task === t else { return }
        task = nil
        isConnected = false
        guard wanted, SessionStore.shared.isSignedIn else { return }
        // A failed upgrade is often an expired token: an authenticated call refreshes it.
        _ = try? await NovaAPI.me()
        try? await Task.sleep(for: .seconds(backoff))
        backoff = min(backoff * 2, 30)
        if wanted { connect() }
    }

    private struct Event: Decodable {
        var type: String
        var rideId: String?
        var status: String?
        var lat: Double?
        var lng: Double?
        var heading: Double?
        var etaSeconds: Int?
        var remainingMeters: Int?
        var id: String?
        var text: String?
        var from: String?
        var sentAt: Date?
    }

    private func handle(_ data: Data) {
        guard let e = try? APIClient.decoder.decode(Event.self, from: data) else { return }
        switch e.type {
        case "driver_location":
            guard let ride = e.rideId, let lat = e.lat, let lng = e.lng else { return }
            fixes[ride] = DriverFix(rideId: ride, status: e.status, lat: lat, lng: lng, heading: e.heading,
                                    etaSeconds: e.etaSeconds, remainingMeters: e.remainingMeters, at: .now)
        case "ride_update":
            guard let ride = e.rideId else { return }
            rideChanges[ride, default: 0] += 1
        case "chat_message":
            guard let ride = e.rideId, let id = e.id, let text = e.text else { return }
            incoming[ride, default: []].append(ChatMessage(id: id, from: e.from ?? "driver", text: text, sentAt: e.sentAt ?? .now, readAt: nil))
        case "payment_due":
            paymentDueTick += 1
        default:
            break
        }
    }
}
