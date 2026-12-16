import SwiftUI

enum MainTab: Hashable { case home, activity, account }

/// Signed-in app: Home, Activity and Account in the system Liquid Glass tab bar (canvas: Main).
struct MainShell: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        @Bindable var app = app
        TabView(selection: $app.tab) {
            Tab("Home", systemImage: "house", value: MainTab.home) {
                HomeView()
            }
            Tab("Activity", systemImage: "list.bullet", value: MainTab.activity) {
                ActivityRootView()
            }
            Tab("Account", systemImage: "person", value: MainTab.account) {
                AccountRootView()
            }
        }
        .tint(.black)
        .task { await app.refresh() }
    }
}
