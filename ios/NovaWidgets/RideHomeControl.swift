import AppIntents
import SwiftUI
import WidgetKit

/// Control Center, Lock Screen and Action button control: opens Ride options with Home filled in.
struct RideHomeControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: NovaWidgetKind.control) {
            ControlWidgetButton(action: OpenURLIntent(NovaLink.ride(to: "home"))) {
                Label("Ride home", systemImage: "house.fill")
            }
        }
        .displayName("Ride home")
        .description("Opens Nova with Home as your drop-off.")
    }
}
