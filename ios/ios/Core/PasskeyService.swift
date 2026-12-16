import AuthenticationServices
import UIKit

/// Signs in with a passkey (WebAuthn) against the Nova server.
/// The app needs the Associated Domains entitlement `webcredentials:<rp id>` for this to work.
final class PasskeyService: NSObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {
    private var continuation: CheckedContinuation<ASAuthorization, Error>?

    func signIn() async throws -> Session {
        let opts = try await NovaAPI.passkeyLoginOptions()
        let pk = opts.options.publicKey
        guard let rp = pk.rpId ?? pk.rp?.id, let challenge = Data(base64URL: pk.challenge) else {
            throw APIError(code: "passkey_unavailable", status: 0)
        }
        let provider = ASAuthorizationPlatformPublicKeyCredentialProvider(relyingPartyIdentifier: rp)
        let request = provider.createCredentialAssertionRequest(challenge: challenge)
        let auth = try await perform([request])
        guard let c = auth.credential as? ASAuthorizationPlatformPublicKeyCredentialAssertion else {
            throw APIError(code: "passkey_unavailable", status: 0)
        }
        var response: [String: Any] = [
            "clientDataJSON": c.rawClientDataJSON.base64URL,
            "authenticatorData": c.rawAuthenticatorData.base64URL,
            "signature": c.signature.base64URL,
        ]
        if let handle = c.userID { response["userHandle"] = handle.base64URL }
        let credential: [String: Any] = [
            "id": c.credentialID.base64URL,
            "rawId": c.credentialID.base64URL,
            "type": "public-key",
            "response": response,
            "clientExtensionResults": [String: Any](),
        ]
        return try await NovaAPI.passkeyLoginVerify(credential: credential, stateToken: opts.stateToken)
    }

    /// Adds a passkey to the signed-in account.
    func register() async throws {
        let pk = try await NovaAPI.passkeyRegisterOptions().publicKey
        guard let rp = pk.rpId ?? pk.rp?.id, let challenge = Data(base64URL: pk.challenge),
              let user = pk.user, let userID = Data(base64URL: user.id) else {
            throw APIError(code: "passkey_unavailable", status: 0)
        }
        let provider = ASAuthorizationPlatformPublicKeyCredentialProvider(relyingPartyIdentifier: rp)
        let request = provider.createCredentialRegistrationRequest(challenge: challenge, name: user.name, userID: userID)
        let auth = try await perform([request])
        guard let c = auth.credential as? ASAuthorizationPlatformPublicKeyCredentialRegistration,
              let attestation = c.rawAttestationObject else {
            throw APIError(code: "passkey_unavailable", status: 0)
        }
        let credential: [String: Any] = [
            "id": c.credentialID.base64URL,
            "rawId": c.credentialID.base64URL,
            "type": "public-key",
            "response": ["clientDataJSON": c.rawClientDataJSON.base64URL, "attestationObject": attestation.base64URL],
            "clientExtensionResults": [String: Any](),
        ]
        try await NovaAPI.passkeyRegisterVerify(credential: credential)
    }

    private func perform(_ requests: [ASAuthorizationRequest]) async throws -> ASAuthorization {
        try await withCheckedThrowingContinuation { c in
            continuation = c
            let controller = ASAuthorizationController(authorizationRequests: requests)
            controller.delegate = self
            controller.presentationContextProvider = self
            controller.performRequests()
        }
    }

    nonisolated func authorizationController(controller: ASAuthorizationController, didCompleteWithAuthorization authorization: ASAuthorization) {
        MainActor.assumeIsolated {
            continuation?.resume(returning: authorization)
            continuation = nil
        }
    }

    nonisolated func authorizationController(controller: ASAuthorizationController, didCompleteWithError error: Error) {
        MainActor.assumeIsolated {
            let cancelled = (error as? ASAuthorizationError)?.code == .canceled
            continuation?.resume(throwing: cancelled ? CancellationError() : error)
            continuation = nil
        }
    }

    nonisolated func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor {
        MainActor.assumeIsolated { UIApplication.shared.novaKeyWindow
            ?? ASPresentationAnchor(windowScene: UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first!) }
    }
}

extension UIApplication {
    var novaKeyWindow: UIWindow? {
        connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows).first { $0.isKeyWindow }
    }
}

extension Data {
    init?(base64URL s: String) {
        var b = s.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while b.count % 4 != 0 { b += "=" }
        self.init(base64Encoded: b)
    }
    var base64URL: String {
        base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }
}
