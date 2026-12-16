import SwiftUI

/// Signed-in app: Home, Activity and Account in the system tab bar.
struct MainShell: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        VStack(spacing: 16) {
            Text("Kia ora, \(app.session.user?.firstName ?? "there")").nova(28, .heavy)
            Button("Sign out") { Task { await app.signOut() } }.buttonStyle(.novaGray).padding(.horizontal, 24)
        }
        .novaScreen()
    }
}
