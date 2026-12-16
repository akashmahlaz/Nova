import SwiftUI

/// Canvas 5 · Sign in or create your Nova account.
struct SignInView: View {
    @Bindable var auth: AuthModel
    var onBack: () -> Void
    var onCodeSent: () -> Void
    @Environment(AppModel.self) private var app
    @FocusState private var phoneFocused: Bool
    @State private var passkey = PasskeyService()
    @State private var notice: String?

    var body: some View {
        AuthScaffold(onBack: onBack) {
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(Nova.cobalt)
                .frame(width: 64, height: 64)
                .overlay(Circle().fill(Nova.lime).frame(width: 20, height: 20))
                .shadow(color: Nova.cobalt.opacity(0.35), radius: 12, y: 10)
                .accessibilityHidden(true)
            AuthTitle(text: "Sign in or create\nyour Nova account").padding(.top, 14)
            AuthBody(text: "One account for every ride, receipt and saved place.")
        } bottom: {
            Button {
                notice = "Apple sign-in isn't switched on for Nova yet. Use your mobile number for now."
            } label: { IconLabel(title: "Continue with Apple", systemImage: "apple.logo") }
                .buttonStyle(.novaBlack)

            Button {
                Task { await signInWithPasskey() }
            } label: { IconLabel(title: "Sign in with a passkey", systemImage: "person.badge.key") }
                .buttonStyle(.novaGray)

            HStack(spacing: 10) {
                Hairline()
                Text("or use your number").nova(13).foregroundStyle(Nova.secondary).fixedSize()
                Hairline()
            }

            NovaField(label: "Mobile number", focused: phoneFocused) {
                Menu {
                    Picker("Country", selection: $auth.country) {
                        ForEach(AuthModel.Country.allCases) { c in Text("\(c.short) \(c.rawValue)").tag(c) }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text("\(auth.country.short) \(auth.country.rawValue)").nova(17, .semibold).foregroundStyle(.black)
                        Image(systemName: "chevron.down").font(.system(size: 12, weight: .semibold)).foregroundStyle(Nova.secondary)
                    }
                }
                Rectangle().fill(Nova.separator).frame(width: 1, height: 24)
                TextField("21 555 0142", text: $auth.nationalNumber)
                    .nova(17)
                    .keyboardType(.phonePad)
                    .textContentType(.telephoneNumber)
                    .focused($phoneFocused)
                    .submitLabel(.send)
                    .accessibilityLabel("Mobile number")
            }

            ErrorText(message: auth.error ?? notice)

            Button {
                Task { if await auth.sendPhoneCode() { onCodeSent() } }
            } label: {
                if auth.busy { ProgressView().tint(.white) } else { Text("Send code") }
            }
            .buttonStyle(.novaPrimary)
            .disabled(!auth.phoneLooksValid || auth.busy)

            Text(termsText)
                .nova(12, line: 16)
                .foregroundStyle(Nova.secondary)
                .multilineTextAlignment(.center)
                .padding(.top, 4)
        }
        .animation(.snappy, value: auth.error)
    }

    private var termsText: AttributedString {
        var s = AttributedString("By continuing you agree to Nova's ")
        var terms = AttributedString("Terms of Use")
        var privacy = AttributedString("Privacy Policy")
        if let t = app.config?.termsUrl.flatMap(URL.init(string:)) { terms.link = t }
        if let p = app.config?.privacyUrl.flatMap(URL.init(string:)) { privacy.link = p }
        terms.foregroundColor = Nova.cobalt
        privacy.foregroundColor = Nova.cobalt
        s += terms + AttributedString(" and ") + privacy + AttributedString(".")
        return s
    }

    private func signInWithPasskey() async {
        auth.error = nil; notice = nil
        do {
            let session = try await passkey.signIn()
            SessionStore.shared.save(session)
        } catch is CancellationError {
        } catch let e as APIError {
            notice = e.code == "passkey_unavailable" ? "Passkeys aren't ready for this account yet. Use your number." : e.errorDescription
        } catch {
            notice = "No passkey was found for Nova on this device. Use your number."
        }
    }
}
