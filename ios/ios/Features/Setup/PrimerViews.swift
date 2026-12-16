import UIKit
import SwiftUI
import UserNotifications

/// Shared primer layout: art card at canvas top 110 (300 tall), text block at 440, Continue at the bottom.
struct PrimerScaffold<Art: View>: View {
    var title: String
    var message: String
    var footnote: String?
    var artInset: CGFloat = 24
    var button = "Continue"
    var action: () -> Void
    @ViewBuilder var art: Art

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            art
                .frame(height: 300)
                .clipShape(RoundedRectangle(cornerRadius: 34, style: .continuous))
                .padding(.horizontal, artInset)
                .padding(.top, 51)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 12) {
                Text(title).nova(30, .heavy, line: 35, tracking: -0.6)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                Text(message).nova(17, line: 23).foregroundStyle(Nova.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                if let footnote {
                    Text(footnote).nova(15, line: 21).foregroundStyle(Nova.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(.horizontal, 24)
            .padding(.top, 30)
            Spacer(minLength: 16)
            Button(button, action: action)
                .buttonStyle(.novaPrimary)
                .padding(.horizontal, 24)
                .padding(.bottom, ScreenInsets.bottom)
        }
        .novaScreen()
    }
}

/// Canvas 8 · Location primer. Continue opens the system prompt.
struct LocationPrimerView: View {
    var onDone: () -> Void

    var body: some View {
        PrimerScaffold(
            title: "Get picked up exactly where you are",
            message: "Nova uses your location while you use the app to set your pickup point and show drivers near you.",
            footnote: "You choose the access on the next screen, and you can change it in Settings anytime.",
            action: {
                Task {
                    await LocationService.shared.requestPermission()
                    onDone()
                }
            }
        ) {
            ZStack(alignment: .topLeading) {
                CityMapArt(window: CGRect(x: 0, y: 200, width: 345, height: 300), labels: false)
                Board {
                    UserDot().at(144, 122)
                    LabeledPin(label: "Pickup here").frame(width: 200, height: 62, alignment: .bottom).at(120, 59)
                    CarGlyph(heading: 30).at(70, 190)
                    CarGlyph(heading: -20).at(270, 210)
                }
            }
        }
    }
}

/// Canvas 9 · Notification primer. Asks for Time Sensitive alerts.
struct NotifyPrimerView: View {
    var onDone: () -> Void

    var body: some View {
        PrimerScaffold(
            title: "Know the moment your driver arrives",
            message: "Nova only sends updates about your rides and receipts. Driver arrivals can break through Focus as Time Sensitive.",
            artInset: 16,
            action: {
                Task {
                    _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge, .timeSensitive])
                    UIApplication.shared.registerForRemoteNotifications()
                    onDone()
                }
            }
        ) {
            VStack(spacing: 10) {
                notification(title: "Your driver is here", time: "now", body: "Aroha is at Britomart, Queen St entrance. White Toyota Corolla, NVA204.", timeSensitive: true)
                notification(title: "2 minutes away", time: "1m ago", body: "Aroha is turning onto Customs St.")
                notification(title: "Receipt", time: "Tue", body: "Your ride to Sky Tower was $18.40.").opacity(0.6)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 26)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color(hex: 0xDDE6F4))
        }
    }

    private func notification(title: String, time: String, body: String, timeSensitive: Bool = false) -> some View {
        HStack(alignment: .top, spacing: 10) {
            RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Nova.cobalt)
                .frame(width: 38, height: 38)
                .overlay(Circle().fill(Nova.lime).frame(width: 12, height: 12))
            VStack(alignment: .leading, spacing: 0) {
                if timeSensitive {
                    Text("TIME SENSITIVE").font(.system(size: 11, weight: .bold)).tracking(0.3).foregroundStyle(Nova.cobalt)
                }
                HStack {
                    Text(title).nova(15, .semibold)
                    Spacer()
                    Text(time).nova(13).foregroundStyle(Nova.secondary)
                }
                Text(body).nova(15, line: 20).foregroundStyle(Nova.tertiary).fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 12)
        .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white.opacity(0.92)))
        .shadow(color: .black.opacity(0.08), radius: 15, y: 10)
    }
}
