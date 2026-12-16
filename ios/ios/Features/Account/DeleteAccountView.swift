import LocalAuthentication
import SwiftUI

/// Delete account, with Face ID and what happens next (canvas: DeleteAccount).
struct DeleteAccountView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var dues: [PaymentDue] = []
    @State private var export = DataExport()
    @State private var deleting = false
    @State private var confirming = false
    @State private var error: String?

    var body: some View {
        AccountPage(title: "Delete account") {
            VStack(spacing: 10) {
                Image(systemName: "trash").font(.system(size: 26, weight: .medium)).foregroundStyle(RideColors.red)
                    .frame(width: 64, height: 64).background(Circle().fill(RideColors.redSoft))
                Text("Delete your Nova account?").nova(26, .heavy, line: 30, tracking: -0.6)
                Text("Here's what happens:").nova(15, line: 21).foregroundStyle(Nova.secondary)
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .padding(.top, 8)

            GroupCard {
                fact("list.bullet", "You're signed out on every device now. Sign in again within 30 days to keep your account.")
                fact("mappin", "After 30 days, your saved places, emergency contacts, settings and messages are removed.")
                fact("doc.text", "Trip fares and dates are kept for tax records, without your name or where you went.")
                if let total = dueTotal {
                    fact("creditcard", "You have an unpaid fare of \(total.dollars). Please settle it before you delete your account.", alert: true)
                } else {
                    fact("creditcard", "Any unpaid fare must be settled first.")
                }
            }
            .padding(.vertical, 0)

            Button { Task { await export.run() } } label: {
                HStack(spacing: 12) {
                    Image(systemName: "doc").font(.system(size: 18, weight: .medium)).foregroundStyle(Nova.cobalt)
                    Text("Download my data first").nova(16, .semibold).foregroundStyle(.black)
                    Spacer(minLength: 0)
                    if export.busy { ProgressView() } else { Chevron() }
                }
                .padding(.horizontal, 16).padding(.vertical, 12)
                .whiteCard(radius: 20)
            }
            .buttonStyle(.plain)

            ErrorText(message: error ?? export.error)

            Button { Task { await delete() } } label: {
                if deleting { ProgressView().tint(.white) } else {
                    Label("Delete account", systemImage: "faceid")
                }
            }
            .buttonStyle(RedFillButtonStyle())
            .disabled(deleting || dueTotal != nil)

            Button("Keep my account") { dismiss() }
                .font(.system(size: 17, weight: .medium)).foregroundStyle(Nova.cobalt)
                .frame(maxWidth: .infinity, minHeight: 44)

            if let note = NovaCompany.dataRetention { GroupFootnote(text: note, centered: true) }
        }
        .modifier(export.sheet)
        .task { dues = (try? await NovaAPI.paymentsDue()) ?? [] }
        .alert("Delete your account?", isPresented: $confirming) {
            Button("Delete", role: .destructive) { Task { await send() } }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("You'll be signed out on every device.")
        }
    }

    private var dueTotal: Int? {
        let t = dues.map(\.amountCents).reduce(0, +)
        return t > 0 ? t : nil
    }

    private func fact(_ icon: String, _ text: String, alert: Bool = false) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: icon).font(.system(size: 17, weight: .medium))
                .foregroundStyle(alert ? RideColors.red : Nova.tertiary).frame(width: 20)
            Text(text).nova(15, line: 20).foregroundStyle(alert ? RideColors.red : .black)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 16).padding(.vertical, 10)
    }

    private func delete() async {
        error = nil
        // Face ID stands in for the confirm step; phones without it get an alert instead.
        if BiometricGate.available {
            guard await BiometricGate.confirm(reason: "Delete your Nova account") else { return }
            await send()
        } else {
            confirming = true
        }
    }

    private func send() async {
        deleting = true
        defer { deleting = false }
        do {
            _ = try await NovaAPI.requestDeletion()
            await app.signOut()
        } catch let e as APIError where e.code == "ride_in_progress" {
            error = "You're on a ride. You can delete your account after it ends."
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// Full-width red button (#C4161C), 52 tall.
struct RedFillButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var enabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 17, weight: .semibold))
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(Capsule().fill(RideColors.red.opacity(enabled ? (configuration.isPressed ? 0.8 : 1) : 0.4)))
    }
}

