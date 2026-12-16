import Combine
import SwiftUI

/// Canvas 6 · Enter your code. Uses the system keyboard with one-time-code AutoFill,
/// so the "From Messages" suggestion in the canvas comes from iOS itself.
struct VerifyView: View {
    @Bindable var auth: AuthModel
    var onBack: () -> Void
    var onOutcome: (AuthModel.VerifyOutcome) -> Void

    @State private var code = ""
    @State private var remaining = 30
    @State private var shake = 0
    @FocusState private var focused: Bool
    private let tick = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        AuthScaffold(onBack: onBack) {
            AuthTitle(text: "Enter your code")
            sentTo
            ZStack {
                TextField("", text: $code)
                    .keyboardType(.numberPad)
                    .textContentType(.oneTimeCode)
                    .focused($focused)
                    .foregroundStyle(.clear)
                    .tint(.clear)
                    .frame(height: 58)
                    .accessibilityLabel("Verification code")
                    .onChange(of: code) { _, new in
                        let digits = String(new.filter(\.isNumber).prefix(6))
                        if digits != new { code = digits }
                        if digits.count == 6 { submit(digits) }
                    }
                HStack(spacing: 8) {
                    ForEach(0..<6, id: \.self) { i in box(i) }
                }
                .allowsHitTesting(false)
                .modifier(Shake(amount: CGFloat(shake)))
            }
            .contentShape(Rectangle())
            .onTapGesture { focused = true }
            .padding(.top, 18)

            ErrorText(message: auth.error)
            resendRow.padding(.top, 6)
        } bottom: {
            EmptyView()
        }
        .onAppear { remaining = auth.resendIn; focused = true }
        .onReceive(tick) { _ in if remaining > 0 { remaining -= 1 } }
        .sensoryFeedback(.error, trigger: shake)
    }

    private var sentTo: some View {
        Text("\(Text("We sent 6 digits to \(auth.hint). ").foregroundStyle(Nova.secondary))\(Text("Change").foregroundStyle(Nova.cobalt))")
            .nova(17, line: 23)
            .fixedSize(horizontal: false, vertical: true)
            .onTapGesture(perform: onBack)
            .accessibilityAction(named: "Change") { onBack() }
    }

    @ViewBuilder private var resendRow: some View {
        if remaining > 0 {
            Text("Send a new code in \(remaining / 60):\(String(format: "%02d", remaining % 60))")
                .nova(15).foregroundStyle(Nova.secondary).monospacedDigit()
        } else {
            Button("Send a new code") {
                Task { await auth.resend(); remaining = auth.resendIn; code = "" }
            }
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(Nova.cobalt)
            .disabled(auth.busy)
        }
    }

    private func box(_ i: Int) -> some View {
        let chars = Array(code)
        let active = focused && (i == chars.count || (i == 5 && chars.count == 6))
        return Text(i < chars.count ? String(chars[i]) : "")
            .font(.system(size: 26, weight: .bold))
            .frame(maxWidth: .infinity).frame(height: 58)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Nova.field))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(active ? Nova.cobalt : .clear, lineWidth: 2))
    }

    private func submit(_ digits: String) {
        guard !auth.busy else { return }
        Task {
            let outcome = await auth.verify(code: digits)
            if outcome == .failed {
                withAnimation(.default) { shake += 1 }
                code = ""
            } else {
                onOutcome(outcome)
            }
        }
    }
}

/// Horizontal shake for a wrong code.
struct Shake: GeometryEffect {
    var amount: CGFloat
    var animatableData: CGFloat {
        get { amount }
        set { amount = newValue }
    }
    func effectValue(size: CGSize) -> ProjectionTransform {
        ProjectionTransform(CGAffineTransform(translationX: 8 * sin(amount * .pi * 4), y: 0))
    }
}
