import Observation
import CoreLocation
import SwiftUI

/// Loads a ride for the after-ride screens.
@Observable
final class RideLoader {
    var ride: Ride?
    var error: String?
    func load(_ id: String) async {
        error = nil
        do { ride = try await NovaAPI.ride(id) } catch { self.error = error.localizedDescription }
    }
}

// MARK: - Low rating

/// 1 to 3 stars: what went wrong (canvas: LowRating).
struct LowRatingView: View {
    var rideId: String
    @State var stars: Int

    init(rideId: String, stars: Int) {
        self.rideId = rideId
        _stars = State(initialValue: stars)
    }

    @Environment(\.routeNav) private var nav
    @Environment(\.dismiss) private var dismiss
    @State private var picked: Set<String> = []
    @State private var comment = ""
    @State private var sending = false
    @State private var error: String?

    private let reasons = ["Unsafe driving", "Took a long route", "Car not clean", "Rude or unkind", "Hard to find", "Fare looks wrong"]

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                GreyPageHeader(title: "Rate your ride", onBack: { dismiss() })
                VStack(spacing: 4) {
                    StarRow(value: stars, size: 32, cell: 44) { stars = $0 }
                    Text("Sorry it wasn't a good ride").nova(22, .heavy, line: 25, tracking: -0.6)
                    Text("What went wrong? Pick any that apply.").nova(15).foregroundStyle(Nova.secondary)
                }
                .multilineTextAlignment(.center)
                WrapLayout(spacing: 8) {
                    ForEach(reasons, id: \.self) { r in
                        TagChip(title: r, on: picked.contains(r), height: 36, whiteOff: true) {
                            if picked.contains(r) { picked.remove(r) } else { picked.insert(r) }
                        }
                    }
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text("Tell us more (optional)").nova(13).foregroundStyle(Nova.secondary)
                    TextField("", text: $comment, axis: .vertical)
                        .font(.system(size: 17))
                        .lineLimit(2...6)
                        .accessibilityLabel("Tell us more")
                }
                .padding(.horizontal, 16).padding(.vertical, 12)
                .frame(maxWidth: .infinity, minHeight: 84, alignment: .topLeading)
                .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(.white))

                Button { Task { await reportSafety() } } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "checkmark.shield").font(.system(size: 22)).foregroundStyle(RideColors.red)
                        VStack(alignment: .leading, spacing: 0) {
                            Text("Felt unsafe?").nova(16, .semibold).foregroundStyle(RideColors.red)
                            Text("Report it to the Nova safety team").nova(13).foregroundStyle(Nova.tertiary)
                        }
                        Spacer()
                        Image(systemName: "chevron.right").font(.system(size: 14, weight: .semibold)).foregroundStyle(RideColors.red)
                    }
                    .padding(.horizontal, 14).padding(.vertical, 12)
                    .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(RideColors.redSoft))
                }
                .buttonStyle(.plain)

                ErrorText(message: error)
                Button { Task { await send() } } label: {
                    if sending { ProgressView().tint(.white) } else { Text("Send feedback") }
                }
                .buttonStyle(.novaPrimary)
                .disabled(sending)
                Text("Your feedback goes to the Nova team, who look into every low rating.")
                    .nova(13, line: 18).foregroundStyle(Nova.secondary).multilineTextAlignment(.center)
            }
            .padding(.horizontal, 16)
            .padding(.top, 2)
            .padding(.bottom, 32)
        }
        .novaScreen(Nova.groupedBackground)
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden()
    }

    private func send() async {
        sending = true
        error = nil
        defer { sending = false }
        let note = comment.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            try await NovaAPI.rate(rideId, RideRating(stars: stars, tags: Array(picked), comment: note.isEmpty ? nil : note, tipCents: nil))
            nav.finish()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func reportSafety() async {
        do {
            let t = try await NovaAPI.createTicket(rideId: rideId, category: "safety", subject: "Felt unsafe on a ride",
                                                   message: comment.isEmpty ? nil : comment)
            nav.push(.support(t.id, "Safety"))
        } catch {
            self.error = error.localizedDescription
        }
    }
}

// MARK: - Fare review

/// Question a charge (canvas: FareReview).
struct FareReviewView: View {
    var rideId: String
    @Environment(\.routeNav) private var nav
    @Environment(\.dismiss) private var dismiss
    @State private var loader = RideLoader()
    @State private var reason: String?
    @State private var sending = false
    @State private var error: String?

