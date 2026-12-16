import CoreLocation
import SwiftUI

/// Ride finished: what it cost, rating and tip (canvas: TripEnd).
struct TripEndView: View {
    var ride: Ride

    @State private var booking = BookingModel.shared
    @State private var stars = 0
    @State private var tags: Set<String> = []
    @State private var tipCents: Int?
    @State private var askOther = false
    @State private var otherText = ""
    @State private var sending = false
    @State private var error: String?

    private let goodTags = ["Smooth driving", "Great chat", "Clean car", "Easy pickup"]
    private let tipChoices = [200, 300, 500]

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                HStack {
                    Spacer()
                    Button { Task { await done() } } label: {
                        if sending { ProgressView() } else { Text("Done") }
                    }
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(.black)
                    .padding(.horizontal, 18)
                    .frame(height: 44)
                    .background(Capsule().fill(Nova.fill))
                    .disabled(sending)
                }

                VStack(spacing: 8) {
                    Image(systemName: "checkmark").font(.system(size: 28, weight: .bold))
                        .foregroundStyle(Color(hex: 0x0B4D27))
                        .frame(width: 64, height: 64)
                        .background(Circle().fill(Color(hex: 0xB7F1CC)))
                        .accessibilityHidden(true)
                    Text("You've arrived").nova(30, .heavy, tracking: -0.6)
                    Text(subline).nova(15).foregroundStyle(Nova.secondary)
                }
                .multilineTextAlignment(.center)

                Button { booking.path.append(.receipt(ride.id)) } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 0) {
                            Text("Charged to \(ride.paymentText)").nova(13).foregroundStyle(Nova.secondary)
                            Text(ride.totalCents.dollars).nova(24, .heavy)
                        }
                        Spacer()
                        HStack(spacing: 4) {
                            Text("Receipt")
                            Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold))
                        }
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(Nova.cobalt)
                    }
                    .foregroundStyle(.black)
                    .padding(.horizontal, 16).padding(.vertical, 14)
                    .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Nova.field))
                }
                .buttonStyle(.plain)

                VStack(spacing: 12) {
                    Text("How was your ride with \(ride.driverName)?").nova(17, .semibold).multilineTextAlignment(.center)
                    StarRow(value: stars, size: 34, cell: 48) { pick($0) }
                        .accessibilityElement(children: .contain)
                        .accessibilityLabel("Rating")
                    if stars >= 4 {
                        WrapLayout(spacing: 8) {
                            ForEach(goodTags, id: \.self) { t in
                                TagChip(title: t, on: tags.contains(t)) { toggle(t) }
                            }
                        }
                        .transition(.opacity)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 16).padding(.vertical, 14)
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Nova.field))

                VStack(alignment: .leading, spacing: 10) {
                    Text("Add a tip for \(ride.driverName)").nova(17, .semibold)
                    HStack(spacing: 6) {
                        ForEach(tipChoices, id: \.self) { c in
                            tipButton(title: "$\(c / 100)", on: tipCents == c) { tipCents = tipCents == c ? nil : c }
                        }
                        tipButton(title: otherTitle, on: tipCents.map { !tipChoices.contains($0) } ?? false) {
                            otherText = ""
                            askOther = true
                        }
                    }
                    Text("Your tip is added to the payment for this ride and goes to \(ride.driverName).")
                        .nova(13).foregroundStyle(Nova.secondary)
                }
                .padding(.horizontal, 16).padding(.vertical, 14)
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Nova.field))

                ErrorText(message: error)
            }
            .padding(.horizontal, 20)
            .padding(.top, 4)
            .padding(.bottom, 32)
            .animation(.smooth, value: stars)
        }
        .scrollBounceBehavior(.basedOnSize)
        .novaScreen()
        .overlay { PaymentDueOverlay(ride: ride) }
        .alert("Tip amount", isPresented: $askOther) {
            TextField("Amount in dollars", text: $otherText).keyboardType(.decimalPad)
            Button("Cancel", role: .cancel) {}
            Button("Add tip") { setOther() }
        } message: {
            Text("Up to \(ride.totalCents.dollars), the cost of this ride.")
        }
    }

    private var subline: String {
        var parts = [ride.dropoffTitle]
        if let end = ride.endedAt { parts.append(end.clock) }
        if let m = ride.tripMinutes { parts.append("\(m) min with \(ride.driverName)") }
        return parts.joined(separator: " · ")
    }

    private var otherTitle: String {
        if let t = tipCents, !tipChoices.contains(t) { return t.dollars }
        return "Other"
    }

    private func tipButton(title: String, on: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(on ? .white : .black)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(Capsule().fill(on ? Color.black : .white))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private func pick(_ n: Int) {
        stars = n
        if n <= 3 {
            booking.path.append(.lowRating(ride.id, n))
        }
    }

    private func toggle(_ t: String) {
        if tags.contains(t) { tags.remove(t) } else { tags.insert(t) }
    }

    private func setOther() {
        let cleaned = otherText.replacingOccurrences(of: "$", with: "").replacingOccurrences(of: ",", with: ".")
        guard let value = Double(cleaned), value > 0 else { return }
        let cents = Int((value * 100).rounded())
        tipCents = min(cents, ride.totalCents)
    }

    /// Sends the rating and tip when there is one, then goes home.
    private func done() async {
        if tipCents != nil && stars == 0 {
            error = "Pick a star rating to send your tip."
            return
        }
        if stars >= 4 {
            sending = true
            error = nil
            defer { sending = false }
            let rating = RideRating(stars: stars, tags: Array(tags), comment: nil, tipCents: tipCents)
            do {
                try await NovaAPI.rate(ride.id, rating)
                if let tip = tipCents { TipMemory.remember(tip, for: ride.id) }
            } catch {
                self.error = error.localizedDescription
                return
            }
        }
        booking.reset()
    }
}
