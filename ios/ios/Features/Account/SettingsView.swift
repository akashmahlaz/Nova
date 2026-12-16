import CoreLocation
import LocalAuthentication
import SwiftUI
import UIKit
import UserNotifications

/// Notifications and privacy (canvas: Settings).
struct SettingsView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.scenePhase) private var scenePhase
    @State private var liveActivities = Preferences.liveActivities
    @State private var arriving = Preferences.arrivingAlerts
    @State private var receipts = Preferences.receiptAlerts
    @State private var offers = Preferences.offerAlerts
    @State private var faceID = Preferences.faceIDForPayments
    @State private var notificationsOff = false
    @State private var export = DataExport()

    var body: some View {
        AccountPage(title: "Settings") {
            GroupCaption(text: "Notifications")
            if notificationsOff {
                Button(action: openSystemSettings) {
                    HStack(spacing: 10) {
                        Image(systemName: "bell.slash").font(.system(size: 16, weight: .semibold))
                        Text("Notifications are off for Nova. Turn them on in Settings.").nova(14, .semibold, line: 19)
                        Spacer(minLength: 0)
                        Chevron(color: AmberColors.text)
                    }
                    .foregroundStyle(AmberColors.text)
                    .padding(14)
                    .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(AmberColors.soft))
                }
            }
            GroupCard {
                toggleRow("bolt.fill", Nova.cobalt, "Live Activities", "Driver and trip on your Lock Screen", $liveActivities)
                toggleRow("bell.fill", Color(hex: 0xFF3B30), "Driver arriving", "Time Sensitive, can break through Focus", $arriving)
                toggleRow("doc.text", Color(hex: 0x34C759), "Receipts", nil, $receipts)
                toggleRow("gift", Color(hex: 0xFF9500), "Offers from Nova", nil, $offers, divider: false)
            }
            GroupCaption(text: "Privacy")
            GroupCard {
                Button(action: openSystemSettings) {
                    PlainRow(systemImage: "location.fill", title: "Location", subtitle: locationLine, fill: Color(hex: 0x0A84FF), ink: .white)
                }
                toggleRow("faceid", Color(hex: 0x34C759), "Face ID for payments", nil, $faceID)
                Button { Task { await export.run() } } label: {
                    PlainRow(systemImage: "doc", title: "Download my data", divider: false, fill: Color(hex: 0x8E8E93), ink: .white) {
                        if export.busy { ProgressView() } else { Chevron() }
                    }
                }
            }
            ErrorText(message: export.error)
            GroupCard {
                NavigationLink(value: AccountRoute.deleteAccount) {
                    Text("Delete account").nova(17).foregroundStyle(RideColors.red)
                        .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                        .padding(.horizontal, 16)
                        .contentShape(Rectangle())
                }
            }
            GroupFootnote(text: ["Deleting your account signs you out everywhere. Your places, contacts and settings are removed after 30 days.", NovaCompany.dataRetention]
                .compactMap { $0 }.joined(separator: " "))
            Button("Sign out") { Task { await app.signOut() } }
                .buttonStyle(.novaText)
                .frame(maxWidth: .infinity)
        }
        .buttonStyle(.plain)
        .modifier(export.sheet)
        .task { await checkNotifications() }
        .onChange(of: scenePhase) { _, phase in if phase == .active { Task { await checkNotifications() } } }
        .onChange(of: liveActivities) { _, v in Preferences.liveActivities = v }
        .onChange(of: arriving) { _, v in Preferences.arrivingAlerts = v }
        .onChange(of: receipts) { _, v in Preferences.receiptAlerts = v }
        .onChange(of: offers) { _, v in Preferences.offerAlerts = v }
        .onChange(of: faceID) { old, v in
            // Turning the check off needs Face ID too, so someone else holding the phone can't.
            guard !v else { Preferences.faceIDForPayments = true; return }
            Task {
                if await BiometricGate.confirm(reason: "Turn off Face ID for payments") {
                    Preferences.faceIDForPayments = false
                } else {
                    faceID = true
                }
            }
        }
    }

    private func toggleRow(_ icon: String, _ color: Color, _ title: String, _ subtitle: String?, _ on: Binding<Bool>, divider: Bool = true) -> some View {
        PlainRow(systemImage: icon, title: title, subtitle: subtitle, divider: divider, fill: color, ink: .white) {
            CanvasToggle(isOn: on, label: title)
        }
    }

    private var locationLine: String {
        switch app.location.status {
        case .authorizedAlways: "Always"
        case .authorizedWhenInUse: "While using the app"
        case .denied, .restricted: "Off"
        default: "Not set"
        }
    }

    private func checkNotifications() async {
        let s = await UNUserNotificationCenter.current().notificationSettings()
        notificationsOff = s.authorizationStatus == .denied
    }

    private func openSystemSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
    }
}

/// Face ID (or the passcode) before a sensitive step.
enum BiometricGate {
    static func confirm(reason: String) async -> Bool {
        let ctx = LAContext()
        var err: NSError?
        guard ctx.canEvaluatePolicy(.deviceOwnerAuthentication, error: &err) else { return true }
        return (try? await ctx.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason)) ?? false
    }

    /// Whether Face ID or Touch ID is set up.
    static var available: Bool {
        LAContext().canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: nil)
    }

    /// When the rider keeps "Face ID for payments" on.
    static func confirmPayment(_ reason: String) async -> Bool {
        guard Preferences.faceIDForPayments else { return true }
        return await confirm(reason: reason)
    }
}

/// Fetches the rider's data export and offers it in the share sheet.
@Observable
final class DataExport {
    var busy = false
    var error: String?
    var file: URL?

    func run() async {
        guard !busy else { return }
        busy = true
        error = nil
        defer { busy = false }
        do {
            let data = try await NovaAPI.exportData()
            let url = FileManager.default.temporaryDirectory.appendingPathComponent("Nova data \(Date.now.formatted(.iso8601.year().month().day())).json")
            try data.write(to: url, options: .atomic)
            file = url
        } catch {
            self.error = error.localizedDescription
        }
    }

    var sheet: DataExportSheet { DataExportSheet(export: self) }
}

struct DataExportSheet: ViewModifier {
    @Bindable var export: DataExport
    func body(content: Content) -> some View {
        content.sheet(isPresented: Binding(get: { export.file != nil }, set: { if !$0 { export.file = nil } })) {
            if let file = export.file { ShareSheet(items: [file]).ignoresSafeArea() }
        }
    }
}

/// The system share sheet.
struct ShareSheet: UIViewControllerRepresentable {
    var items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
