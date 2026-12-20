import CoreLocation
import SwiftUI

/// What the search sheet fills in.
enum SearchPurpose: Equatable {
    case destination
    case savePlace(String)   // home | work | custom
}

/// "Plan your ride" sheet (canvas: Search).
struct SearchView: View {
    var purpose: SearchPurpose = .destination
    var onClose: () -> Void

    @Environment(AppModel.self) private var app
    @State private var booking = BookingModel.shared
    @State private var saved: [SavedPlace] = []

    private enum Field: Hashable { case pickup, stop(Int), destination, ask }
    @FocusState private var focus: Field?
    @State private var active: Field = .destination

    @State private var pickupText = ""
    @State private var destinationText = ""
    @State private var stopTexts: [String] = []
    @State private var stopPlaces: [Place?] = []
    @State private var askText = ""
    @State private var asking = false

    @State private var results: [Suggestion] = []
    @State private var searching = false
    @State private var resolving = false
    @State private var error: String?
    @State private var showSchedule = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            header
            if purpose == .destination { routeBox } else { saveBox }
            if purpose == .destination { chips }
            ErrorText(message: error)
            ScrollView {
                VStack(alignment: .leading, spacing: 14) { lists }
                    .padding(.bottom, 24)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .background(.white)
        .presentationBackground(.white)
        .presentationDragIndicator(.visible)
        .onAppear(perform: setUp)
        .task(id: query) { await search() }
        .task { saved = (try? await NovaAPI.savedPlaces()) ?? [] }
        .sheet(isPresented: $showSchedule) {
            ScheduleView(mode: .planAhead) { showSchedule = false }
        }
    }

    // MARK: Header