    private let reasons = ["Charged more than the quote", "The driver took a longer route", "Charged a cancellation or waiting fee", "Charged twice", "Something else"]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                GreyPageHeader(title: "Fare review", onBack: { dismiss() })
                VStack(alignment: .leading, spacing: 4) {
                    Text("What's wrong with the fare?").nova(24, .heavy, line: 27, tracking: -0.6)
                    if let r = loader.ride {
                        Text("Ride to \(r.dropoffTitle) · \(r.totalCents.dollars)").nova(15).foregroundStyle(Nova.secondary)
                    }
                }
                if let r = loader.ride {
                    RouteMapCard(ride: r, height: 150)
                        .overlay(alignment: .bottomLeading) {
                            Text("Quoted route").font(.system(size: 14, weight: .medium)).foregroundStyle(Nova.cobalt)
                                .padding(.horizontal, 12).frame(height: 28)
                                .background(Capsule().fill(.white))
                                .padding(10)
                        }
                }
                VStack(spacing: 0) {
                    ForEach(Array(reasons.enumerated()), id: \.offset) { i, r in
                        radioRow(r, last: i == reasons.count - 1)
                    }
                }
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))

                ErrorText(message: error ?? loader.error)
                Button { Task { await send() } } label: {
                    if sending { ProgressView().tint(.white) } else { Text("Send for review") }
                }
                .buttonStyle(.novaPrimary)
                .disabled(reason == nil || sending)
                Text("Nova Support replies in this app. Refunds go back to the way you paid.")
                    .nova(13, line: 18).foregroundStyle(Nova.secondary)
                    .multilineTextAlignment(.center).frame(maxWidth: .infinity)
            }
            .padding(.horizontal, 16)
            .padding(.top, 2)
            .padding(.bottom, 32)
        }
        .novaScreen(Nova.groupedBackground)
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden()
        .task { await loader.load(rideId) }
    }

    private func radioRow(_ r: String, last: Bool) -> some View {
        let on = reason == r
        return Button { reason = r } label: {
            HStack(spacing: 12) {
                ZStack {
                    Circle().stroke(on ? Nova.cobalt : Color(hex: 0xC7C7CC), lineWidth: 2).frame(width: 22, height: 22)
                    if on { Circle().fill(Nova.cobalt).frame(width: 12, height: 12) }
                }
                .frame(width: 24, height: 24)
                Text(r).nova(17)
                    .frame(maxWidth: .infinity, minHeight: 50, alignment: .leading)
                    .overlay(alignment: .bottom) {
                        if !last { Rectangle().fill(Nova.separator).frame(height: 0.5) }
                    }
            }
            .foregroundStyle(.black)
            .padding(.leading, 16)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }

    private func send() async {
        guard let reason else { return }
        sending = true
        error = nil
        defer { sending = false }
        var details = "Fare review: \(reason)."
        if let r = loader.ride {
            details += " Ride to \(r.dropoffTitle), charged \(r.totalCents.dollars)"
            if let up = r.upfrontFareCents, up != r.totalCents { details += ", quoted \(up.dollars)" }
            details += "."
        }
        do {
            let t = try await NovaAPI.createTicket(rideId: rideId, category: "fare", subject: reason, message: details)
            nav.push(.support(t.id, "Fare review"))
        } catch {
            self.error = error.localizedDescription
        }
    }
}

// MARK: - Lost item

/// Report something left in the car (canvas: LostItem).
struct LostItemView: View {
    var rideId: String
    @Environment(AppModel.self) private var app
    @Environment(\.routeNav) private var nav
    @Environment(\.dismiss) private var dismiss
    @State private var loader = RideLoader()
    @State private var kind = "bag"
    @State private var details = ""
    @State private var sending = false
    @State private var error: String?

