import Foundation
import Network
import Observation

/// Whether the phone can reach the internet right now (canvas: Offline).
@Observable
final class NetworkMonitor {
    static let shared = NetworkMonitor()

    private(set) var isOnline = true
    /// When the connection last dropped.
    private(set) var wentOfflineAt: Date?

    private let monitor = NWPathMonitor()

    private init() {
        Self.watch(monitor) { [weak self] online in
            Task { @MainActor [weak self] in self?.update(online) }
        }
    }

    /// Runs off the main actor: the monitor calls back on its own queue.
    nonisolated private static func watch(_ monitor: NWPathMonitor, _ onChange: @escaping @Sendable (Bool) -> Void) {
        monitor.pathUpdateHandler = { path in onChange(path.status == .satisfied) }
        monitor.start(queue: DispatchQueue(label: "nova.network"))
    }

    private func update(_ online: Bool) {
        guard online != isOnline else { return }
        isOnline = online
        wentOfflineAt = online ? nil : .now
    }
}
