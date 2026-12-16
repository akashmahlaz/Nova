import CoreLocation
import NaturalLanguage
import SwiftUI
import Translation

/// Messages with the driver during a ride (canvas: Chat).
struct ChatView: View {
    var trip: TripModel

    @Environment(\.dismiss) private var dismiss
    @State private var socket = LiveSocket.shared
    @State private var messages: [ChatMessage] = []
    @State private var text = ""
    @State private var sending = false
    @State private var error: String?
    @State private var translated: [String: String] = [:]
    @State private var translation: TranslationSession.Configuration?
    @State private var pending: [ChatMessage] = []
    @FocusState private var focused: Bool

    private let quickReplies = ["I'm on my way", "I'm at the entrance", "Running 2 min late"]
    private var rideId: String { trip.rideId }
    private var ride: Ride? { trip.ride }

    var body: some View {
        VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 10) {
                        Text("Messages stay in Nova. Your number is hidden.")
                            .nova(13).foregroundStyle(Nova.secondary)
                            .multilineTextAlignment(.center)
                            .padding(.top, 132)
                            .padding(.bottom, 4)
                        ForEach(messages) { m in
                            bubble(m).id(m.id)
                        }
                        if messages.contains(where: { $0.from == "driver" }) {
                            HStack(spacing: 6) {
                                Image(systemName: "translate").font(.system(size: 13, weight: .medium))
                                Text("Messages translate automatically").nova(13, .medium)
                            }
                            .foregroundStyle(Nova.onTint)
                            .padding(.horizontal, 12).padding(.vertical, 6)
                            .background(Capsule().fill(Nova.tint))
                            .padding(.top, 4)
                        }
                        Color.clear.frame(height: 1).id("end")
                    }
                    .padding(.horizontal, 16)
                }
                .scrollDismissesKeyboard(.interactively)
                .onChange(of: messages.count) { _, _ in
                    withAnimation(.smooth) { proxy.scrollTo("end", anchor: .bottom) }
                }
            }
            composer
        }
        .overlay(alignment: .top) { header }
        .background(Color.white)
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden()
        .onAppear { trip.chatOpen = true }
        .onDisappear { trip.chatOpen = false }
        .task { await load() }
        .onChange(of: socket.incoming[rideId]?.count ?? 0) { _, _ in mergeIncoming() }
        .translationTask(translation) { session in
            let batch = pending
            pending = []
            let requests = batch.map { TranslationSession.Request(sourceText: $0.text, clientIdentifier: $0.id) }
            guard !requests.isEmpty, let responses = try? await session.translations(from: requests) else { return }
            for r in responses {
                if let id = r.clientIdentifier, r.targetText != r.sourceText { translated[id] = r.targetText }
            }
        }
    }

    // MARK: Header

    private var header: some View {
        HStack(spacing: 12) {
            GlassCircleButton(systemImage: "chevron.left", label: "Back") { dismiss() }
            DriverAvatar(name: ride?.driverName ?? "Driver", rating: nil, size: 40)
            VStack(alignment: .leading, spacing: 0) {
                Text(ride?.driverName ?? "Your driver").nova(17, .semibold)
                Text(subline).nova(13).foregroundStyle(Nova.secondary).lineLimit(1)
            }
            Spacer(minLength: 0)
            if let phone = ride?.driver?.phone {
                GlassCircleButton(systemImage: "phone.fill", label: "Call \(ride?.driverName ?? "driver")") { Dialer.call(phone) }
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 54)
        .padding(.bottom, 14)
        .frame(height: 116, alignment: .bottom)
        .background(.ultraThinMaterial)
        .ignoresSafeArea(edges: .top)
    }

    private var subline: String {
        var parts: [String] = []
        switch trip.phase {
        case .arrived: parts.append("Waiting at pickup")
        case .onTrip: parts.append("On your trip")
        default: parts.append("\(trip.minutesAway) min away")
        }
        if let plate = ride?.plate, !plate.isEmpty { parts.append(plate) }
        return parts.joined(separator: " · ")
    }

    // MARK: Bubbles

    private func bubble(_ m: ChatMessage) -> some View {
        let mine = m.from != "driver"
        let shown = translated[m.id] ?? m.text
        return VStack(alignment: mine ? .trailing : .leading, spacing: 4) {
            Text(shown)
                .nova(17, line: 22)
                .foregroundStyle(mine ? .white : .black)
                .padding(.horizontal, 14).padding(.vertical, 9)
                .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(mine ? Nova.cobalt : Color(hex: 0xE9E9EB)))
                .frame(maxWidth: 270, alignment: mine ? .trailing : .leading)
            if let at = m.sentAt {
                Text(translated[m.id] != nil ? "\(at.clock) · Translated" : at.clock)
                    .nova(12).foregroundStyle(Nova.secondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: mine ? .trailing : .leading)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(mine ? "You" : (ride?.driverName ?? "Driver")): \(shown)")
    }

    // MARK: Composer

    private var composer: some View {
        VStack(spacing: 10) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(quickReplies, id: \.self) { q in
                        Button(q) { Task { await send(q) } }
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(.black)
                            .padding(.horizontal, 14)
                            .frame(height: 36)
                            .background(Capsule().fill(Nova.fill))
                    }
                }
                .padding(.horizontal, 16)
            }
            ErrorText(message: error).padding(.horizontal, 16)
            HStack(spacing: 8) {
                TextField("Message \(ride?.driverName ?? "your driver")", text: $text, axis: .vertical)
                    .font(.system(size: 17))
                    .lineLimit(1...4)
                    .focused($focused)
                    .padding(.horizontal, 16)
                    .frame(minHeight: 44)
                    .overlay(Capsule().stroke(Color(hex: 0xC7C7CC), lineWidth: 1))
                    .submitLabel(.send)
                    .onSubmit { Task { await send(text) } }
                Button { Task { await send(text) } } label: {
                    Image(systemName: "arrow.up").font(.system(size: 17, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 40, height: 40)
                        .background(Circle().fill(canSend ? Nova.cobalt : Nova.chevron))
                }
                .disabled(!canSend)
                .accessibilityLabel("Send")
            }
            .padding(.horizontal, 16)
        }
        .padding(.top, 10)
        .padding(.bottom, 8)
        .background(Color.white)
    }

    private var canSend: Bool { !sending && !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    // MARK: Data

    private func load() async {
        do {
            messages = try await NovaAPI.messages(rideId)
            mergeIncoming()
            queueTranslations()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func mergeIncoming() {
        let known = Set(messages.map(\.id))
        let fresh = (socket.incoming[rideId] ?? []).filter { !known.contains($0.id) }
        guard !fresh.isEmpty else { return }
        messages.append(contentsOf: fresh)
        messages.sort { ($0.sentAt ?? .distantPast) < ($1.sentAt ?? .distantPast) }
        queueTranslations()
    }

    private func send(_ raw: String) async {
        let body = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !body.isEmpty, !sending else { return }
        sending = true
        error = nil
        defer { sending = false }
        do {
            let m = try await NovaAPI.sendMessage(rideId, text: body)
            if !messages.contains(where: { $0.id == m.id }) { messages.append(m) }
            if raw == text { text = "" }
        } catch {
            self.error = error.localizedDescription
        }
    }

    /// Driver messages in another language than the phone's get translated on device.
    private func queueTranslations() {
        let mine = Locale.current.language
        var byLanguage: [Locale.Language: [ChatMessage]] = [:]
        for m in messages where m.from == "driver" && translated[m.id] == nil {
            let r = NLLanguageRecognizer()
            r.processString(m.text)
            guard let code = r.dominantLanguage?.rawValue, m.text.count > 3 else { continue }
            let lang = Locale.Language(identifier: code)
            if lang.languageCode != mine.languageCode { byLanguage[lang, default: []].append(m) }
        }
        guard let (lang, list) = byLanguage.first else { return }
        pending = list
        if translation?.source == lang {
            translation?.invalidate()
        } else {
            translation = TranslationSession.Configuration(source: lang, target: mine)
        }
    }
}
