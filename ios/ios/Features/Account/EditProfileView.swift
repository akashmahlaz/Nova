import AuthenticationServices
import PhotosUI
import SwiftUI
import UIKit

/// Name, photo, phone, email and passkeys (canvas: EditProfile).
struct EditProfileView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var firstName = ""
    @State private var lastName = ""
    @State private var loaded = false
    @State private var saving = false
    @State private var photoItem: PhotosPickerItem?
    @State private var photo: UIImage?
    @State private var photoURL: URL?
    @State private var uploading = false
    @State private var changing: ContactKind?
    @State private var passkeyBusy = false
    @State private var passkeyAdded = Preferences.passkeyOnDevice
    @State private var notice: String?
    @State private var error: String?
    @FocusState private var focus: Field?

    private enum Field { case first, last }

    private var user: User? { app.session.user }
    private var nameChanged: Bool {
        firstName.trimmingCharacters(in: .whitespaces) != (user?.firstName ?? "")
            || lastName.trimmingCharacters(in: .whitespaces) != (user?.lastName ?? "")
    }

    var body: some View {
        AccountPage(title: "Profile", trailing: AnyView(doneButton)) {
            avatar.frame(maxWidth: .infinity)

            GroupCard {
                nameField("First name", text: $firstName, field: .first, placeholder: "Add")
                Hairline().padding(.leading, 16)
                nameField("Last name (optional)", text: $lastName, field: .last, placeholder: "Add")
            }

            GroupCard {
                PlainRow(systemImage: "phone", title: user?.phoneE164?.phoneDisplay ?? "Add a mobile number",
                         subtitle: user?.phoneVerifiedAt != nil ? "Verified" : "Not verified") {
                    RowPill(title: user?.phoneE164 == nil ? "Add" : "Change") { changing = .phone }
                }
                PlainRow(systemImage: "message", title: "Email for receipts",
                         subtitle: user?.email ?? "Not added", divider: false) {
                    RowPill(title: user?.email == nil ? "Add" : "Change") { changing = .email }
                }
            }

            GroupCard {
                Button { Task { await addPasskey() } } label: {
                    PlainRow(systemImage: "key", title: "Passkeys",
                             subtitle: passkeyAdded ? "1 on this iPhone" : "Sign in with Face ID instead of a code",
                             divider: false) {
                        if passkeyBusy { ProgressView() } else if passkeyAdded { Chevron() } else { RowPill(title: "Add") { Task { await addPasskey() } } }
                    }
                }
                .buttonStyle(.plain)
                .disabled(passkeyBusy)
            }

            if let notice { Text(notice).nova(13, line: 18).foregroundStyle(Nova.secondary).padding(.horizontal, 8) }
            ErrorText(message: error)

            HStack(alignment: .top, spacing: 10) {
                Image(systemName: "checkmark.shield").font(.system(size: 17)).foregroundStyle(Nova.cobalt)
                Text("Before your phone number or email changes, Nova checks it's really you with Face ID, then sends a code to the new one.")
                    .nova(13, line: 18).foregroundStyle(Nova.secondary)
            }
            .padding(.horizontal, 8)
        }
        .task { await load() }
        .onChange(of: photoItem) { _, item in if let item { Task { await upload(item) } } }
        .sheet(item: $changing) { kind in
            ChangeContactSheet(kind: kind) { updated in
                app.session.user = updated
                changing = nil
            }
            .presentationDetents([.medium, .large])
            .presentationDragIndicator(.hidden)
        }
    }

    // MARK: Pieces

    private var doneButton: some View {
        Button {
            Task { await saveAndClose() }
        } label: {
            if saving { ProgressView() } else { Text("Done").nova(17, .semibold).foregroundStyle(Nova.cobalt) }
        }
        .frame(width: 44, alignment: .trailing)
        .disabled(saving || firstName.trimmingCharacters(in: .whitespaces).isEmpty)
    }

    private var avatar: some View {
        VStack(spacing: 8) {
            ZStack {
                if let photo {
                    Image(uiImage: photo).resizable().scaledToFill()
                } else if let photoURL {
                    AsyncImage(url: photoURL) { img in img.resizable().scaledToFill() } placeholder: { initialCircle }
                } else {
                    initialCircle
                }
                if uploading { Color.black.opacity(0.3); ProgressView().tint(.white) }
            }
            .frame(width: 88, height: 88)
            .clipShape(Circle())
            .accessibilityHidden(true)
            PhotosPicker(selection: $photoItem, matching: .images) {
                Text(photo == nil && photoURL == nil ? "Add photo" : "Change photo").nova(15, .semibold).foregroundStyle(Nova.cobalt)
            }
            .disabled(uploading)
        }
    }

    private var initialCircle: some View {
        Text(String((firstName.isEmpty ? (user?.firstName ?? "") : firstName).prefix(1)).uppercased())
            .nova(35, .bold).foregroundStyle(Nova.onTint)
            .frame(width: 88, height: 88).background(Circle().fill(Nova.avatar))
    }

    private func nameField(_ label: String, text: Binding<String>, field: Field, placeholder: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).nova(13).foregroundStyle(Nova.secondary)
            TextField("", text: text, prompt: Text(placeholder).foregroundStyle(Nova.secondary))
                .nova(17)
                .textContentType(field == .first ? .givenName : .familyName)
                .textInputAutocapitalization(.words)
                .autocorrectionDisabled()
                .submitLabel(field == .first ? .next : .done)
                .focused($focus, equals: field)
                .onSubmit { focus = field == .first ? .last : nil }
                .accessibilityLabel(label)
        }
        .padding(.horizontal, 16).padding(.vertical, 8)
        .frame(minHeight: 52, alignment: .leading)
        .contentShape(Rectangle())
        .onTapGesture { focus = field }
    }

    // MARK: Actions

    private func load() async {
        if !loaded {
            firstName = user?.firstName ?? ""
            lastName = user?.lastName ?? ""
            loaded = true
        }
        if let me = try? await NovaAPI.me() {
            if !nameChanged { firstName = me.firstName ?? ""; lastName = me.lastName ?? "" }
            app.session.user = me
        }
        if let item = try? await NovaAPI.avatar() { photoURL = URL(string: item.viewUrl) }
    }

    private func saveAndClose() async {
        guard nameChanged else { dismiss(); return }
        saving = true
        defer { saving = false }
        do {
            app.session.user = try await NovaAPI.updateMe(firstName: firstName.trimmingCharacters(in: .whitespaces),
                                                          lastName: lastName.trimmingCharacters(in: .whitespaces))
            dismiss()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func upload(_ item: PhotosPickerItem) async {
        guard let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data) else {
            error = "That photo couldn't be opened. Try another."
            return
        }
        let small = image.resized(maxSide: 600)
        guard let jpeg = small.jpegData(compressionQuality: 0.82) else { return }
        let before = photo
        photo = small
        uploading = true
        defer { uploading = false; photoItem = nil }
        do {
            let item = try await NovaAPI.uploadAvatar(jpeg)
            photoURL = URL(string: item.viewUrl)
            error = nil
        } catch {
            photo = before
            self.error = error.localizedDescription
        }
    }

    private func addPasskey() async {
        guard !passkeyAdded else {
            notice = "To remove a passkey, open the Passwords app and delete the one for Nova."
            return
        }
        passkeyBusy = true
        defer { passkeyBusy = false }
        do {
            try await PasskeyService().register()
            Preferences.passkeyOnDevice = true
            passkeyAdded = true
            notice = "Passkey added. Next time, sign in with Face ID."
            error = nil
        } catch let e as APIError where e.code == "passkey_unavailable" {
            error = "Passkeys aren't ready for Nova yet. Keep signing in with a code for now."
        } catch let e as ASAuthorizationError where e.code == .canceled {
            // The rider closed the system sheet.
        } catch {
            self.error = error.localizedDescription
        }
    }
}

