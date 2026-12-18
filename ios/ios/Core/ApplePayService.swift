import PassKit

/// Saves Apple Pay as the rider's card on file without a third-party SDK:
/// the server creates a Stripe SetupIntent, Apple Pay authorises a card, Stripe turns the
/// Apple Pay token into a card token, and the SetupIntent is confirmed with it.
/// Needs the Apple Pay capability with `merchantID` registered in Stripe.
final class ApplePayService: NSObject, PKPaymentAuthorizationControllerDelegate {
    static let merchantID = "merchant.nz.co.novataxis"

    enum Failure: Error { case unavailable, cancelled, failed(String) }

    static var canSetUp: Bool {
        PKPaymentAuthorizationController.canMakePayments(usingNetworks: [.visa, .masterCard, .amex])
    }

    private struct Setup: Decodable { var publishableKey: String; var setupIntentClientSecret: String }

    private var setup: Setup?
    private var result: Result<Void, Failure> = .failure(.cancelled)
    private var finished: CheckedContinuation<Void, Error>?

    func setUp() async throws {
        guard ApplePayService.canSetUp else { throw Failure.unavailable }
        setup = try await APIClient.shared.send("POST", "/v1/payments/setup", body: Empty())

        let request = PKPaymentRequest()
        request.merchantIdentifier = ApplePayService.merchantID
        request.countryCode = "NZ"
        request.currencyCode = "NZD"
        request.supportedNetworks = [.visa, .masterCard, .amex]
        request.merchantCapabilities = .threeDSecure
        request.paymentSummaryItems = [PKPaymentSummaryItem(label: "Nova rides, charged after each trip", amount: .zero, type: .pending)]

        let controller = PKPaymentAuthorizationController(paymentRequest: request)
        controller.delegate = self
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            finished = c
            controller.present { presented in
                if !presented { self.finish(.failure(.unavailable)) }
            }
        }
    }

    private func setResult(_ r: Result<Void, Failure>) { result = r }

    private func finish(_ r: Result<Void, Failure>) {
        guard let c = finished else { return }
        finished = nil
        switch r {
        case .success: c.resume()
        case .failure(let f): c.resume(throwing: f)
        }
    }

    nonisolated func paymentAuthorizationController(_ controller: PKPaymentAuthorizationController, didAuthorizePayment payment: PKPayment) async -> PKPaymentAuthorizationResult {
        do {
            try await save(payment)
            await setResult(.success(()))
            return PKPaymentAuthorizationResult(status: .success, errors: nil)
        } catch {
            await setResult(.failure(.failed("Apple Pay couldn't be added. Try again or use another card.")))
            return PKPaymentAuthorizationResult(status: .failure, errors: [error])
        }
    }

    nonisolated func paymentAuthorizationControllerDidFinish(_ controller: PKPaymentAuthorizationController) {
        Task { @MainActor in
            await controller.dismiss()
            self.finish(self.result)
        }
    }

    private func save(_ payment: PKPayment) async throws {
        guard let setup else { throw Failure.failed("missing setup") }
        let key = setup.publishableKey
        let token = payment.token
        let tokenJSON = String(data: token.paymentData, encoding: .utf8) ?? ""
        let tok: [String: Any] = try await stripe("/v1/tokens", key: key, form: [
            "pk_token": tokenJSON,
            "pk_token_instrument_name": token.paymentMethod.displayName ?? "",
            "pk_token_payment_network": token.paymentMethod.network?.rawValue ?? "",
            "pk_token_transaction_id": token.transactionIdentifier,
        ])
        guard let tokenID = tok["id"] as? String else { throw Failure.failed("no token") }
        let secret = setup.setupIntentClientSecret
        guard let intentID = secret.components(separatedBy: "_secret_").first else { throw Failure.failed("bad secret") }
        let confirmed: [String: Any] = try await stripe("/v1/setup_intents/\(intentID)/confirm", key: key, form: [
            "client_secret": secret,
            "payment_method_data[type]": "card",
            "payment_method_data[card][token]": tokenID,
        ])
        guard (confirmed["status"] as? String) == "succeeded" else { throw Failure.failed("not confirmed") }
    }

    /// Calls Stripe's public API with the publishable key (safe on device by design).
    private func stripe(_ path: String, key: String, form: [String: String]) async throws -> [String: Any] {
        var req = URLRequest(url: URL(string: "https://api.stripe.com" + path)!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization")
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        req.httpBody = form.map { "\($0.key.addingPercentEncoding(withAllowedCharacters: allowed) ?? $0.key)=\($0.value.addingPercentEncoding(withAllowedCharacters: allowed) ?? "")" }
            .joined(separator: "&").data(using: .utf8)
        let (data, response) = try await URLSession.shared.data(for: req)
        let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw Failure.failed("stripe \(path)") }
        return json
    }
}
