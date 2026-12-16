import SwiftUI
import WidgetKit

// Home Screen and Lock Screen widgets (canvas: Widgets). They read what the app last saved.

struct SnapshotEntry: TimelineEntry {
    var date: Date
    var snapshot: WidgetSnapshot
}

struct SnapshotProvider: TimelineProvider {
    func placeholder(in context: Context) -> SnapshotEntry { .init(date: .now, snapshot: .placeholder) }

    func getSnapshot(in context: Context, completion: @escaping (SnapshotEntry) -> Void) {
        completion(.init(date: .now, snapshot: context.isPreview ? .placeholder : (SharedStore.read() ?? .placeholder)))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<SnapshotEntry>) -> Void) {
        let snap = SharedStore.read() ?? WidgetSnapshot(updatedAt: .distantPast)
        // Look again in 30 minutes; the app also reloads widgets whenever it refreshes the numbers.
        completion(Timeline(entries: [.init(date: .now, snapshot: snap)], policy: .after(.now.addingTimeInterval(1800))))
    }
}

// MARK: Home Screen

struct RideHomeWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: NovaWidgetKind.rideHome, provider: SnapshotProvider()) { entry in
            RideHomeView(snapshot: entry.snapshot)
                .containerBackground(.white, for: .widget)
        }
        .configurationDisplayName("Ride home")
        .description("Minutes and an estimated fare to Home and Work.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

private struct RideHomeView: View {
    var snapshot: WidgetSnapshot
    @Environment(\.widgetFamily) private var family

    var body: some View {
        if family == .systemMedium { medium } else { small }
    }

    // Small: "3 MIN AWAY / Ride home / 14 min / Ponsonby · about $21"
    private var small: some View {
        let trip = snapshot.home ?? snapshot.work
        let fresh = snapshot.isFresh
        return VStack(alignment: .leading) {
            HStack {
                NovaMark(size: 20)
                Spacer()
                if fresh, let m = snapshot.nearestCarMinutes {
                    Text("\(m) MIN AWAY").font(.system(size: 11, weight: .bold)).foregroundStyle(Brand.secondary)
                }
            }
            Spacer(minLength: 0)
            if let trip {
                Text("Ride \(trip.name.lowercased())").font(.system(size: 13)).foregroundStyle(Brand.secondary)
                Text(fresh ? trip.minutes.map { "\($0) min" } ?? trip.name : trip.name)
                    .font(.system(size: 22, weight: .heavy)).tracking(-0.4).foregroundStyle(.black)
                Text(detail(trip, fresh: fresh)).font(.system(size: 12)).foregroundStyle(Brand.secondary).lineLimit(1)
            } else {
                Text("Nova").font(.system(size: 13)).foregroundStyle(Brand.secondary)
                Text("Add Home").font(.system(size: 22, weight: .heavy)).tracking(-0.4).foregroundStyle(.black)
                Text("Save it in the app").font(.system(size: 12)).foregroundStyle(Brand.secondary)
            }
        }
        .widgetURL(trip.map { NovaLink.ride(to: $0.name == "Work" ? "work" : "home") } ?? NovaLink.home)
    }

    // Medium: "NOVA · RAIN FROM 5 PM" with Home and Work tiles.
    private var medium: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 6) {
                NovaMark(size: 16)
                Text(header).font(.system(size: 12, weight: .bold)).foregroundStyle(Brand.cobalt)
            }
            HStack(spacing: 8) {
                tile(snapshot.home, fallback: "Home", icon: "house", tinted: true, link: "home")
                tile(snapshot.work, fallback: "Work", icon: "briefcase", tinted: false, link: "work")
            }
        }
    }

    private var header: String {
        if snapshot.isFresh, let w = snapshot.weatherNote { return "NOVA · \(w.uppercased())" }
        return "NOVA"
    }

    private func tile(_ trip: WidgetSnapshot.Trip?, fallback: String, icon: String, tinted: Bool, link: String) -> some View {
        Link(destination: trip == nil ? NovaLink.home : NovaLink.ride(to: link)) {
            VStack(alignment: .leading) {
                Image(systemName: icon).font(.system(size: 17, weight: .medium))
                Spacer(minLength: 0)
                Text(trip?.name ?? fallback).font(.system(size: 14, weight: .bold))
                Text(trip.map { short($0) } ?? "Add in Nova").font(.system(size: 11))
                    .foregroundStyle(tinted ? Brand.onTint : Brand.secondary).lineLimit(1)
            }
            .foregroundStyle(tinted ? Brand.onTint : .black)
            .padding(.horizontal, 10).padding(.vertical, 8)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(tinted ? Brand.tint : Brand.grouped))
        }
    }

    private func detail(_ t: WidgetSnapshot.Trip, fresh: Bool) -> String {
        var parts: [String] = []
        if let a = t.area { parts.append(a) }
        if fresh, let f = t.fareCents { parts.append("about \(f.wholeDollars)") }
        return parts.joined(separator: " · ")
    }

    private func short(_ t: WidgetSnapshot.Trip) -> String {
        guard snapshot.isFresh else { return t.area ?? "" }
        let parts = [t.minutes.map { "\($0) min" }, t.fareCents.map { "~\($0.wholeDollars)" }].compactMap { $0 }
        return parts.isEmpty ? (t.area ?? "") : parts.joined(separator: " · ")
    }
}

