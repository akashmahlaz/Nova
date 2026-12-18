import Contacts
import ContactsUI
import SwiftUI
import UIKit

/// People who get a text with the driver, car and live location (canvas: EmergencyContacts).
struct EmergencyContactsView: View {
    @State private var contacts: [EmergencyContact] = []
    @State private var nightIds = Set(Preferences.nightContactIds)
    @State private var afterNine = Preferences.shareAfterNine
    @State private var rideCheckAlerts = Preferences.rideCheckAlertsContacts
    @State private var picking = false
    @State private var selected: EmergencyContact?
    @State private var busy = false
    @State private var error: String?

    static let maxContacts = 5

    var body: some View {
        AccountPage(title: "Emergency contacts") {
            VStack(alignment: .leading, spacing: 4) {
                Text("People who look out for you").nova(26, .heavy, line: 30, tracking: -0.6)
                Text("They get a text with your driver, car and live location. They don't need the app.")
                    .nova(15, line: 21).foregroundStyle(Nova.secondary)
            }

            GroupCard {
                ForEach(Array(contacts.enumerated()), id: \.element.id) { i, c in
                    Button { selected = c } label: { row(c, index: i) }
                        .buttonStyle(.plain)
                }
                if contacts.count < Self.maxContacts {
                    Button { picking = true } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "plus").font(.system(size: 20, weight: .medium)).frame(width: 40)
                            Text("Add from Contacts").nova(17)
                            Spacer(minLength: 0)
                            if busy { ProgressView() }
                        }
                        .foregroundStyle(Nova.cobalt)
                        .padding(.horizontal, 16)
                        .frame(minHeight: 52)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .disabled(busy)
                }
            }

            GroupCaption(text: "When to share")
            GroupCard {
                SheetRow(systemImage: "clock", title: "Share rides after 9 PM", subtitle: nightSubtitle,
                         tileFill: Nova.cobalt, tileInk: .white) {
                    CanvasToggle(isOn: $afterNine, label: "Share rides after 9 PM")
                }
                SheetRow(systemImage: "checkmark.shield", title: "Tell them if Ride check can't reach me",
                         subtitle: "After an unexpected long stop", divider: false,
                         tileFill: RideColors.toggleOn, tileInk: .white) {
                    CanvasToggle(isOn: $rideCheckAlerts, label: "Tell them if Ride check can't reach me")
                }
            }