    private let kinds: [(id: String, title: String, icon: String)] = [
        ("phone", "Phone", "phone"), ("wallet", "Wallet", "creditcard"), ("bag", "Bag", "bag"),
        ("keys", "Keys", "key"), ("other", "Other", "ellipsis"),
    ]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                GreyPageHeader(title: "Lost item", onBack: { dismiss() })
                VStack(alignment: .leading, spacing: 4) {
                    Text("Left something behind?").nova(26, .heavy, line: 30, tracking: -0.6)
                    Text("We'll put you in touch with your driver.").nova(15).foregroundStyle(Nova.secondary)
                }
                if let r = loader.ride { rideCard(r) }
                Text("WHAT DID YOU LEAVE?").nova(13, .semibold, tracking: 0.2).foregroundStyle(Nova.secondary).padding(.horizontal, 4)
                HStack(spacing: 6) {
                    ForEach(kinds.indices, id: \.self) { i in kindTile(kinds[i]) }
                }
                VStack(spacing: 0) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Describe it").nova(13).foregroundStyle(Nova.secondary)
                        TextField("Colour, brand, where you sat", text: $details, axis: .vertical)
                            .font(.system(size: 17)).lineLimit(1...4)
                    }
                    .padding(.horizontal, 16).padding(.vertical, 8)
                    .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                    Rectangle().fill(Nova.separator).frame(height: 0.5).padding(.leading, 16)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Nova Support can reach you on").nova(13).foregroundStyle(Nova.secondary)
                        Text("\(app.session.user?.phoneE164?.phoneDisplay ?? "your account number") (kept private)").nova(17)
                    }
                    .padding(.horizontal, 16).padding(.vertical, 8)
                    .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                }
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))

                ErrorText(message: error ?? loader.error)
                Button { Task { await send() } } label: {
                    if sending { ProgressView().tint(.white) } else {
                        IconLabel(title: "Contact \(loader.ride?.driver?.firstName ?? "your driver")", systemImage: "phone.fill")
                    }
                }
                .buttonStyle(.novaPrimary)
                .disabled(sending || details.trimmingCharacters(in: .whitespaces).isEmpty)
                Text("We pass your message to the driver and reply in this app. Your number stays private.")
                    .nova(13, line: 18).foregroundStyle(Nova.secondary)
                    .multilineTextAlignment(.center).frame(maxWidth: .infinity)
            }
            .padding(.horizontal, 16)
            .padding(.top, 2)
            .padding(.bottom, 32)
        }
        .novaScreen(Nova.groupedBackground)
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
        .navigationBarBackButtonHidden()
        .task { await loader.load(rideId) }
    }

    private func rideCard(_ r: Ride) -> some View {
        Button { nav.push(.receipt(r.id)) } label: {
            HStack(spacing: 12) {
                RouteMapCard(ride: r, height: 52, radius: 14).frame(width: 52)
                VStack(alignment: .leading, spacing: 0) {
                    Text("\(r.dropoffTitle) with \(r.driverName)").nova(16, .semibold).lineLimit(1)
                    Text(rideLine(r)).nova(13).foregroundStyle(Nova.secondary)
                }
                Spacer(minLength: 0)
                Text(r.totalCents.dollars).nova(16, .semibold)
            }
            .foregroundStyle(.black)
            .padding(.horizontal, 14).padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
        }
        .buttonStyle(.plain)
    }

    private func rideLine(_ r: Ride) -> String {
        var parts: [String] = []
        if let d = r.startedAt ?? r.createdAt {
            parts.append(Calendar.current.isDateInToday(d) ? "Today, \(d.clock)" : "\(d.formatted(.dateTime.day().month(.abbreviated))), \(d.clock)")
        }
        if !r.plate.isEmpty { parts.append(r.plate) }
        return parts.joined(separator: " · ")
    }

    private func kindTile(_ k: (id: String, title: String, icon: String)) -> some View {
        let on = kind == k.id
        return Button { kind = k.id } label: {
            VStack(spacing: 4) {
                Image(systemName: k.icon).font(.system(size: 20, weight: .medium)).foregroundStyle(on ? Nova.cobalt : .black)
                Text(k.title).nova(13, .semibold).foregroundStyle(on ? Nova.onTint : .black)
            }
            .frame(maxWidth: .infinity, minHeight: 70)
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(on ? Nova.tint : .white))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(on ? Nova.cobalt : Nova.separator, lineWidth: on ? 2 : 0.5))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private func send() async {
        sending = true
        error = nil
        defer { sending = false }
        do {
            let t = try await NovaAPI.reportLostItem(rideId, kind: kind, description: details.trimmingCharacters(in: .whitespacesAndNewlines))
            nav.push(.support(t.ticketId, "Lost item"))
        } catch {
            self.error = error.localizedDescription
        }
    }
}
