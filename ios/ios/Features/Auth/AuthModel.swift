import SwiftUI
import Observation

/// State shared by Sign in → Verify → Profile.
@Observable
final class AuthModel {
    enum Country: String, CaseIterable, Identifiable {
        case nz = "+64", au = "+61"
        var id: String { rawValue }
        var short: String { self == .nz ? "NZ" : "AU" }
    }

    var country: Country = .nz
    var nationalNumber = ""
    var purpose: NovaAPI.OtpPurpose = .login
    var channel = "phone"
    var email = ""
    var firstName = ""
    var proof: String?
    var resendIn = 30
    var hint = ""
    var busy = false
    var error: String?

    var e164: String {
        var digits = nationalNumber.filter(\.isNumber)
        if digits.hasPrefix("0") { digits.removeFirst() }
        return country.rawValue + digits
    }

    var displayNumber: String { "\(country.rawValue) \(nationalNumber.trimmingCharacters(in: .whitespaces))" }
    var phoneLooksValid: Bool { nationalNumber.filter(\.isNumber).count >= 8 }

    /// Tries a login code first and falls back to sign-up when the number is new.
    func sendPhoneCode() async -> Bool {
        busy = true; error = nil
        defer { busy = false }
        do {
            let sent: OtpSent
            do {
                sent = try await NovaAPI.sendOtp(phone: e164, purpose: .login)
                purpose = .login
            } catch let e as APIError where e.code == "account_not_found" {
                sent = try await NovaAPI.sendOtp(phone: e164, purpose: .signup)
                purpose = .signup
            }
            channel = "phone"
            resendIn = sent.resendIn ?? 30
            hint = displayNumber
            return true
        } catch {
            self.error = (error as? APIError)?.errorDescription ?? APIError.message(for: "")
            return false
        }
    }

    func resend() async {
        busy = true; error = nil
        defer { busy = false }
        do {
            let sent: OtpSent = channel == "email"
                ? try await NovaAPI.sendEmailOtp(email: email)
                : try await NovaAPI.sendOtp(phone: e164, purpose: purpose)
            resendIn = sent.resendIn ?? 30
        } catch {
            self.error = (error as? APIError)?.errorDescription
        }
    }

    enum VerifyOutcome { case signedIn, needsProfile, emailVerified, failed }

    func verify(code: String) async -> VerifyOutcome {
        busy = true; error = nil
        defer { busy = false }
        do {
            if channel == "email" {
                let p = try await NovaAPI.verifyEmailOtp(email: email, code: code)
                let user = try await NovaAPI.verifyContact(proof: p)
                SessionStore.shared.user = user
                return .emailVerified
            }
            switch try await NovaAPI.verifyOtp(phone: e164, code: code, purpose: purpose) {
            case .signedIn(let session):
                SessionStore.shared.save(session)
                return .signedIn
            case .proof(let p):
                proof = p
                return .needsProfile
            }
        } catch {
            self.error = (error as? APIError)?.errorDescription ?? APIError.message(for: "")
            return .failed
        }
    }

    /// Creates the account. Returns true when an email code was sent and needs verifying.
    func createAccount() async -> Bool? {
        guard let proof else { return nil }
        busy = true; error = nil
        defer { busy = false }
        do {
            let session = try await NovaAPI.signup(firstName: firstName.trimmingCharacters(in: .whitespaces), lastName: "", phone: e164, phoneProof: proof)
            SessionStore.shared.save(session)
            let mail = email.trimmingCharacters(in: .whitespaces)
            guard !mail.isEmpty else { return false }
            do {
                let sent = try await NovaAPI.sendEmailOtp(email: mail)
                channel = "email"
                email = mail
                hint = mail
                resendIn = sent.resendIn ?? 30
                return true
            } catch {
                return false   // the account exists; the email can be added later in Account
            }
        } catch {
            self.error = (error as? APIError)?.errorDescription ?? APIError.message(for: "")
            return nil
        }
    }
}
