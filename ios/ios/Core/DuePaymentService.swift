import Foundation
import PassKit

extension NovaAPI {
    nonisolated struct DueIntent: Decodable, Sendable {
        var publishableKey: String
        var customerId: String?
        var paymentIntentClientSecret: String
        var amountCents: Int
        var currency: String
    }
    /// A PaymentIntent for what a ride still owes. Tapping Pay twice reuses the same one.
    static func dueIntent(_ rideId: String) async throws -> DueIntent {
        try await APIClient.shared.send("POST", "/v1/payments/due/\(rideId)/intent", body: Empty())
    }
    /// Asks the server to record a payment that went through. Returns what is still owed.
    static func dueCheck(_ rideId: String) async throws -> [PaymentDue] {
        (try await APIClient.shared.send("POST", "/v1/payments/due/\(rideId)/check", body: Empty(), as: Dues.self)).due
    }
}

/// Pays what a ride still owes after its card charge failed (canvas: PaymentFailed), without a
/// third-party SDK: the server makes a Stripe PaymentIntent, and the app confirms it with
/// Stripe's public API, either with an Apple Pay card or with another card the rider saved.
final class DuePaymentService: NSObject, PKPaymentAuthorizationControllerDelegate {
    enum Failure: LocalizedError {
        case unavailable, cancelled, needsBank, failed(String)
        var errorDescription: String? {
            switch self {
            case .unavailable: "Apple Pay isn't set up on this iPhone."
            case .cancelled: nil
            case .needsBank: "Your bank wants to confirm this payment. Try Apple Pay or another card."
            case .failed(let m): m
            }
        }
    }

    static var canUseApplePay: Bool {
        PKPaymentAuthorizationController.canMakePayments(usingNetworks: [.visa, .masterCard, .amex])
    }

    private var intent: NovaAPI.DueIntent?
    private var outcome: Result<Void, Failure> = .failure(.cancelled)
    private var finished: CheckedContinuation<Void, Error>?

    /// Pays with a card the rider already saved. Returns what is still owed afterwards.
    func pay(rideId: String, cardId: String) async throws -> [PaymentDue] {
        let intent = try await NovaAPI.dueIntent(rideId)
        try await confirm(intent, form: ["payment_method": cardId])
        return try await NovaAPI.dueCheck(rideId)
    }

    /// Pays with Apple Pay. Returns what is still owed afterwards.
    func payWithApplePay(rideId: String, label: String) async throws -> [PaymentDue] {
        guard Self.canUseApplePay else { throw Failure.unavailable }
        let intent = try await NovaAPI.dueIntent(rideId)
        self.intent = intent
        outcome = .failure(.cancelled)

        let request = PKPaymentRequest()
        request.merchantIdentifier = ApplePayService.merchantID
        request.countryCode = "NZ"
        request.currencyCode = intent.currency.uppercased()
        request.supportedNetworks = [.visa, .masterCard, .amex]
        request.merchantCapabilities = .threeDSecure
        let amount = NSDecimalNumber(value: intent.amountCents).dividing(by: 100)
        request.paymentSummaryItems = [PKPaymentSummaryItem(label: label, amount: amount),
                                       PKPaymentSummaryItem(label: "Nova", amount: amount)]

        let controller = PKPaymentAuthorizationController(paymentRequest: request)
        controller.delegate = self
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            finished = c
            controller.present { presented in
                if !presented { self.finish(.failure(.unavailable)) }
            }
        }
        return try await NovaAPI.dueCheck(rideId)
    }

    private func setOutcome(_ r: Result<Void, Failure>) { outcome = r }

    private func finish(_ r: Result<Void, Failure>) {
        guard let c = finished else { return }
        finished = nil
        switch r {
        case .success: c.resume()
        case .failure(let f): c.resume(throwing: f)
        }
    }

    nonisolated func paymentAuthorizationController(_ controller: PKPaymentAuthorizationController, didAuthorizePayment payment: PKPayment) async -> PKPaymentAuthorizationResult {
        let token = payment.token
        let data = String(data: token.paymentData, encoding: .utf8) ?? ""
        let form = [
            "pk_token": data,
            "pk_token_instrument_name": token.paymentMethod.displayName ?? "",
            "pk_token_payment_network": token.paymentMethod.network?.rawValue ?? "",
            "pk_token_transaction_id": token.transactionIdentifier,
        ]
        do {
            try await charge(applePayForm: form)
            await setOutcome(.success(()))
            return PKPaymentAuthorizationResult(status: .success, errors: nil)
        } catch {
            await setOutcome(.failure((error as? Failure) ?? .failed("Apple Pay didn't go through. Try another card.")))
            return PKPaymentAuthorizationResult(status: .failure, errors: [error])
        }
    }

    nonisolated func paymentAuthorizationControllerDidFinish(_ controller: PKPaymentAuthorizationController) {
        Task { @MainActor in
            await controller.dismiss()
            self.finish(self.outcome)
        }
    }

    private func charge(applePayForm: [String: String]) async throws {
        guard let intent else { throw Failure.failed("Payment didn't start. Try again.") }
        let tok = try await StripePublic.post("/v1/tokens", key: intent.publishableKey, form: applePayForm)
        guard let tokenID = tok["id"] as? String else { throw Failure.failed("Apple Pay didn't go through. Try another card.") }
        try await confirm(intent, form: ["payment_method_data[type]": "card", "payment_method_data[card][token]": tokenID])
    }

    private func confirm(_ intent: NovaAPI.DueIntent, form: [String: String]) async throws {
        let secret = intent.paymentIntentClientSecret
        guard let id = secret.components(separatedBy: "_secret_").first else { throw Failure.failed("Payment didn't start. Try again.") }
        var body = form
        body["client_secret"] = secret
        let result = try await StripePublic.post("/v1/payment_intents/\(id)/confirm", key: intent.publishableKey, form: body)
        switch result["status"] as? String {
        case "succeeded", "processing": return
        case "requires_action": throw Failure.needsBank
        default: throw Failure.failed("That card didn't go through. Try another way to pay.")
        }
    }
}

/// Stripe's public API, called with the publishable key (meant for apps by design).
enum StripePublic {
    static func post(_ path: String, key: String, form: [String: String]) async throws -> [String: Any] {
        var req = URLRequest(url: URL(string: "https://api.stripe.com" + path)!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization")
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        req.httpBody = form.map { k, v in
            "\(k.addingPercentEncoding(withAllowedCharacters: allowed) ?? k)=\(v.addingPercentEncoding(withAllowedCharacters: allowed) ?? "")"
        }
        .joined(separator: "&").data(using: .utf8)
        let (data, response) = try await URLSession.shared.data(for: req)
        let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        guard (response as? HTTPURLResponse)?.statusCode == 200 else {
            let message = (json["error"] as? [String: Any])?["message"] as? String
            throw DuePaymentService.Failure.failed(message ?? "The payment didn't go through. Try again.")
        }
        return json
    }
}
