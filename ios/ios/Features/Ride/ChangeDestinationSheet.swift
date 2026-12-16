import CoreLocation
import SwiftUI

/// Pick a new drop-off or an extra stop while on the trip (canvas: ChangeDest).
/// The server has no endpoint to change the route mid-trip, so the change goes to the
/// driver as a chat message and the fare follows the distance actually driven.
struct ChangeDestinationSheet: View {
    var ride: Ride
    var trip: TripModel
    var onClose: () -> Void

    enum Mode: String, CaseIterable { case destination = "Change destination", stop = "Add a stop" }

    @State private var mode: Mode = .destination
    @State private var query = ""
    @State private var results: [Suggestion] = []
    @State private var picked: Place?
    @State private var pickedId: String?
    @State private var newFare: Int?
    @State private var newArrival: Date?
    @State private var busy = false
    @State private var error: String?
    @State private var session = UUID().uuidString
    @FocusState private var focused: Bool

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                GlassCircleButton(systemImage: "xmark", label: "Close", action: onClose)
                Spacer()
            }
            .padding(.leading, 16)
            .padding(.top, 4)
            Spacer(minLength: 0)
            sheet
        }
        .frame(maxHeight: .infinity)
        .layoutPriority(1)
        .task(id: query) { await search() }
        .onChange(of: mode) { _, _ in Task { await requote() } }
        .onAppear { focused = true }
    }

    private var sheet: some View {
        VStack(alignment: .leading, spacing: 12) {
            Grabber().frame(maxWidth: .infinity)
            Text(mode == .destination ? "Where to instead?" : "Where's the stop?")
                .nova(22, .heavy, line: 25, tracking: -0.6)
            segmented
            HStack(spacing: 10) {
                RoundedRectangle(cornerRadius: 2).fill(.black).frame(width: 10, height: 10)
                TextField(mode == .destination ? "New destination" : "Stop", text: $query)
                    .font(.system(size: 17))
                    .focused($focused)
                    .submitLabel(.search)
                    .accessibilityLabel(mode == .destination ? "New destination" : "Stop")
                if !query.isEmpty {
                    Button { query = ""; picked = nil; pickedId = nil; newFare = nil } label: {
                        Image(systemName: "xmark").font(.system(size: 14, weight: .semibold)).foregroundStyle(Nova.secondary)
                    }
                    .accessibilityLabel("Clear")
                }
            }
            .padding(.horizontal, 16)
            .frame(height: 48)
            .background(Capsule().fill(Nova.fill))

            if !results.isEmpty {
                VStack(spacing: 0) {
                    ForEach(results.prefix(3)) { s in resultRow(s) }
                }
            }

            if picked != nil {
                HStack(spacing: 8) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text("Now").nova(12).foregroundStyle(Nova.secondary)
                        Text(nowLine).nova(17, .bold).lineLimit(1).minimumScaleFactor(0.8)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12).padding(.vertical, 10)
                    .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Nova.field))
                    VStack(alignment: .leading, spacing: 0) {
                        Text("New").nova(12, .semibold).foregroundStyle(Nova.cobalt)
                        Text(newLine).nova(17, .bold).lineLimit(1).minimumScaleFactor(0.8)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 10).padding(.vertical, 8)
                    .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(.white))
                    .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Nova.cobalt, lineWidth: 2))
                }
                .accessibilityElement(children: .combine)
            }

            ErrorText(message: error)

            Button { Task { await confirm() } } label: {
                if busy { ProgressView().tint(.white) } else { Text(buttonTitle) }
            }
            .buttonStyle(.novaPrimary)
            .disabled(picked == nil || busy)

            Text("We message \(ride.driverName) the new address. Your fare follows the distance you actually travel.")
                .nova(13, line: 18).foregroundStyle(Nova.secondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
        }
        .padding(.horizontal, 18)
        .padding(.top, 8)
        .padding(.bottom, 26)
        .glassCard(radius: 38)
        .padding(.horizontal, 8)
        .padding(.bottom, 8)
    }

    private var segmented: some View {
        HStack(spacing: 0) {
            ForEach(Mode.allCases, id: \.self) { m in
                let on = m == mode
                Button { withAnimation(.smooth(duration: 0.25)) { mode = m } } label: {
                    Text(m.rawValue)
                        .font(.system(size: 15, weight: on ? .semibold : .medium))
                        .foregroundStyle(on ? .black : Nova.tertiary)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background {
                            if on {
                                RoundedRectangle(cornerRadius: 17, style: .continuous).fill(.white)
                                    .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
                            }
                        }
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .padding(3)
        .frame(height: 40)
        .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.fill))
    }

    private func resultRow(_ s: Suggestion) -> some View {
        let on = s.placeId == pickedId
        return Button { Task { await pick(s) } } label: {
            HStack(spacing: 12) {
                Image(systemName: "mappin").font(.system(size: 18, weight: .medium))
                    .foregroundStyle(on ? Nova.cobalt : .black).frame(width: 20)
                VStack(alignment: .leading, spacing: 0) {
                    Text(s.primaryText).nova(16, .semibold).lineLimit(1)
                    if let sub = s.secondaryText { Text(sub).nova(13).foregroundStyle(Nova.secondary).lineLimit(1) }
                }
                Spacer(minLength: 0)
            }
            .foregroundStyle(.black)
            .padding(.horizontal, 12).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(on ? Nova.tint : .clear))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    // MARK: Lines

    private var nowLine: String {
        let fare = ride.fareCents.map(\.dollars) ?? "-"
        return [fare, trip.arrivalTime?.clock].compactMap { $0 }.joined(separator: " · ")
    }

    private var newLine: String {
        guard let newFare else { return busy ? "…" : "-" }
        return [newFare.dollars, newArrival?.clock].compactMap { $0 }.joined(separator: " · ")
    }

    private var buttonTitle: String {
        guard let p = picked else { return mode == .destination ? "Choose a destination" : "Choose a stop" }
        let short = p.name.split(separator: " ").prefix(2).joined(separator: " ")
        let verb = mode == .destination ? "Go to" : "Stop at"
        return newFare.map { "\(verb) \(short) · \($0.dollars)" } ?? "\(verb) \(short)"
    }

    // MARK: Actions

    private func search() async {
        let q = query.trimmingCharacters(in: .whitespaces)
        guard q.count >= 2, q != picked?.name else { if q.isEmpty { results = [] }; return }
        try? await Task.sleep(for: .milliseconds(250))
        guard !Task.isCancelled else { return }
        let near = trip.driverCoordinate.map { LatLng($0) } ?? LatLng(ride.dropoffCoordinate)
        results = (try? await NovaAPI.autocomplete(q, session: session, near: near)) ?? results
    }

    private func pick(_ s: Suggestion) async {
        pickedId = s.placeId
        focused = false
        do {
            let p = try await NovaAPI.place(s.placeId, session: session)
            picked = p
            query = p.name
            session = UUID().uuidString
            await requote()
        } catch {
            self.error = error.localizedDescription
        }
    }

    /// New total from the original pickup, and new arrival from where the car is now.
    private func requote() async {
        guard let p = picked else { return }
        busy = true
        error = nil
        defer { busy = false }
        let pickup = LatLng(ride.pickupCoordinate)
        let here = trip.driverCoordinate.map { LatLng($0) } ?? pickup
        do {
            let total: Quote
            let remaining: Quote
            if mode == .destination {
                total = try await NovaAPI.quote(pickup: pickup, dropoff: p.point)
                remaining = try await NovaAPI.quote(pickup: here, dropoff: p.point)
            } else {
                let drop = LatLng(ride.dropoffCoordinate)
                total = try await NovaAPI.quote(pickup: pickup, dropoff: drop, stops: [p.point])
                remaining = try await NovaAPI.quote(pickup: here, dropoff: drop, stops: [p.point])
            }
            let option = total.options.first { $0.productId == ride.productId } ?? total.options.first
            newFare = option?.fareCents
            newArrival = remaining.durationSeconds.map { Date.now.addingTimeInterval(TimeInterval($0)) }
        } catch {
            newFare = nil
            self.error = error.localizedDescription
        }
    }

    private func confirm() async {
        guard let p = picked else { return }
        busy = true
        defer { busy = false }
        let address = [p.name, p.address].compactMap { $0 }.joined(separator: ", ")
        let text = mode == .destination
            ? "Could we change my destination to \(address), please?"
            : "Could we add a stop at \(address) on the way, please?"
        do {
            _ = try await NovaAPI.sendMessage(ride.id, text: text)
            onClose()
        } catch {
            self.error = error.localizedDescription
        }
    }
}
