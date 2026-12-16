import PassKit
import SwiftUI

/// Wallet: Nova credit, payment methods and receipt profiles (canvas: Wallet).
struct WalletView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.routeNav) private var nav
    @State private var cards: [SavedCard] = BookingModel.shared.cards
    @State private var choice = Preferences.paymentChoice
    @State private var picked: SavedCard?
    @State private var adding = false
    @State private var error: String?
    @State private var busy = false

    var body: some View {
        AccountPage(title: "Wallet") {
            creditCard
            GroupCaption(text: "Payment methods")
            GroupCard {
                if ApplePayService.canSetUp {
                    methodRow(chip: AnyView(ApplePayChip()), title: "Apple Pay", subtitle: "Face ID at booking",
                              isDefault: choice == "apple_pay") { setDefault("apple_pay") }
                }
                ForEach(Array(cards.enumerated()), id: \.element.id) { i, card in
                    methodRow(chip: AnyView(BrandChip(brand: card.brand)), title: card.title, subtitle: card.expiry,
                              isDefault: choice == "card" && i == 0) { picked = card }
                }
                Button { adding = true } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "plus").font(.system(size: 16, weight: .semibold)).foregroundStyle(Nova.cobalt)
                            .frame(width: 44, height: 30).background(RoundedRectangle(cornerRadius: 6).fill(Nova.fill))
                        HStack {
                            VStack(alignment: .leading, spacing: 0) {
                                Text("Add payment method").nova(17).foregroundStyle(Nova.cobalt)
                                Text("Card or Apple Pay").nova(13).foregroundStyle(Nova.secondary)
                            }
                            Spacer(minLength: 8)
                            Chevron()
                        }
                        .padding(.vertical, 13)
                    }
                    .padding(.horizontal, 16)
                    .contentShape(Rectangle())
                }
            }
            ErrorText(message: error)
            GroupCaption(text: "Profiles")
            GroupCard {
                NavigationLink(value: AccountRoute.profile) {
                    PlainRow(systemImage: "person", title: "Personal", subtitle: personalLine) {
                        Image(systemName: "checkmark").font(.system(size: 16, weight: .semibold)).foregroundStyle(Nova.cobalt)
                    }
                }
                Button { Task { await openBusiness() } } label: {
                    PlainRow(systemImage: "briefcase", title: "Business", subtitle: "Send receipts to your company", divider: false)
                }
            }
        }
        .buttonStyle(.plain)
        .task { await load() }
        .confirmationDialog(picked?.title ?? "Card", isPresented: Binding(get: { picked != nil }, set: { if !$0 { picked = nil } }),
                            titleVisibility: .visible, presenting: picked) { card in
            if choice != "card" { Button("Use for rides") { setDefault("card") } }
            Button("Remove card", role: .destructive) { Task { await remove(card) } }
        }
        .sheet(isPresented: $adding, onDismiss: { Task { await load() } }) {
            PaymentSetupView(onBack: { adding = false }, onDone: { adding = false })
        }
    }

    private var creditCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Nova credit").nova(13, .semibold).opacity(0.85)
            Text(0.dollars).nova(34, .heavy, tracking: -0.8)
            if let note = NovaCompany.creditNote { Text(note).nova(13).opacity(0.85) }
        }
        .foregroundStyle(.white)
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(alignment: .topTrailing) {
            Circle().fill(Nova.lime.opacity(0.25)).frame(width: 150, height: 150).offset(x: 40, y: -40)
        }
        .background(Nova.cobalt)
        .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .accessibilityElement(children: .combine)
    }

    private func methodRow(chip: AnyView, title: String, subtitle: String?, isDefault: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                chip
                HStack {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(title).nova(17)
                        if let subtitle { Text(subtitle).nova(13).foregroundStyle(Nova.secondary) }
                    }
                    Spacer(minLength: 8)
                    if isDefault {
                        Text("Default").nova(12, .bold).foregroundStyle(Nova.onTint)
                            .padding(.horizontal, 8).padding(.vertical, 3)
                            .background(RoundedRectangle(cornerRadius: 8).fill(Nova.tint))
                    } else {
                        Chevron()
                    }
                }
                .padding(.vertical, 13)
                .overlay(alignment: .bottom) { Hairline() }
            }
            .padding(.horizontal, 16)
            .foregroundStyle(.black)
            .contentShape(Rectangle())
        }
        .accessibilityValue(isDefault ? "Default" : "")
    }

    private var personalLine: String {
        if let email = app.session.user?.email, !email.isEmpty { return "Receipts to \(email)" }
        return "Add an email for receipts"
    }

    private func load() async {
        if let list = try? await NovaAPI.cards() {
            cards = list
            BookingModel.shared.cards = list
        }
        choice = Preferences.paymentChoice
    }

    private func setDefault(_ value: String) {
        Preferences.paymentChoice = value
        choice = value
    }

    private func remove(_ card: SavedCard) async {
        error = nil
        do {
            try await NovaAPI.deleteCard(card.id)
            await load()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func openBusiness() async {
        error = nil
        do {
            let t = try await NovaAPI.createTicket(rideId: nil, category: "account", subject: "Nova for Business", message: nil)
            nav.push(.support(t.id, "Nova for Business"))
        } catch {
            self.error = error.localizedDescription
        }
    }
}
