import SwiftUI

/// Saved places, with a suggestion from ride history (canvas: Places).
struct PlacesView: View {
    @State private var places: [SavedPlace] = []
    @State private var suggestion: (name: String, weekday: String?, ride: Ride)?
    @State private var loaded = false
    @State private var error: String?
    @State private var choosingKind = false
    @State private var searching: SearchPurpose?
    @State private var editing: SavedPlace?
    @State private var renaming: SavedPlace?
    @State private var newName = ""
    @State private var replacing: SavedPlace?

    var body: some View {
        AccountPage(title: "Saved places", trailing: AnyView(addButton)) {
            if places.isEmpty {
                if loaded {
                    Text("Save Home, Work and other places you go often. Tap + to add one.")
                        .nova(15, line: 21).foregroundStyle(Nova.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(16).whiteCard(radius: 22)
                } else {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 120)
                }
            } else {
                GroupCard {
                    ForEach(Array(sorted.enumerated()), id: \.element.id) { i, place in
                        Button { editing = place } label: {
                            PlainRow(systemImage: icon(place), title: title(place), subtitle: place.shortAddress,
                                     divider: i < sorted.count - 1,
                                     fill: place.kind == "other" || place.kind == "custom" ? Nova.fill : Nova.tint,
                                     ink: place.kind == "other" || place.kind == "custom" ? .black : Nova.cobalt)
                        }
                    }
                }
            }
            if let s = suggestion { suggestionCard(s) }
            ErrorText(message: error)
            GroupFootnote(text: "Saved places show on Home and in search. Only you can see them.")
        }
        .buttonStyle(.plain)
        .task { await load() }
        .confirmationDialog("Add a place", isPresented: $choosingKind, titleVisibility: .visible) {
            if !places.contains(where: { $0.kind == "home" }) { Button("Home") { searching = .savePlace("home") } }
            if !places.contains(where: { $0.kind == "work" }) { Button("Work") { searching = .savePlace("work") } }
            Button("Another place") { searching = .savePlace("custom") }
        }
        .confirmationDialog(editing.map(title) ?? "Place", isPresented: Binding(get: { editing != nil }, set: { if !$0 { editing = nil } }),
                            titleVisibility: .visible, presenting: editing) { place in
            Button("Change address") {
                replacing = place
                searching = .savePlace(place.kind == "home" || place.kind == "work" ? place.kind : "custom")
            }
            if place.kind != "home" && place.kind != "work" {
                Button("Rename") { newName = place.label ?? ""; renaming = place }
            }
            Button("Remove", role: .destructive) { Task { await remove(place) } }
        } message: { place in
            Text(place.address)
        }
        .alert("Rename place", isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } }), presenting: renaming) { place in
            TextField("Name", text: $newName)
            Button("Save") { Task { await rename(place) } }
            Button("Cancel", role: .cancel) {}
        }
        .sheet(isPresented: Binding(get: { searching != nil }, set: { if !$0 { searching = nil } }),
               onDismiss: { Task { await finishReplace() } }) {
            if let purpose = searching {
                SearchView(purpose: purpose) { searching = nil }
                    .presentationDetents([.large])
                    .presentationCornerRadius(38)
            }
        }
    }

    private var addButton: some View {
        Button { choosingKind = true } label: {
            Image(systemName: "plus").font(.system(size: 18, weight: .semibold)).foregroundStyle(Nova.cobalt)
                .frame(width: 44, height: 44).background(Circle().fill(.white))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Add place")
    }

    private var sorted: [SavedPlace] {
        func rank(_ p: SavedPlace) -> Int { p.kind == "home" ? 0 : p.kind == "work" ? 1 : 2 }
        return places.sorted { rank($0) != rank($1) ? rank($0) < rank($1) : title($0) < title($1) }
    }

    private func title(_ p: SavedPlace) -> String {
        switch p.kind {
        case "home": "Home"
        case "work": "Work"
        default: p.label ?? p.address
        }
    }

    private func icon(_ p: SavedPlace) -> String {
        switch p.kind {
        case "home": "house"
        case "work": "briefcase"
        default: "mappin"
        }
    }

    private func suggestionCard(_ s: (name: String, weekday: String?, ride: Ride)) -> some View {
        HStack(spacing: 12) {
            Image(systemName: "sparkle").font(.system(size: 18, weight: .semibold)).foregroundStyle(Nova.onLime)
                .frame(width: 40, height: 40).background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Nova.lime))
            Text("You often ride to \(Text(s.name).bold())\(s.weekday.map { " on \($0)s" } ?? ""). Save it?")
                .nova(14, line: 19)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("Save") { Task { await save(s.ride) } }
                .font(.system(size: 15, weight: .semibold)).foregroundStyle(Nova.cobalt)
        }
        .padding(.horizontal, 16).padding(.vertical, 14)
        .whiteCard(radius: 22)
    }

    // MARK: Data

    private func load() async {
        do {
            places = try await NovaAPI.savedPlaces()
            error = nil
        } catch {
            if places.isEmpty { self.error = error.localizedDescription }
        }
        loaded = true
        if let rides = try? await NovaAPI.rides(limit: 50) { suggestion = Self.suggest(from: rides, saved: places) }
    }

    /// The drop-off the rider has been to most (at least 3 times) that isn't saved yet.
    static func suggest(from rides: [Ride], saved: [SavedPlace]) -> (name: String, weekday: String?, ride: Ride)? {
        let done = rides.filter { $0.status == .completed }
        func near(_ r: Ride, _ p: SavedPlace) -> Bool { abs(r.dropoff.lat - p.lat) < 0.0015 && abs(r.dropoff.lng - p.lng) < 0.0015 }
        let groups = Dictionary(grouping: done.filter { r in !saved.contains { near(r, $0) } }) { $0.dropoffTitle }
        guard let (name, trips) = groups.max(by: { $0.value.count < $1.value.count }), trips.count >= 3 else { return nil }
        let days = Dictionary(grouping: trips.compactMap { $0.startedAt ?? $0.createdAt }) { Calendar.current.component(.weekday, from: $0) }
        var weekday: String?
        if let (day, hits) = days.max(by: { $0.value.count < $1.value.count }), hits.count * 2 > trips.count {
            weekday = Calendar.current.weekdaySymbols[day - 1]
        }
        return (name, weekday, trips[0])
    }

    private func save(_ ride: Ride) async {
        do {
            _ = try await NovaAPI.addPlace(kind: "custom", label: ride.dropoffTitle, address: ride.dropoff.address ?? ride.dropoffTitle,
                                           at: LatLng(lat: ride.dropoff.lat, lng: ride.dropoff.lng))
            suggestion = nil
            await load()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func remove(_ place: SavedPlace) async {
        do {
            try await NovaAPI.deletePlace(place.id)
            await load()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func rename(_ place: SavedPlace) async {
        let name = newName.trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty else { return }
        do {
            _ = try await NovaAPI.updatePlace(place.id, label: name, address: place.address, at: LatLng(lat: place.lat, lng: place.lng))
            await load()
        } catch {
            self.error = error.localizedDescription
        }
    }

    /// After "Change address" the search saved a new place; a custom one replaces the old entry.
    private func finishReplace() async {
        let old = replacing
        replacing = nil
        let before = places
        await load()
        guard let old, old.kind != "home", old.kind != "work" else { return }
        let added = places.filter { p in !before.contains { $0.id == p.id } }
        if let new = added.first {
            if let label = old.label, label != new.label {
                _ = try? await NovaAPI.updatePlace(new.id, label: label, address: new.address, at: LatLng(lat: new.lat, lng: new.lng))
            }
            try? await NovaAPI.deletePlace(old.id)
            await load()
        }
    }
}

extension SavedPlace {
    /// "12 Franklin Rd, Ponsonby" from a full address.
    var shortAddress: String {
        let parts = address.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
        return parts.prefix(2).joined(separator: ", ")
    }
}
