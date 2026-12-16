import SwiftUI

/// Help home: last ride shortcuts, support chat, topics (canvas: Help).
struct HelpView: View {
    @Environment(\.routeNav) private var nav
    @State private var query = ""
    @State private var lastRide: Ride?
    @State private var opening: String?
    @State private var error: String?

    private struct Topic: Identifiable {
        var id: String { category + title }
        var systemImage: String
        var title: String
        var category: String
        var keywords: String
    }

    private let topics: [Topic] = [
        Topic(systemImage: "creditcard", title: "Payments and refunds", category: "payments",
              keywords: "card charge refund fare price receipt apple pay tip fee declined"),
        Topic(systemImage: "car", title: "Booking and pickup", category: "booking",
              keywords: "book pickup driver late schedule cancel wait pin location"),
        Topic(systemImage: "person", title: "Account and sign-in", category: "account",
              keywords: "account sign in login phone email passkey code delete profile"),
        Topic(systemImage: "checkmark.shield", title: "Safety and accessibility", category: "safety",
              keywords: "safety accessible wheelchair contacts unsafe report assistance"),
    ]

    var body: some View {
        AccountPage(title: "Help") {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").font(.system(size: 17, weight: .medium)).foregroundStyle(Nova.secondary)
                TextField("Search help", text: $query).nova(17).submitLabel(.search)
                    .onSubmit { if !query.isEmpty && filtered.isEmpty { Task { await ask(query) } } }
            }
            .padding(.horizontal, 14)
            .frame(height: 44)
            .background(Capsule().fill(.white))

            if query.isEmpty {
                if let ride = lastRide { lastRideCard(ride) }
                chatCard
            }
            topicList
            if query.isEmpty { safetyCard }
            ErrorText(message: error)
        }
        .buttonStyle(.plain)
        .task { await loadLastRide() }
    }

    // MARK: Last ride

    private func lastRideCard(_ ride: Ride) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Button { nav.push(.receipt(ride.id)) } label: {
                VStack(alignment: .leading, spacing: 10) {
                    Text("YOUR LAST RIDE").nova(13, .semibold).foregroundStyle(Nova.secondary)
                    HStack {
                        VStack(alignment: .leading, spacing: 0) {
                            Text(rideTitle(ride)).nova(17, .semibold).lineLimit(1)
                            Text("\(ActivityRootView.rideDate(ride)) · \(ride.totalCents.dollars)").nova(13).foregroundStyle(Nova.secondary)
                        }
                        Spacer(minLength: 8)
                        Chevron()
                    }
                }
                .foregroundStyle(.black)
                .contentShape(Rectangle())
            }
            .accessibilityHint("Opens the receipt")
            HStack(spacing: 8) {
                chip("Wrong fare") { nav.push(.fareReview(ride.id)) }
                chip("Lost item") { nav.push(.lostItem(ride.id)) }
                chip("Driver feedback") { nav.push(.lowRating(ride.id, 3)) }
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 14)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(.white))
    }

    private func rideTitle(_ ride: Ride) -> String {
        if let name = ride.driver?.firstName, !name.isEmpty { return "\(ride.dropoffTitle) with \(name)" }
        return ride.dropoffTitle
    }

    private func chip(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).nova(14, .medium).foregroundStyle(.black).lineLimit(1)
                .padding(.horizontal, 12).frame(height: 32)
                .background(Capsule().fill(Nova.fill))
        }
    }

    // MARK: Support chat

    private var chatCard: some View {
        Button { Task { await open(category: "general", subject: "Help with Nova") } } label: {
            HStack(spacing: 12) {
                Image(systemName: "message").font(.system(size: 20, weight: .medium))
                VStack(alignment: .leading, spacing: 0) {
                    Text("Chat with Nova support").nova(17, .semibold)
                    if let minutes = NovaCompany.supportReplyMinutes {
                        Text("Usually replies in \(minutes) min").nova(13).foregroundStyle(Color(hex: 0xDDE2FF))
                    }
                }
                Spacer(minLength: 0)
                if opening == "general" { ProgressView().tint(.white) } else { Chevron(color: .white) }
            }
            .foregroundStyle(.white)
            .padding(.horizontal, 16).padding(.vertical, 14)
            .frame(minHeight: 64)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Nova.cobalt))
            .contentShape(Rectangle())
        }
        .disabled(opening != nil)
    }

    // MARK: Topics

    private var filtered: [Topic] {
        let q = query.trimmingCharacters(in: .whitespaces).lowercased()
        guard !q.isEmpty else { return topics }
        let words = q.split(separator: " ").map(String.init)
        return topics.filter { t in
            let hay = (t.title + " " + t.keywords).lowercased()
            return words.allSatisfy { hay.contains($0) }
        }
    }

    @ViewBuilder private var topicList: some View {
        let list = filtered
        if list.isEmpty {
            GroupCard {
                Button { Task { await ask(query) } } label: {
                    PlainRow(systemImage: "message", title: "Ask Nova support", subtitle: "\u{201C}\(query)\u{201D}", divider: false) {
                        if opening == "ask" { ProgressView() } else { Chevron() }
                    }
                }
            }
        } else {
            GroupCard {
                ForEach(Array(list.enumerated()), id: \.element.id) { i, t in
                    Button { Task { await open(category: t.category, subject: t.title) } } label: {
                        PlainRow(systemImage: t.systemImage, title: t.title, divider: i < list.count - 1) {
                            if opening == t.category { ProgressView() } else { Chevron() }
                        }
                    }
                    .disabled(opening != nil)
                }
            }
        }
    }

    private var safetyCard: some View {
        NavigationLink(value: AccountRoute.safety) {
            HStack(spacing: 12) {
                Image(systemName: "exclamationmark").font(.system(size: 18, weight: .bold)).foregroundStyle(RideColors.red)
                    .frame(width: 40, height: 40)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(RideColors.redSoft))
                VStack(alignment: .leading, spacing: 0) {
                    Text("Report a safety issue").nova(17, .semibold)
                    Text("In danger now? Call 111.").nova(13).foregroundStyle(Nova.secondary)
                }
                Spacer(minLength: 0)
                Chevron()
            }
            .foregroundStyle(.black)
            .padding(.horizontal, 16).padding(.vertical, 14)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
            .contentShape(Rectangle())
        }
    }

    // MARK: Actions

    private func loadLastRide() async {
        guard lastRide == nil else { return }
        lastRide = (try? await NovaAPI.rides(limit: 10))?.first { $0.status == .completed }
    }

    /// Reuses an open chat on the same topic so the rider doesn't start a new one each time.
    private func open(category: String, subject: String) async {
        opening = category
        defer { opening = nil }
        do {
            let existing = (try? await NovaAPI.tickets())?.first {
                $0.category == category && $0.rideId == nil && !["closed", "resolved"].contains($0.status ?? "")
            }
            let ticket: SupportTicket
            if let existing { ticket = existing } else {
                ticket = try await NovaAPI.createTicket(rideId: nil, category: category, subject: subject, message: nil)
            }
            error = nil
            nav.push(.support(ticket.id, ticket.subject ?? subject))
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func ask(_ text: String) async {
        let q = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        opening = "ask"
        defer { opening = nil }
        do {
            let t = try await NovaAPI.createTicket(rideId: nil, category: "general", subject: String(q.prefix(80)), message: q)
            error = nil
            nav.push(.support(t.id, "Nova support"))
        } catch {
            self.error = error.localizedDescription
        }
    }
}
