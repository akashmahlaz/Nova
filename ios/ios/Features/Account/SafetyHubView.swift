import SwiftUI

/// Safety from the Account tab, outside a ride. Uses the Safety sheet's parts (canvas: SafetySheet).
struct SafetyHubView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.routeNav) private var nav
    @State private var rideCheck = Preferences.rideCheck
    @State private var afterNine = Preferences.shareAfterNine
    @State private var contacts: [EmergencyContact] = []
    @State private var sosId: String?
    @State private var reporting = false
    @State private var error: String?

    var body: some View {
        AccountPage(title: "Safety") {
            Button { Task { await callEmergency() } } label: {
                HStack(spacing: 12) {
                    Image(systemName: "phone.fill").font(.system(size: 17))
                        .frame(width: 38, height: 38).background(Circle().fill(.white.opacity(0.2)))
                    VStack(alignment: .leading, spacing: 0) {
                        Text("Call 111").nova(17, .bold)
                        Text("Nova's safety team sees where you are").nova(13)
                    }
                    Spacer(minLength: 0)
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 18)
                .frame(minHeight: 64)
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(RideColors.red))
            }

            GroupCard {
                NavigationLink(value: AccountRoute.contacts) {
                    SheetRow(systemImage: "person.2", title: "Emergency contacts",
                             subtitle: contacts.isEmpty ? "Add someone who looks out for you" : contacts.map(\.name).joined(separator: ", ")) { Chevron() }
                }
                SheetRow(systemImage: "exclamationmark", title: "Ride check", subtitle: "We check in if your car stops for a long time") {
                    CanvasToggle(isOn: $rideCheck, label: "Ride check")
                }
                SheetRow(systemImage: "moon", title: "Share rides after 9 PM", subtitle: "Offer to share every late ride") {
                    CanvasToggle(isOn: $afterNine, label: "Share rides after 9 PM")
                }
                Button { Task { await report() } } label: {
                    SheetRow(systemImage: "message", title: "Report a safety issue", subtitle: "Reach the Nova safety team", divider: false) {
                        if reporting { ProgressView() } else { Chevron() }
                    }
                }
                .disabled(reporting)
            }
            if sosId != nil {
                Button("I'm safe now") { Task { await markSafe() } }.buttonStyle(.novaText).frame(maxWidth: .infinity)
            }
            ErrorText(message: error)
            GroupFootnote(text: "On a ride, the Safety button on the map shows your trip PIN, your live location and the car's plate.")
        }
        .buttonStyle(.plain)
        .task { contacts = (try? await NovaAPI.emergencyContacts()) ?? [] }
        .onChange(of: rideCheck) { _, on in Preferences.rideCheck = on }
        .onChange(of: afterNine) { _, on in Preferences.shareAfterNine = on }
    }

    private func callEmergency() async {
        Dialer.call("111")
        if sosId == nil, let sos = try? await NovaAPI.sos(rideId: nil, at: app.location.point) { sosId = sos.id }
    }

    private func markSafe() async {
        guard let id = sosId else { return }
        try? await NovaAPI.markSafe(id)
        sosId = nil
    }

    private func report() async {
        reporting = true
        defer { reporting = false }
        do {
            let t = try await NovaAPI.createTicket(rideId: nil, category: "safety", subject: "Safety issue", message: nil)
            nav.push(.support(t.id, "Safety"))
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// Default ride preferences: saved on the account (quiet, wheelchair) or ticked on every booking.
struct RidePreferencesView: View {
    @State private var settings: RiderSettings?
    @State private var notes = Set(Preferences.defaultNoteIds)
    @State private var error: String?

    var body: some View {
        AccountPage(title: "Ride preferences") {
            GroupCard {
                SheetRow(systemImage: "speaker.slash", title: "Quiet ride", subtitle: "Your driver sees this before pickup",
                         tileFill: Nova.fill, tileInk: .black) {
                    CanvasToggle(isOn: setting(\.quietRide), label: "Quiet ride")
                }
                SheetRow(systemImage: "figure.roll", title: "Wheelchair-accessible car", subtitle: "Only accessible cars are offered your rides",
                         tileFill: Nova.fill, tileInk: .black) {
                    CanvasToggle(isOn: setting(\.wheelchairAccess), label: "Wheelchair-accessible car")
                }
                ForEach([RideNote.bags, .cool]) { note in
                    SheetRow(systemImage: note.systemImage, title: note.title, subtitle: "We message your driver when they accept",
                             divider: note != .cool, tileFill: Nova.fill, tileInk: .black) {
                        CanvasToggle(isOn: noteBinding(note), label: note.title)
                    }
                }
            }
            .disabled(settings == nil)
            ErrorText(message: error)
            GroupFootnote(text: "You can change these on any ride before you book.")
        }
        .task {
            do { settings = try await NovaAPI.settings() } catch { self.error = error.localizedDescription }
        }
    }

    private func setting(_ key: WritableKeyPath<RiderSettings, Bool>) -> Binding<Bool> {
        Binding(get: { settings?[keyPath: key] ?? false }, set: { on in
            guard var s = settings else { return }
            let old = s
            s[keyPath: key] = on
            settings = s
            if key == \RiderSettings.quietRide {
                if on { notes.insert(RideNote.quiet.rawValue) } else { notes.remove(RideNote.quiet.rawValue) }
                saveNotes()
            }
            Task {
                do { settings = try await NovaAPI.saveSettings(s); error = nil }
                catch { settings = old; self.error = error.localizedDescription }
            }
        })
    }

    private func noteBinding(_ note: RideNote) -> Binding<Bool> {
        Binding(get: { notes.contains(note.rawValue) }, set: { on in
            if on { notes.insert(note.rawValue) } else { notes.remove(note.rawValue) }
            saveNotes()
        })
    }

    private func saveNotes() {
        Preferences.defaultNoteIds = Array(notes).sorted()
        let booking = BookingModel.shared
        if booking.path.isEmpty { booking.notes = BookingModel.defaultNoteSet }
    }
}