            ErrorText(message: error)
            GroupFootnote(text: "Up to \(Self.maxContacts) contacts. In danger now? Call 111 from the Safety button.", centered: true)
        }
        .task { await load() }
        .onChange(of: afterNine) { _, on in Preferences.shareAfterNine = on }
        .onChange(of: rideCheckAlerts) { _, on in Preferences.rideCheckAlertsContacts = on }
        .onChange(of: nightIds) { _, ids in Preferences.nightContactIds = Array(ids) }
        .sheet(isPresented: $picking) {
            ContactPicker { name, phone in Task { await add(name: name, phone: phone) } }
                .ignoresSafeArea()
        }
        .confirmationDialog(selected?.name ?? "", isPresented: Binding(get: { selected != nil }, set: { if !$0 { selected = nil } }),
                            titleVisibility: .visible, presenting: selected) { c in
            Button(nightIds.contains(c.id) ? "Stop sharing rides after 9 PM" : "Share every ride after 9 PM") {
                if nightIds.contains(c.id) { nightIds.remove(c.id) } else { nightIds.insert(c.id) }
            }
            Button("Remove", role: .destructive) { Task { await remove(c) } }
        }
    }

    // MARK: Rows

    private func row(_ c: EmergencyContact, index: Int) -> some View {
        let palette = Self.palette[index % Self.palette.count]
        let rule = nightIds.contains(c.id) ? "Gets every ride after 9 PM" : "Only when you share"
        return HStack(spacing: 12) {
            Text(String(c.name.prefix(1)).uppercased()).nova(16, .bold)
                .foregroundStyle(palette.ink)
                .frame(width: 40, height: 40).background(Circle().fill(palette.fill))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text(c.name).nova(17)
                Text("\(c.phone.masked) · \(rule)").nova(13).foregroundStyle(Nova.secondary).lineLimit(1)
            }
            .frame(maxWidth: .infinity, minHeight: 62, alignment: .leading)
            .overlay(alignment: .bottom) { Hairline() }
        }
        .padding(.horizontal, 16)
        .foregroundStyle(.black)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityHint("Change sharing or remove")
    }

    private var nightSubtitle: String {
        let names = contacts.filter { nightIds.contains($0.id) }.map(\.name)
        if names.isEmpty { return contacts.isEmpty ? "Add a contact first" : "Pick who gets them below" }
        return "With \(ListFormatter.localizedString(byJoining: names)), automatically"
    }

    static let palette: [(fill: Color, ink: Color)] = [
        (Color(hex: 0xFFE3EC), Color(hex: 0x8A1C45)),
        (Color(hex: 0xDFF5E6), Color(hex: 0x1E5F35)),
        (Nova.avatar, Nova.onTint),
        (AmberColors.soft, AmberColors.text),
        (Color(hex: 0xE8E3FF), Color(hex: 0x3D2A8A)),
    ]

    // MARK: Actions

    private func load() async {
        do {
            contacts = try await NovaAPI.emergencyContacts()
            nightIds.formIntersection(contacts.map(\.id))
            error = nil
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func add(name: String, phone: String) async {
        guard contacts.count < Self.maxContacts else { return }
        busy = true
        defer { busy = false }
        let normalized = PhoneCountry.normalizeContactPhone(phone)
        do {
            let c = try await NovaAPI.addEmergencyContact(name: name, phone: normalized, relationship: nil)
            contacts.append(c)
            if contacts.count == 1 { nightIds.insert(c.id) }
            error = nil
        } catch let e as APIError where e.code == "invalid_phone" {
            error = "\(name)'s number doesn't look like a mobile number. Pick a contact with a full number, like \(PhoneCountry.current.exampleInternational)."
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func remove(_ c: EmergencyContact) async {
        do {
            try await NovaAPI.deleteEmergencyContact(c.id)
            contacts.removeAll { $0.id == c.id }
            nightIds.remove(c.id)
        } catch {
            self.error = error.localizedDescription
        }
    }
}

private extension String {
    /// "+64270000931" → "+64 27 ··· 0931", "+919876543210" → "+91 98 ··· 3210"
    var masked: String {
        let shown = phoneDisplay
        let parts = shown.split(separator: " ")
        if parts.count >= 2 { return "\(parts[0]) \(parts[1].prefix(2)) ··· \(String(shown.suffix(4)))" }
        return "··· " + String(shown.suffix(4))
    }
}

/// System contact picker; returns a name and the chosen phone number. Needs no Contacts permission.
struct ContactPicker: UIViewControllerRepresentable {
    var onPick: (String, String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onPick: onPick) }

    func makeUIViewController(context: Context) -> CNContactPickerViewController {
        let vc = CNContactPickerViewController()
        vc.delegate = context.coordinator
        vc.displayedPropertyKeys = [CNContactPhoneNumbersKey]
        vc.predicateForEnablingContact = NSPredicate(format: "phoneNumbers.@count > 0")
        vc.predicateForSelectionOfContact = NSPredicate(format: "phoneNumbers.@count == 1")
        return vc
    }

    func updateUIViewController(_ vc: CNContactPickerViewController, context: Context) {}

    final class Coordinator: NSObject, CNContactPickerDelegate {
        let onPick: (String, String) -> Void
        init(onPick: @escaping (String, String) -> Void) { self.onPick = onPick }

        func contactPicker(_ picker: CNContactPickerViewController, didSelect contact: CNContact) {
            guard let number = contact.phoneNumbers.first?.value.stringValue else { return }
            onPick(Self.name(contact), number)
        }

        func contactPicker(_ picker: CNContactPickerViewController, didSelect property: CNContactProperty) {
            guard let number = (property.value as? CNPhoneNumber)?.stringValue else { return }
            onPick(Self.name(property.contact), number)
        }

        static func name(_ c: CNContact) -> String {
            let n = CNContactFormatter.string(from: c, style: .fullName) ?? c.givenName
            return n.isEmpty ? "Contact" : n
        }
    }
}
