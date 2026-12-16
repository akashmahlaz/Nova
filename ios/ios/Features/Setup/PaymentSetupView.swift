import SwiftUI

/// Canvas 10 · How would you like to pay?
struct PaymentSetupView: View {
    var onBack: (() -> Void)?
    var onDone: () -> Void

    enum Choice { case applePay, card }
    @State private var choice: Choice = .applePay
    @State private var busy = false
    @State private var message: String?
    @State private var applePay = ApplePayService()

    var body: some View {
        AuthScaffold(onBack: onBack) {
            AuthTitle(text: "How would you like to pay?")
            AuthBody(text: "You can change this before every ride.").padding(.bottom, 18)

            option(.applePay, title: "Apple Pay", subtitle: "Pay with Face ID when you book") {
                HStack(spacing: 2) {
                    Image(systemName: "apple.logo").font(.system(size: 11, weight: .semibold))
                    Text("Pay").font(.system(size: 13, weight: .semibold))
                }
                .foregroundStyle(.white)
                .frame(width: 50, height: 32)
                .background(RoundedRectangle(cornerRadius: 7).fill(.black))
            }
            option(.card, title: "Debit or credit card", subtitle: "Visa, Mastercard or Amex") {
                Image(systemName: "creditcard").font(.system(size: 17)).foregroundStyle(.black)
                    .frame(width: 50, height: 32)
                    .background(RoundedRectangle(cornerRadius: 7).fill(.white))
                    .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(Nova.separator, lineWidth: 1))
            }

            HStack(alignment: .top, spacing: 10) {
                Image(systemName: "lock").font(.system(size: 14, weight: .medium)).foregroundStyle(Nova.secondary)
                Text("Stripe keeps your card details. Nova never sees your full card number.")
                    .nova(13, line: 18).foregroundStyle(Nova.secondary)
            }
            .padding(.horizontal, 4)
            .padding(.top, 10)

            ErrorText(message: message)
        } bottom: {
            VStack(spacing: 4) {
                Button { Task { await setUp() } } label: {
                    if busy { ProgressView().tint(.white) }
                    else if choice == .applePay {
                        HStack(spacing: 6) {
                            Text("Set up")
                            Image(systemName: "apple.logo").font(.system(size: 16, weight: .semibold))
                            Text("Pay")
                        }
                    } else { Text("Add card") }
                }
                .buttonStyle(NovaButtonStyle(kind: choice == .applePay ? .black : .primary))
                .disabled(busy)
                Button("Not now", action: onDone).buttonStyle(.novaText)
            }
        }
    }

    private func option<Badge: View>(_ c: Choice, title: String, subtitle: String, @ViewBuilder badge: () -> Badge) -> some View {
        Button { withAnimation(.snappy) { choice = c; message = nil } } label: {
            HStack(spacing: 14) {
                badge()
                VStack(alignment: .leading, spacing: 0) {
                    Text(title).nova(17, .semibold)
                    Text(subtitle).nova(13).foregroundStyle(Nova.secondary)
                }
                Spacer(minLength: 0)
                RadioMark(on: choice == c)
            }
            .foregroundStyle(.black)
            .padding(.horizontal, 16).padding(.vertical, 14)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))
            .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(choice == c ? Nova.cobalt : .clear, lineWidth: 2))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(choice == c ? .isSelected : [])
    }

    private func setUp() async {
        message = nil
        switch choice {
        case .applePay:
            busy = true
            defer { busy = false }
            do {
                try await applePay.setUp()
                Preferences.paymentChoice = "apple_pay"
                onDone()
            } catch ApplePayService.Failure.cancelled {
            } catch ApplePayService.Failure.unavailable {
                message = "Apple Pay isn't available on this iPhone yet. Add a card in Wallet, or choose Not now."
            } catch {
                message = (error as? APIError)?.errorDescription ?? "Apple Pay couldn't be added. Try again or choose Not now."
            }
        case .card:
            message = "Card entry opens with Stripe's secure form, which arrives in the next update. Use Apple Pay or choose Not now."
        }
    }
}

/// Filled check (24) when on, grey ring (22) when off.
struct RadioMark: View {
    var on: Bool
    var body: some View {
        ZStack {
            if on {
                Circle().fill(Nova.cobalt).frame(width: 24, height: 24)
                Image(systemName: "checkmark").font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
            } else {
                Circle().strokeBorder(Color(hex: 0xC7C7CC), lineWidth: 2).frame(width: 22, height: 22)
            }
        }
        .frame(width: 24, height: 24)
    }
}
