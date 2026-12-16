import SwiftUI
import WidgetKit

@main
struct NovaWidgetsBundle: WidgetBundle {
    var body: some Widget {
        RideLiveActivity()
        RideHomeWidget()
        LockScreenWidget()
        RideHomeControl()
    }
}
