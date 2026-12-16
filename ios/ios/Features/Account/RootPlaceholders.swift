import SwiftUI

/// Activity tab root. Replaced by the full Activity screen in the account batch.
struct ActivityRootView: View {
    var body: some View {
        NavigationStack {
            ContentUnavailableView("No trips yet", systemImage: "list.bullet", description: Text("Your rides will show here."))
                .navigationTitle("Activity")
        }
    }
}

/// Account tab root. Replaced by the full Account screen in the account batch.
struct AccountRootView: View {
    @Environment(AppModel.self) private var app
    var body: some View {
        NavigationStack {
            List {
                Section { Text(app.session.user?.displayName ?? "") }
                Section { Button("Sign out", role: .destructive) { Task { await app.signOut() } } }
            }
            .navigationTitle("Account")
        }
    }
}