enum ContactKind: String, Identifiable {
    case phone, email
    var id: String { rawValue }
}

/// Face ID, then a code sent to the new number or email, then the server swaps it in.
struct ChangeContactSheet: View {
    var kind: ContactKind
    var onDone: (User) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var step = Step.enter
    @State private var country: PhoneCountry = .current
    @State private var showCountries = false
    @State private var value = ""
    @State private var code = ""
    @State private var hint = ""
    @State private var busy = false
    @State private var error: String?
    @FocusState private var focused: Bool

    private enum Step { case enter, code }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack {
                Button("Cancel") { dismiss() }.nova(17).foregroundStyle(Nova.cobalt)
                Spacer()
            }
            Text(step == .enter ? title : "Enter your code").nova(26, .heavy, line: 30, tracking: -0.6)
            Text(step == .enter ? subtitle : "We sent a 6-digit code to \(hint.isEmpty ? display : hint).")
                .nova(15, line: 21).foregroundStyle(Nova.secondary)

            Group {
                if step == .enter {
                    if kind == .phone {
                        HStack(spacing: 10) {
                            CountryCodeButton(country: country) { showCountries = true }
                            Rectangle().fill(Nova.separator).frame(width: 1, height: 24)
                            TextField(country.exampleNational, text: Binding(
                                get: { value },
                                set: { raw in
                                    let parsed = PhoneCountry.normalizeInput(raw, current: country)
                                    country = parsed.country
                                    value = parsed.national
                                }
                            ))
                            .keyboardType(.phonePad)
                            .textContentType(.telephoneNumber)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        }
                    } else {
                        TextField("you@example.com", text: $value)
                            .keyboardType(.emailAddress)
                            .textContentType(.emailAddress)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                    }
                } else {
                    TextField("6-digit code", text: $code)
                        .keyboardType(.numberPad)
                        .textContentType(.oneTimeCode)
                        .onChange(of: code) { _, new in
                            let digits = String(new.filter(\.isNumber).prefix(6))
                            if digits != new { code = digits }
                            if digits.count == 6 { Task { await verify() } }
                        }
                }
            }
            .nova(17)
            .focused($focused)
            .padding(.horizontal, 16)
            .frame(height: 52)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(.white))

            ErrorText(message: error)
            Spacer(minLength: 0)
            Button {
                Task { if step == .enter { await send() } else { await verify() } }
            } label: {
                if busy { ProgressView().tint(.white) } else { Text(step == .enter ? "Send code" : "Confirm") }
            }
            .buttonStyle(.novaPrimary)
            .disabled(busy || (step == .enter ? !looksValid : code.count < 6))
        }
        .padding(20)
        .novaScreen(Nova.groupedBackground)
        .onAppear { focused = true }
        .sheet(isPresented: $showCountries) {
            CountryPickerSheet(selected: country) { picked in
                country = picked
                value = picked.formatNationalInput(value)
                showCountries = false
            }
        }
    }

    private var title: String { kind == .phone ? "New mobile number" : "Email for receipts" }
    private var subtitle: String {
        kind == .phone
            ? "You'll sign in with this number. Your driver sees a masked version."
            : "Nova sends receipts here. We'll check it's yours with a code."
    }

    private var normalized: String {
        if kind == .email { return value.trimmingCharacters(in: .whitespaces).lowercased() }
        return country.e164(from: value)
    }

    private var display: String { kind == .phone ? normalized.phoneDisplay : normalized }

    private var looksValid: Bool {
        kind == .phone ? country.isValidNational(value) : (value.contains("@") && value.contains("."))
    }

    private func send() async {
        busy = true
        defer { busy = false }
        if BiometricGate.available {
            guard await BiometricGate.confirm(reason: "Confirm it's you before changing your \(kind == .phone ? "number" : "email")") else { return }
        }
        do {
            let sent = kind == .phone
                ? try await NovaAPI.sendOtp(phone: normalized, purpose: .signup)
                : try await NovaAPI.sendEmailOtp(email: normalized)
            hint = sent.destinationHint ?? ""
            error = nil
            step = .code
        } catch let e as APIError where e.code == "already_registered" {
            error = kind == .phone ? "That number already has a Nova account." : "That email is already on another Nova account."
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func verify() async {
        guard !busy, code.count == 6 else { return }
        busy = true
        defer { busy = false }
        do {
            let proof: String
            if kind == .phone {
                guard case .proof(let p) = try await NovaAPI.verifyOtp(phone: normalized, code: code, purpose: .signup) else {
                    throw APIError(code: "proof_mismatch", status: 0)
                }
                proof = p
            } else {
                proof = try await NovaAPI.verifyEmailOtp(email: normalized, code: code)
            }
            let user = try await NovaAPI.verifyContact(proof: proof)
            onDone(user)
        } catch let e as APIError where e.code == "already_registered" {
            error = kind == .phone ? "That number already has a Nova account." : "That email is already on another Nova account."
            code = ""
        } catch {
            self.error = error.localizedDescription
            code = ""
        }
    }
}

extension UIImage {
    /// Scales down so the longer side is at most `maxSide` points.
    func resized(maxSide: CGFloat) -> UIImage {
        let longest = max(size.width, size.height)
        guard longest > maxSide else { return self }
        let scale = maxSide / longest
        let target = CGSize(width: size.width * scale, height: size.height * scale)
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        return UIGraphicsImageRenderer(size: target, format: format).image { _ in draw(in: CGRect(origin: .zero, size: target)) }
    }
}
