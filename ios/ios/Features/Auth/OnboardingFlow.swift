import SwiftUI

/// Welcome → onboarding pages → sign in → verify → (new accounts) profile → email code.
struct OnboardingFlow: View {
    enum Route: Hashable { case pages, signIn, verify, profile, verifyEmail }

    @Environment(AppModel.self) private var app
    @State private var path: [Route] = []
    @State private var auth = AuthModel()

    var body: some View {
        NavigationStack(path: $path) {
            WelcomeView(onStart: { path.append(.pages) }, onSignIn: { path.append(.signIn) })
                .navigationDestination(for: Route.self) { route in
                    switch route {
                    case .pages:
                        OnboardingPagesView(onBack: pop, onFinish: { path.append(.signIn) })
                    case .signIn:
                        SignInView(auth: auth, onBack: pop, onCodeSent: { path.append(.verify) })
                    case .verify:
                        VerifyView(auth: auth, onBack: pop) { outcome in
                            if outcome == .needsProfile { path.append(.profile) }
                        }
                    case .profile:
                        ProfileView(auth: auth, onBack: pop) { verifyEmail in
                            if verifyEmail { path.append(.verifyEmail) }
                        }
                    case .verifyEmail:
                        VerifyView(auth: auth, onBack: { app.authInProgress = false }) { _ in
                            app.authInProgress = false
                        }
                    }
                }
        }
    }

    private func pop() { if !path.isEmpty { path.removeLast() } }
}
