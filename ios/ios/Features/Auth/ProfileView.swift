import SwiftUI

/// Canvas 7 · What should drivers call you?
struct ProfileView: View {
    @Bindable var auth: AuthModel
    var onBack: () -> Void
    var onDone: (_ verifyEmail: Bool) -> Void

    @Environment(AppModel.self) private var app
    enum Field { case name, email }
    @FocusState private var field: Field?

    var body: some View {
        AuthScaffold(onBack: onBack) {
            AuthTitle(text: "What should drivers call you?")
            AuthBody(text: "Your driver sees your first name at pickup. Nothing else.")

            NovaField(label: "First name", focused: field == .name) {
                TextField("First name", text: $auth.firstName)
                    .nova(17)
                    .textContentType(.givenName)
                    .textInputAutocapitalization(.words)
                    .focused($field, equals: .name)
                    .submitLabel(.next)
                    .onSubmit { field = .email }
            }
            .padding(.top, 20)

            NovaField(label: "Email for receipts (optional)", focused: field == .email) {
                TextField("name@example.com", text: $auth.email)
                    .nova(17)
                    .keyboardType(.emailAddress)
                    .textContentType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($field, equals: .email)
                    .submitLabel(.done)
            }
            .padding(.top, 6)

            HStack(spacing: 12) {
                InitialAvatar(name: auth.firstName.isEmpty ? "?" : auth.firstName, size: 44)
                VStack(alignment: .leading, spacing: 0) {
                    Text(auth.firstName.isEmpty ? "Your name" : auth.firstName).nova(15, .semibold)
                    Text("How your driver will see you at pickup").nova(13).foregroundStyle(Nova.secondary)
                }
                Spacer(minLength: 0)
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))
            .padding(.top, 22)
            .accessibilityElement(children: .combine)

            ErrorText(message: auth.error)
        } bottom: {
            Button {
                Task {
                    // Keep these screens up while an email code is being verified.
                    let hasEmail = !auth.email.trimmingCharacters(in: .whitespaces).isEmpty
                    if hasEmail { app.authInProgress = true }
                    let needsEmail = await auth.createAccount()
                    if needsEmail != true { app.authInProgress = false }
                    if let needsEmail { onDone(needsEmail) }
                }
            } label: {
                if auth.busy { ProgressView().tint(.white) } else { Text("Continue") }
            }
            .buttonStyle(.novaPrimary)
            .disabled(auth.firstName.trimmingCharacters(in: .whitespaces).isEmpty || auth.busy)
        }
        .onAppear { field = .name }
    }
}