// MARK: Lock Screen

struct LockScreenWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: NovaWidgetKind.lockScreen, provider: SnapshotProvider()) { entry in
            LockScreenView(snapshot: entry.snapshot)
                .containerBackground(.clear, for: .widget)
        }
        .configurationDisplayName("Nova")
        .description("Your live ride when one is on, otherwise minutes to home.")
        .supportedFamilies([.accessoryRectangular, .accessoryCircular])
    }
}

private struct LockScreenView: View {
    var snapshot: WidgetSnapshot
    @Environment(\.widgetFamily) private var family

    private var live: WidgetSnapshot.LiveRide? {
        guard let r = snapshot.liveRide, Date.now.timeIntervalSince(r.updatedAt) < 1800 else { return nil }
        return r
    }

    var body: some View {
        switch family {
        case .accessoryCircular: circular
        default: rectangular
        }
    }

    private var rectangular: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let r = live {
                Text("NOVA · \(r.driverName ?? "Driver")").font(.system(size: 12, weight: .bold))
                Text("\(r.minutes) min").font(.system(size: 20, weight: .heavy))
                Text([r.plate, r.pin.map { "PIN \($0)" }].compactMap { $0 }.joined(separator: " · ")).font(.system(size: 11))
            } else if let home = snapshot.home, snapshot.isFresh, let m = home.minutes {
                Text("NOVA · HOME").font(.system(size: 12, weight: .bold))
                Text("\(m) min").font(.system(size: 20, weight: .heavy))
                Text([home.area, home.fareCents.map { "about \($0.wholeDollars)" }].compactMap { $0 }.joined(separator: " · ")).font(.system(size: 11))
            } else {
                Text("NOVA").font(.system(size: 12, weight: .bold))
                Text("Get a ride").font(.system(size: 18, weight: .heavy))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .widgetURL(live.map { NovaLink.trip($0.rideId) } ?? NovaLink.ride(to: "home"))
        .widgetAccentable()
    }

    private var circular: some View {
        ZStack {
            AccessoryWidgetBackground()
            VStack(spacing: 0) {
                Image(systemName: live == nil ? "house" : "car.side.fill").font(.system(size: 18))
                if let r = live {
                    Text("\(r.minutes)m").font(.system(size: 12, weight: .bold))
                } else if snapshot.isFresh, let m = snapshot.home?.minutes {
                    Text("\(m)m").font(.system(size: 12, weight: .bold))
                }
            }
        }
        .widgetURL(live.map { NovaLink.trip($0.rideId) } ?? NovaLink.ride(to: "home"))
    }
}