    private var header: some View {
        HStack {
            Button(action: onClose) {
                Image(systemName: "xmark")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(.black)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(Nova.fill))
            }
            .accessibilityLabel("Close")
            Spacer()
            Text(title).nova(17, .semibold)
            Spacer()
            if purpose == .destination {
                Button { showSchedule = true } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "clock").font(.system(size: 14, weight: .semibold))
                        Text(booking.scheduledAt.map { $0.formatted(date: .omitted, time: .shortened) } ?? "Now").nova(15, .semibold)
                    }
                    .foregroundStyle(.black)
                    .padding(.horizontal, 12)
                    .frame(height: 36)
                    .background(Capsule().fill(Nova.fill))
                }
                .accessibilityLabel("Pickup time")
            } else {
                Color.clear.frame(width: 44, height: 44)
            }
        }
        .buttonStyle(.plain)
        .padding(.top, 14)
    }

    private var title: String {
        switch purpose {
        case .destination: "Plan your ride"
        case .savePlace("home"): "Set your home"
        case .savePlace("work"): "Set your work"
        case .savePlace: "Save a place"
        }
    }

    // MARK: Route box

    private var routeBox: some View {
        HStack(spacing: 12) {
            VStack(spacing: 4) {
                Circle().strokeBorder(Nova.cobalt, lineWidth: 3).frame(width: 10, height: 10)
                ForEach(stopTexts.indices, id: \.self) { _ in
                    Rectangle().fill(Color(hex: 0xC7C7CC)).frame(width: 2).frame(maxHeight: .infinity)
                    Circle().fill(Nova.secondary).frame(width: 8, height: 8)
                }
                Rectangle().fill(Color(hex: 0xC7C7CC)).frame(width: 2).frame(maxHeight: .infinity)
                RoundedRectangle(cornerRadius: 2).fill(.black).frame(width: 10, height: 10)
            }
            .padding(.vertical, 18)

            VStack(spacing: 0) {
                field("Pickup", text: $pickupText, field: .pickup)
                    .overlay(alignment: .bottom) { Hairline() }
                ForEach(stopTexts.indices, id: \.self) { i in
                    HStack {
                        field("Add a stop", text: $stopTexts[i], field: .stop(i))
                        Button { removeStop(i) } label: {
                            Image(systemName: "minus.circle.fill").foregroundStyle(Nova.secondary)
                        }
                        .accessibilityLabel("Remove stop")
                    }
                    .overlay(alignment: .bottom) { Hairline() }
                }
                field("Where to?", text: $destinationText, field: .destination)
            }

            if stopTexts.count < 3 {
                Button(action: addStop) {
                    Image(systemName: "plus")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(.black)
                        .frame(width: 36, height: 36)
                        .background(Circle().fill(.white))
                }
                .accessibilityLabel("Add a stop")
            }
        }
        .buttonStyle(.plain)
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, 14)
        .padding(.vertical, 6)
        .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Nova.field))
    }

    private var saveBox: some View {
        HStack(spacing: 12) {
            Image(systemName: "magnifyingglass").foregroundStyle(Nova.secondary)
            field("Search for an address", text: $destinationText, field: .destination)
        }
        .padding(.horizontal, 14)
        .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Nova.field))
    }

    private func field(_ prompt: String, text: Binding<String>, field: Field) -> some View {
        TextField(prompt, text: text)
            .font(.system(size: 17))
            .tracking(-0.2)
            .tint(Nova.cobalt)
            .focused($focus, equals: field)
            .submitLabel(.search)
            .autocorrectionDisabled()
            .frame(height: 46)
            .onChange(of: focus) { _, new in if let new { active = new } }
    }

    // MARK: Chips

    private var chips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Button { pickSaved("home") } label: { ChipLabel(title: "Home", systemImage: "house") }
                Button { pickSaved("work") } label: { ChipLabel(title: "Work", systemImage: "briefcase") }
                Button { pinOnMap() } label: { ChipLabel(title: "Pin on map", systemImage: "mappin") }
                Button { asking.toggle(); if asking { focus = .ask } } label: {
                    ChipLabel(title: "Ask for a ride", systemImage: "sparkle", selected: asking, tinted: true)
                }
            }
        }
        .buttonStyle(.plain)
        .scrollClipDisabled()
    }

    // MARK: Lists

    @ViewBuilder private var lists: some View {
        if asking { askBox }
        if !results.isEmpty {
            sectionTitle("Results")
            VStack(spacing: 0) {
                ForEach(Array(results.enumerated()), id: \.element.id) { i, s in
                    row(icon: "mappin", tinted: true, title: s.primaryText, subtitle: s.secondaryText,
                        trailing: s.distanceMeters.map { CLLocationDistance($0).distanceText }, divider: i < results.count - 1) {
                        Task { await choose(s) }
                    }
                }
            }
        } else if searching {
            ProgressView().frame(maxWidth: .infinity).padding(.top, 8)
        } else if query.count >= 2 {
            Text("No matches. Try a street or a place name.").nova(15).foregroundStyle(Nova.secondary)
        }
        let recents = Preferences.recentPlaces.prefix(5)
        if query.isEmpty && !recents.isEmpty {
            sectionTitle("Recent")
            VStack(spacing: 0) {
                ForEach(Array(recents.enumerated()), id: \.element.id) { i, place in
                    row(icon: "clock", tinted: false, title: place.name, subtitle: place.address,
                        trailing: place.distance(from: app.location.coordinate).distanceText, divider: i < recents.count - 1) {
                        Task { await apply(place) }
                    }
                }
            }
        }
    }

    private func sectionTitle(_ s: String) -> some View {
        Text(s.uppercased()).nova(13, .semibold, tracking: 0.2).foregroundStyle(Nova.secondary).padding(.top, 4)
    }

    private func row(icon: String, tinted: Bool, title: String, subtitle: String?, trailing: String?, divider: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.system(size: 16, weight: .medium))
                    .foregroundStyle(tinted ? Nova.cobalt : Color(hex: 0x1C1C1E))
                    .frame(width: 36, height: 36)
                    .background(Circle().fill(tinted ? Nova.tint : Nova.fill))
                HStack {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(title).nova(16, .semibold).lineLimit(1)
                        if let subtitle { Text(subtitle).nova(13).foregroundStyle(Nova.secondary).lineLimit(1) }
                    }
                    Spacer(minLength: 8)
                    if let trailing { Text(trailing).nova(13).foregroundStyle(Nova.secondary) }
                }
                .padding(.vertical, 12)
                .overlay(alignment: .bottom) { if divider { Hairline() } }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(resolving)
    }

    private var askBox: some View {
        VStack(alignment: .leading, spacing: 8) {
            TextField("Try “Airport at 7 AM tomorrow”", text: $askText, axis: .vertical)
                .font(.system(size: 17))
                .focused($focus, equals: .ask)
                .submitLabel(.go)
                .onSubmit { Task { await runAsk() } }
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Nova.tint))
            Text("Say where and when. I'll set the time and find the place.").nova(13).foregroundStyle(Nova.secondary)
        }
    }

    // MARK: Logic

    private var query: String {
        switch active {
        case .pickup: pickupText == booking.pickup?.name ? "" : pickupText
        case .stop(let i): i < stopTexts.count ? stopTexts[i] : ""
        case .destination: destinationText
        case .ask: ""
        }
    }

    private func setUp() {
        pickupText = booking.pickupIsCurrentLocation ? (booking.pickup?.name ?? "Current location") : (booking.pickup?.name ?? "")
        stopPlaces = booking.stops.map { Optional($0) }
        stopTexts = booking.stops.map(\.name)
        Task { await booking.ensurePickup(); if booking.pickupIsCurrentLocation { pickupText = booking.pickup?.name ?? pickupText } }
        focus = .destination
    }

    private func search() async {
        let q = query.trimmingCharacters(in: .whitespaces)
        guard q.count >= 2 else { results = []; return }
        try? await Task.sleep(for: .milliseconds(250))
        guard !Task.isCancelled else { return }
        searching = true
        defer { searching = false }
        do {
            results = try await NovaAPI.autocomplete(q, session: booking.searchSession, near: app.location.point)
            error = nil
        } catch is CancellationError {
        } catch {
            if !Task.isCancelled { self.error = error.localizedDescription }
        }
    }

    private func choose(_ s: Suggestion) async {
        resolving = true
        defer { resolving = false }
        do {
            let place = try await NovaAPI.place(s.placeId, session: booking.searchSession)
            booking.searchSession = UUID().uuidString
            await apply(place)
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func apply(_ place: Place) async {
        results = []
        switch purpose {
        case .savePlace(let kind):
            do {
                _ = try await NovaAPI.addPlace(kind: kind, label: kind == "custom" ? place.name : nil, address: place.address ?? place.name, at: place.point)
                onClose()
            } catch { self.error = error.localizedDescription }
        case .destination:
            switch active {
            case .pickup:
                booking.pickup = place
                booking.pickupIsCurrentLocation = false
                pickupText = place.name
                focus = .destination
            case .stop(let i):
                if i < stopPlaces.count { stopPlaces[i] = place; stopTexts[i] = place.name }
                focus = .destination
            case .destination, .ask:
                booking.stops = stopPlaces.compactMap { $0 }
                onClose()
                await booking.book(to: place)
            }
        }
    }

    private func pickSaved(_ kind: String) {
        guard let s = saved.first(where: { $0.kind == kind }) else {
            error = kind == "home" ? "Add your home in Account › Saved places first." : "Add your work in Account › Saved places first."
            return
        }
        Task { await apply(Place(placeId: nil, name: s.label ?? kind.capitalized, address: s.address, lat: s.lat, lng: s.lng)) }
    }

    private func pinOnMap() {
        booking.stops = stopPlaces.compactMap { $0 }
        onClose()
        booking.path.append(active == .pickup ? .pickup : .pin)
    }

    private func addStop() {
        stopTexts.append("")
        stopPlaces.append(nil)
        focus = .stop(stopTexts.count - 1)
    }

    private func removeStop(_ i: Int) {
        stopTexts.remove(at: i)
        stopPlaces.remove(at: i)
        focus = .destination
    }

    /// "Airport at 7 AM tomorrow": the date goes to the schedule, the rest is searched.
    private func runAsk() async {
        var text = askText
        if let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.date.rawValue),
           let match = detector.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
           let date = match.date, let range = Range(match.range, in: text) {
            if date > .now.addingTimeInterval(15 * 60) { booking.scheduledAt = date }
            text.removeSubrange(range)
        }
        let place = text.replacingOccurrences(of: #"\b(to|at|from|on|by|please|a ride|ride|take me|get me)\b"#, with: " ", options: [.regularExpression, .caseInsensitive])
            .trimmingCharacters(in: .whitespacesAndNewlines.union(.punctuationCharacters))
        guard !place.isEmpty else { error = "Tell me where you're going."; return }
        asking = false
        active = .destination
        destinationText = place
        await search()
        if let first = results.first { await choose(first) }
    }
}
