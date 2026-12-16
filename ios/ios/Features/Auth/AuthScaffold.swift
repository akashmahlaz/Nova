import SwiftUI

/// Shared layout for sign-in screens: glass back button, header block at canvas top 120,
/// actions pinned 40pt from the bottom.
struct AuthScaffold<Header: View, Bottom: View>: View {
    var onBack: (() -> Void)?
    @ViewBuilder var header: Header
    @ViewBuilder var bottom: Bottom

    var body: some View {
        ZStack(alignment: .top) {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) { header }
                    .padding(.horizontal, 24)
                    .padding(.top, 62)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .scrollBounceBehavior(.basedOnSize)
            .scrollDismissesKeyboard(.interactively)

            if let onBack {
                HStack {
                    GlassCircleButton(systemImage: "chevron.left", label: "Back", action: onBack)
                    Spacer()
                }
                .padding(.horizontal, 16)
            }
        }
        .safeAreaInset(edge: .bottom) {
            VStack(spacing: 12) { bottom }
                .padding(.horizontal, 24)
                .padding(.bottom, ScreenInsets.bottom)
                .background(.white)
        }
        .novaScreen()
    }
}

struct AuthTitle: View {
    var text: String
    var body: some View {
        Text(text)
            .nova(32, .heavy, line: 38, tracking: -0.8)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityAddTraits(.isHeader)
    }
}

struct AuthBody: View {
    var text: String
    var body: some View {
        Text(text).nova(17, line: 23).foregroundStyle(Nova.secondary).fixedSize(horizontal: false, vertical: true)
    }
}
