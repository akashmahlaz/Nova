import SwiftUI

/// Account tab (canvas: Account).
struct AccountRootView: View {
    @Environment(AppModel.self) private var app
    @State private var path = NavigationPath()
    @State private var contacts: [EmergencyContact] = []
    @State private var settings: RiderSettings?
    @State private var businessTicket: String?
    @State private var error: String?

    var body: some View {
        NavigationStack(path: $path) {
            TabPage(title: "Account") {
                profileCard
                tiles
                GroupCard {
                    NavigationLink(value: AccountRoute.places) {
                        PlainRow(systemImage: "mappin", title: "Saved places")
                    }
                    NavigationLink(value: AccountRoute.contacts) {
                        PlainRow(systemImage: "person.2", title: "Emergency contacts", subtitle: contactsLine)
                    }
                    NavigationLink(value: AccountRoute.ridePreferences) {
                        PlainRow(systemImage: "speaker.slash", title: "Ride preferences", subtitle: prefsLine)
                    }
                    NavigationLink(value: AccountRoute.settings) {
                        PlainRow(systemImage: "bell", title: "Notifications and Live Activities")
                    }
                    NavigationLink(value: AccountRoute.settings) {
                        PlainRow(systemImage: "lock", title: "Privacy and data", divider: false)
                    }
                }
                GroupCard {
                    Button { Task { await openBusiness() } } label: {
                        PlainRow(systemImage: "briefcase", title: "Nova for Business", subtitle: NovaCompany.businessOffer)
                    }
                    ShareLink(item: URL(string: NovaCompany.inviteLink)!,
                              message: Text("I ride with Nova. Get the app here:")) {
                        PlainRow(systemImage: "gift", title: "Invite friends", subtitle: NovaCompany.referralOffer, divider: false)
                    }
                }
                ErrorText(message: error)
                Button("Sign out") { Task { await app.signOut() } }
                    .buttonStyle(.novaText)
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.plain)
            .navigationDestination(for: AccountRoute.self) { AccountDestination(route: $0) }
            .navigationDestination(for: BookingRoute.self) { BookingDestination(route: $0) }
        }
        .environment(\.routeNav, navigator)
        .task { await load() }
    }

    private var navigator: RouteNavigator {
        let path = $path
        return RouteNavigator(push: { path.wrappedValue.append($0) }, finish: { path.wrappedValue = NavigationPath() })
    }

    private var profileCard: some View {
        let user = app.session.user
        let name = user?.firstName ?? user?.displayName ?? ""
        return HStack(spacing: 14) {
            InitialAvatar(name: name.isEmpty ? "?" : name, size: 60)
            VStack(alignment: .leading, spacing: 0) {
                Text(name.isEmpty ? "Your profile" : name).nova(22, .bold)
                if let phone = user?.phoneE164 { Text(phone.phoneDisplay).nova(13).foregroundStyle(Nova.secondary) }
            }
            Spacer(minLength: 0)
            NavigationLink(value: AccountRoute.profile) {
                Text("Edit").nova(15, .semibold).foregroundStyle(Nova.cobalt)
            }
        }
        .padding(16)
        .whiteCard(radius: 24)
    }

    private var tiles: some View {
        HStack(spacing: 8) {
            tile("Wallet", "creditcard", .wallet)
            tile("Safety", "checkmark.shield", .safety)
            tile("Help", "questionmark.circle", .help)
        }
    }

    private func tile(_ title: String, _ icon: String, _ route: AccountRoute) -> some View {
        NavigationLink(value: route) {
            VStack(alignment: .leading, spacing: 4) {
                Image(systemName: icon).font(.system(size: 20, weight: .medium)).foregroundStyle(Nova.cobalt)
                Text(title).nova(15, .semibold).foregroundStyle(.black)
            }
            .padding(.horizontal, 14)
            .frame(maxWidth: .infinity, minHeight: 76, alignment: .leading)
            .whiteCard(radius: 20)
        }
    }

    private var contactsLine: String? {
        contacts.isEmpty ? "Add someone who looks out for you" : contacts.map(\.name).joined(separator: ", ")
    }

    private var prefsLine: String? {
        guard let s = settings else { return nil }
        var parts: [String] = []
        if s.quietRide { parts.append("Quiet ride") }
        if s.wheelchairAccess { parts.append("Wheelchair access") }
        if !BookingModel.shared.defaultNotes.isEmpty {
            parts += BookingModel.shared.defaultNotes.filter { $0 != .quiet }.map(\.title)
        }
        return parts.isEmpty ? "None set" : parts.joined(separator: ", ")
    }

    private func load() async {
        async let c = try? NovaAPI.emergencyContacts()
        async let s = try? NovaAPI.settings()
        contacts = await c ?? contacts
        settings = await s ?? settings
    }

    /// Nova for Business starts as a conversation with Nova support.
    private func openBusiness() async {
        error = nil
        do {
            let id: String
            if let businessTicket { id = businessTicket } else {
                let t = try await NovaAPI.createTicket(rideId: nil, category: "account", subject: "Nova for Business", message: nil)
                businessTicket = t.id
                id = t.id
            }
            path.append(BookingRoute.support(id, "Nova for Business"))
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// The screen for an account route, shared by the Account and Activity stacks.
struct AccountDestination: View {
    var route: AccountRoute
    var body: some View {
        switch route {
        case .wallet: WalletView()
        case .places: PlacesView()
        case .contacts: EmergencyContactsView()
        case .settings: SettingsView()
        case .help: HelpView()
        case .profile: EditProfileView()
        case .deleteAccount: DeleteAccountView()
        case .safety: SafetyHubView()
        case .ridePreferences: RidePreferencesView()
        }
    }
}
