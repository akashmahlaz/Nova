import SwiftUI
import Observation

/// Top-level app state: which part of the app is showing.
@Observable
final class AppModel {
    enum Phase { case onboarding, setup, main }

    let session = SessionStore.shared
    let location = LocationService.shared
    private(set) var setupDone = Preferences.setupDone
    /// Keeps sign-up screens on screen after the session exists (e.g. verifying an email).
    var authInProgress = false
    var config: AppConfig?
    /// Selected tab in the main shell.
    var tab: MainTab = .home

    var phase: Phase {
        if !session.isSignedIn || authInProgress { return .onboarding }
        return setupDone ? .main : .setup
    }

    func finishSetup() {
        Preferences.setupDone = true
        withAnimation(.smooth) { setupDone = true }
    }

    func signOut() async {
        RideActivityController.shared.end()
        WidgetSync.clear()
        SpotlightIndex.clear()
        await NovaAPI.logout()
        session.signOutLocally()
        Preferences.setupDone = false
        setupDone = false
    }

    func refresh() async {
        if config == nil { config = try? await NovaAPI.config() }
        guard session.isSignedIn else { return }
        if let me = try? await NovaAPI.me() { session.user = me }
    }
}
