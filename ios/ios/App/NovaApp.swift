import CoreSpotlight
import UIKit
import SwiftUI

@main
struct NovaApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var app = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(app)
                .tint(Nova.cobalt)
                .preferredColorScheme(.light)
                .task { await app.refresh() }
                .onOpenURL { url in Task { await DeepLinkRouter.shared.handle(url, app: app) } }
                .onContinueUserActivity(CSSearchableItemActionType) { a in Task { await DeepLinkRouter.shared.handle(a, app: app) } }
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        ZStack {
            switch app.phase {
            case .onboarding: OnboardingFlow().transition(.opacity)
            case .setup: SetupFlow().transition(.opacity)
            case .main: MainShell().transition(.opacity)
            }
        }
        .animation(.smooth, value: app.phase)
    }
}
