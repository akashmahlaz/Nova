import ActivityKit
import Foundation

/// The live ride shown on the Lock Screen, in the Dynamic Island, StandBy, CarPlay and the Watch
/// Smart Stack (canvas: LiveActivity). Shared by the app and the NovaWidgets extension.
nonisolated struct RideActivityAttributes: ActivityAttributes, Sendable {
    nonisolated struct ContentState: Codable, Hashable, Sendable {
        enum Phase: String, Codable, Hashable, Sendable { case finding, enRoute, arrived, onTrip, ended }

        var phase: Phase
        var driverName: String?
        /// Minutes to the next point: pickup while the driver is coming, then the drop-off.
        var minutes: Int
        /// 0…1 along the current leg.
        var progress: Double
        /// "White Toyota Corolla"
        var car: String?
        var plate: String?
        var pin: String?
        /// Pickup while the driver is coming, the drop-off once on the trip.
        var placeName: String?
    }

    var rideId: String
}

extension RideActivityAttributes.ContentState {
    /// "Aroha is on the way"
    var headline: String {
        let name = driverName ?? "Your driver"
        switch phase {
        case .finding: return "Finding your driver"
        case .enRoute: return "\(name) is on the way"
        case .arrived: return "\(name) is here"
        case .onTrip: return placeName.map { "On the way to \($0)" } ?? "On your way"
        case .ended: return "You've arrived"
        }
    }

    /// "4 min", "Here" or "Now"
    var minutesText: String {
        switch phase {
        case .arrived: return "Here"
        case .ended: return "Done"
        case .finding: return "…"
        default: return "\(max(1, minutes)) min"
        }
    }

    /// Compact Dynamic Island in landscape: "4m".
    var shortMinutes: String {
        switch phase {
        case .arrived: return "Here"
        case .ended, .finding: return "·"
        default: return "\(max(1, minutes))m"
        }
    }
}
