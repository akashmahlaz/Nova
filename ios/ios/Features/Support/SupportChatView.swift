import CoreLocation
import SwiftUI

/// A conversation with Nova Support about one ticket (canvas: HelpChat).
struct SupportChatView: View {
    var ticketId: String
    var title: String

    @Environment(\.dismiss) private var dismiss
    @State private var ticket: SupportTicket?
    @State private var ride: Ride?
    @State private var messages: [SupportMessage] = []
    @State private var text = ""
    @State private var sending = false
    @State private var error: String?

    var body: some View {
        VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(spacing: 10) {
                        contextCard.padding(.bottom, 2)
                        ForEach(messages) { m in bubble(m).id(m.id) }
                        if isClosed {
                            HStack(spacing: 10) {
                                Image(systemName: "checkmark").font(.system(size: 15, weight: .bold))
                                Text("This request is closed. Write here to open it again.").nova(14, .semibold)
                                Spacer(minLength: 0)
                            }
                            .foregroundStyle(Color(hex: 0x0B4D27))
                            .padding(.horizontal, 12).padding(.vertical, 10)
                            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color(hex: 0xB7F1CC)))
                        }
                        Color.clear.frame(height: 1).id("end")
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 132)
                }
                .scrollDismissesKeyboard(.interactively)
                .onChange(of: messages.count) { _, _ in withAnimation(.smooth) { proxy.scrollTo("end", anchor: .bottom) } }
            }
            composer
        }
        .overlay(alignment: .top) { header }
        .background(Color.white)
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
        .navigationBarBackButtonHidden()
        .task { await poll() }
    }

    private var isClosed: Bool { ["closed", "resolved"].contains(ticket?.status ?? "") }

    private var header: some View {
        HStack(spacing: 10) {
            Button { dismiss() } label: {
                Image(systemName: "chevron.left").font(.system(size: 18, weight: .semibold)).foregroundStyle(.black)
                    .frame(width: 44, height: 44).background(Circle().fill(Nova.fill))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Back")
            RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Nova.cobalt)
                .frame(width: 40, height: 40)
                .overlay(Circle().fill(Nova.lime).frame(width: 12, height: 12))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text("Nova Support").nova(17, .semibold)
                Text(isClosed ? "Closed" : "Open · we reply here")
                    .nova(13).foregroundStyle(isClosed ? Nova.secondary : Nova.green)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 12)
        .frame(height: 116, alignment: .bottom)
        .background(.white.opacity(0.94))
        .background(.ultraThinMaterial)
        .overlay(alignment: .bottom) { Rectangle().fill(Nova.separator).frame(height: 0.5) }
        .ignoresSafeArea(edges: .top)
    }

    private var contextCard: some View {
        HStack(spacing: 10) {
            Image(systemName: "doc.text").font(.system(size: 18, weight: .medium)).foregroundStyle(Nova.cobalt)
            VStack(alignment: .leading, spacing: 0) {
                Text(contextTitle).font(.system(size: 13, weight: .semibold))
                if let ride {
                    Text(contextLine(ride)).font(.system(size: 13)).foregroundStyle(Nova.secondary)
                }
            }
            .lineSpacing(1)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12).padding(.vertical, 10)
        .frame(width: 300)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(.white))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Nova.separator, lineWidth: 0.5))
        .accessibilityElement(children: .combine)
    }

    private var contextTitle: String {
        if let ride { return "\(title) · \(ride.dropoffTitle) ride" }
        return ticket?.subject ?? title
    }

    private func contextLine(_ ride: Ride) -> String {
        var parts: [String] = []
        if let d = ride.startedAt ?? ride.createdAt {
            parts.append(Calendar.current.isDateInToday(d) ? "Today \(d.clock)" : d.formatted(.dateTime.day().month(.abbreviated)) + " \(d.clock)")
        }
        if let n = ride.driver?.firstName { parts.append(n) }
        if !ride.plate.isEmpty { parts.append(ride.plate) }
        return parts.joined(separator: " · ")
    }

    private func bubble(_ m: SupportMessage) -> some View {
        let mine = m.fromRider
        return VStack(alignment: mine ? .trailing : .leading, spacing: 3) {
            Text(m.body ?? (m.mediaId != nil ? "Photo" : ""))
                .nova(17, line: 22)
                .foregroundStyle(mine ? .white : .black)
                .padding(.horizontal, 14).padding(.vertical, 9)
                .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(mine ? Nova.cobalt : Color(hex: 0xE9E9EB)))
                .frame(maxWidth: 280, alignment: mine ? .trailing : .leading)
            if let at = m.createdAt {
                Text(at.clock).font(.system(size: 11)).foregroundStyle(Nova.secondary).padding(.horizontal, 6)
            }
        }
        .frame(maxWidth: .infinity, alignment: mine ? .trailing : .leading)
        .accessibilityElement(children: .combine)
    }

    private var composer: some View {
        VStack(spacing: 8) {
            ErrorText(message: error).padding(.horizontal, 16)
            HStack(spacing: 8) {
                TextField("Message Nova Support", text: $text, axis: .vertical)
                    .font(.system(size: 17))
                    .lineLimit(1...4)
                    .padding(.horizontal, 16)
                    .frame(minHeight: 44)
                    .background(Capsule().fill(.white))
                    .overlay(Capsule().stroke(Color(hex: 0xC7C7CC), lineWidth: 0.5))
                    .submitLabel(.send)
                    .onSubmit { Task { await send() } }
                if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Button { Task { await send() } } label: {
                        Image(systemName: "arrow.up").font(.system(size: 17, weight: .bold)).foregroundStyle(.white)
                            .frame(width: 40, height: 40).background(Circle().fill(Nova.cobalt))
                    }
                    .disabled(sending)
                    .accessibilityLabel("Send")
                    .transition(.scale.combined(with: .opacity))
                }
            }
            .padding(.horizontal, 12)
            .animation(.smooth(duration: 0.2), value: text.isEmpty)
        }
        .padding(.top, 8)
        .padding(.bottom, 8)
    }

    private func poll() async {
        if let all = try? await NovaAPI.tickets() { ticket = all.first { $0.id == ticketId } }
        if let rid = ticket?.rideId { ride = try? await NovaAPI.ride(rid) }
        while !Task.isCancelled {
            do {
                messages = try await NovaAPI.ticketMessages(ticketId)
                error = nil
            } catch {
                if messages.isEmpty { self.error = error.localizedDescription }
            }
            try? await Task.sleep(for: .seconds(10))
        }
    }

    private func send() async {
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !body.isEmpty, !sending else { return }
        sending = true
        defer { sending = false }
        do {
            let m = try await NovaAPI.sendTicketMessage(ticketId, body: body)
            messages.append(m)
            text = ""
            error = nil
        } catch {
            self.error = error.localizedDescription
        }
    }
}
