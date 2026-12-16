import CoreLocation
import SwiftUI
import UserNotifications

/// After sign-in: location primer → notification primer → payment, skipping any step already done.
struct SetupFlow: View {
    enum Step { case location, notify, payment }
    @Environment(AppModel.self) private var app
    @State private var step: Step?

    var body: some View {
        Group {
            switch step {
            case .location: LocationPrimerView { go(from: .location) }
            case .notify: NotifyPrimerView { go(from: .notify) }
            case .payment: PaymentSetupView(onBack: nil) { app.finishSetup() }
            case nil: Color.white.ignoresSafeArea()
            }
        }
        .transition(.asymmetric(insertion: .move(edge: .trailing), removal: .move(edge: .leading)))
        .task { if step == nil { await advance(from: nil) } }
    }

    private func go(from current: Step?) {
        Task { await advance(from: current) }
    }

    private func advance(from current: Step?) async {
        var next: Step? = switch current {
        case nil: .location
        case .location: .notify
        case .notify: .payment
        case .payment: nil
        }
        if next == .location, LocationService.shared.status != .notDetermined { next = .notify }
        if next == .notify {
            let settings = await UNUserNotificationCenter.current().notificationSettings()
            if settings.authorizationStatus != .notDetermined { next = .payment }
        }
        if next == .payment, let cards = try? await NovaAPI.cards(), !cards.isEmpty { next = nil }
        if let next { withAnimation(.smooth) { step = next } } else { app.finishSetup() }
    }
}
