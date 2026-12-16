import CoreLocation
import MapKit
import SwiftUI

/// Activity tab: the next scheduled ride, this month in numbers and past rides (canvas: Activity).
struct ActivityRootView: View {
    @Environment(AppModel.self) private var app
    @State private var path = NavigationPath()
    @State private var rides: [Ride] = []
    @State private var loaded = false
    @State private var more = true
    @State private var loadingMore = false
    @State private var error: String?
    @State private var editing: Ride?
    @State private var rescheduling: Ride?

    var body: some View {
        NavigationStack(path: $path) {
            TabPage(title: "Activity") {
                if let next = scheduled.first { scheduledCard(next) }
                stats
                if !past.isEmpty || loaded {
                    GroupCaption(text: "Past rides")
                }
                if past.isEmpty {
                    if loaded {
                        Text(error ?? "Your rides will show here after your first trip.")
                            .nova(15, line: 21).foregroundStyle(Nova.secondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(16).whiteCard(radius: 22)
                    } else {
                        ProgressView().frame(maxWidth: .infinity, minHeight: 120)
                    }
                } else {
                    GroupCard {
                        ForEach(Array(past.enumerated()), id: \.element.id) { i, ride in
                            pastRow(ride, last: i == past.count - 1)
                                .task { if i == past.count - 1 { await loadMore() } }
                        }
                    }
                    if loadingMore { ProgressView().frame(maxWidth: .infinity) }
                }
            }
            .buttonStyle(.plain)
            .refreshable { await load() }
            .navigationDestination(for: AccountRoute.self) { AccountDestination(route: $0) }
            .navigationDestination(for: BookingRoute.self) { BookingDestination(route: $0) }
        }
        .environment(\.routeNav, navigator)
        .task { await load() }
        .onChange(of: app.tab) { _, tab in if tab == .activity { Task { await load() } } }
        .confirmationDialog("Scheduled ride", isPresented: Binding(get: { editing != nil }, set: { if !$0 { editing = nil } }),
                            titleVisibility: .hidden, presenting: editing) { ride in
            if BookingModel.shared.path.isEmpty {
                Button("Change time") { Task { await reschedule(ride) } }
            }
            Button("Cancel this ride", role: .destructive) { Task { await cancel(ride) } }
            Button("Keep it", role: .cancel) {}
        } message: { ride in
            Text("Cancelling is free until a driver is on the way.")
        }
        .sheet(item: $rescheduling) { ride in
            ScheduleView(mode: .booking, replacing: ride.id) {
                rescheduling = nil
                Task { await load() }
            }
        }
    }

    private var navigator: RouteNavigator {
        let path = $path
        return RouteNavigator(push: { path.wrappedValue.append($0) }, finish: { path.wrappedValue = NavigationPath() })
    }

    // MARK: Data

    private var scheduled: [Ride] {
        rides.filter { $0.status == .scheduled }.sorted { ($0.scheduledAt ?? .distantFuture) < ($1.scheduledAt ?? .distantFuture) }
    }

    private var past: [Ride] {
        rides.filter { $0.status == .completed || ($0.status == .cancelled && ($0.cancelFeeCents ?? 0) > 0) }
    }

    private var thisMonth: [Ride] {
        let cal = Calendar.current
        return rides.filter { $0.status == .completed && cal.isDate($0.endedAt ?? $0.createdAt ?? .distantPast, equalTo: .now, toGranularity: .month) }
    }

    private func load() async {
        do {
            rides = try await NovaAPI.rides(limit: 30)
            more = rides.count >= 30
            SpotlightIndex.indexRides(rides)
            error = nil
        } catch {
            if rides.isEmpty { self.error = error.localizedDescription }
        }
        loaded = true
    }

    private func loadMore() async {
        guard more, !loadingMore, let last = rides.last?.createdAt else { return }
        loadingMore = true
        defer { loadingMore = false }
        let iso = last.formatted(Date.ISO8601FormatStyle(includingFractionalSeconds: true))
        guard let page = try? await NovaAPI.rides(limit: 30, before: iso) else { return }
        let known = Set(rides.map(\.id))
        rides += page.filter { !known.contains($0.id) }
        more = page.count >= 30
    }

    // MARK: Scheduled

    private func scheduledCard(_ ride: Ride) -> some View {
        VStack(spacing: 0) {
            RouteMapCard(ride: ride, height: 110, radius: 0)
                .overlay(alignment: .topLeading) {
                    Text("Scheduled").nova(12, .bold).foregroundStyle(.white)
                        .padding(.horizontal, 10).padding(.vertical, 4)
                        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Nova.cobalt))
                        .padding(12)
                }
            HStack {
                VStack(alignment: .leading, spacing: 0) {
                    Text(ride.dropoffTitle).nova(17, .semibold).lineLimit(1)
                    Text(windowLine(ride)).nova(13).foregroundStyle(Nova.secondary)
                }
                Spacer(minLength: 8)
                Button { editing = ride } label: {
                    Text("Edit").nova(15, .semibold).foregroundStyle(.black)
                        .padding(.horizontal, 14).frame(height: 34)
                        .background(Capsule().fill(Nova.fill))
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
        }
        .background(.white)
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    /// "Tomorrow · pickup 7:00 to 7:10 AM"
    private func windowLine(_ ride: Ride) -> String {
        guard let at = ride.scheduledAt else { return "Scheduled" }
        let end = at.addingTimeInterval(600)
        let start = at.formatted(.dateTime.hour(.defaultDigits(amPM: .omitted)).minute())
        return "\(Self.dayName(at)) · pickup \(start) to \(end.clock)"
    }

    static func dayName(_ d: Date) -> String {
        let cal = Calendar.current
        if cal.isDateInToday(d) { return "Today" }
        if cal.isDateInTomorrow(d) { return "Tomorrow" }
        return d.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated))
    }

    // MARK: Stats

    private var stats: some View {
        let month = thisMonth
        let km = month.compactMap(\.distanceMeters).reduce(0, +) / 1000
        let spent = month.map(\.totalCents).reduce(0, +)
        let monthName = Date.now.formatted(.dateTime.month(.abbreviated))
        return HStack(spacing: 8) {
            stat("\(month.count)", month.count == 1 ? "ride in \(monthName)" : "rides in \(monthName)")
            stat("\(km) km", "travelled")
            stat("$\(spent / 100)", "spent")
        }
    }

    private func stat(_ value: String, _ label: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(value).nova(22, .heavy).lineLimit(1).minimumScaleFactor(0.7)
            Text(label).nova(12).foregroundStyle(Nova.secondary)
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .whiteCard(radius: 20)
        .accessibilityElement(children: .combine)
    }

    // MARK: Past rides

    private func pastRow(_ ride: Ride, last: Bool) -> some View {
        let fee = ride.status == .cancelled ? (ride.cancelFeeCents ?? 0) : ride.totalCents
        return Button {
            if ride.status == .completed { path.append(BookingRoute.receipt(ride.id)) }
        } label: {
            HStack(spacing: 12) {
                RouteThumb(ride: ride)
                HStack {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(ride.dropoffTitle).nova(16, .semibold).lineLimit(1)
                        Text(ride.status == .cancelled ? "\(Self.rideDate(ride)) · Cancelled" : Self.rideDate(ride))
                            .nova(13).foregroundStyle(Nova.secondary)
                    }
                    Spacer(minLength: 8)
                    Text(fee.dollars).nova(16, .semibold)
                }
                .padding(.vertical, 12)
                .overlay(alignment: .bottom) { if !last { Hairline() } }
            }
            .padding(.horizontal, 16)
            .foregroundStyle(.black)
            .contentShape(Rectangle())
        }
        .accessibilityHint(ride.status == .completed ? "Opens the receipt" : "")
    }

    /// "Today, 4:02 PM" or "Mon 14 Dec, 11:48 PM"
    static func rideDate(_ ride: Ride) -> String {
        guard let d = ride.endedAt ?? ride.startedAt ?? ride.createdAt else { return "" }
        let cal = Calendar.current
        if cal.isDateInToday(d) { return "Today, \(d.clock)" }
        if cal.isDateInYesterday(d) { return "Yesterday, \(d.clock)" }
        return "\(d.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated))), \(d.clock)"
    }

    // MARK: Actions

    private func cancel(_ ride: Ride) async {
        do {
            _ = try await NovaAPI.cancel(ride.id, reason: "Cancelled scheduled ride")
            ScheduleReminder.cancel(for: ride.id)
            await load()
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func reschedule(_ ride: Ride) async {
        let booking = BookingModel.shared
        booking.reset()
        await booking.restore(from: ride)
        booking.scheduledAt = ride.scheduledAt
        rescheduling = ride
    }
}

/// 52×52 route thumbnail drawn from the ride's polyline (no live map per row).
struct RouteThumb: View {
    var ride: Ride
    var size: CGFloat = 52

    var body: some View {
        let pts = points
        Canvas { ctx, sz in
            ctx.fill(Path(CGRect(origin: .zero, size: sz)), with: .color(Nova.mapLand))
            // A few street lines so it reads as a map.
            var streets = Path()
            streets.move(to: CGPoint(x: 0, y: sz.height * 0.32)); streets.addLine(to: CGPoint(x: sz.width, y: sz.height * 0.22))
            streets.move(to: CGPoint(x: sz.width * 0.62, y: 0)); streets.addLine(to: CGPoint(x: sz.width * 0.7, y: sz.height))
            streets.move(to: CGPoint(x: 0, y: sz.height * 0.78)); streets.addLine(to: CGPoint(x: sz.width, y: sz.height * 0.7))
            ctx.stroke(streets, with: .color(.white), lineWidth: 3)
            guard pts.count > 1 else { return }
            let mapped = pts.map { CGPoint(x: $0.x * sz.width, y: $0.y * sz.height) }
            var route = Path()
            route.addLines(mapped)
            ctx.stroke(route, with: .color(.white), style: StrokeStyle(lineWidth: 5, lineCap: .round, lineJoin: .round))
            ctx.stroke(route, with: .color(Nova.cobalt), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
            let a = mapped.first!, b = mapped.last!
            ctx.fill(Path(ellipseIn: CGRect(x: a.x - 4, y: a.y - 4, width: 8, height: 8)), with: .color(Nova.cobalt))
            ctx.fill(Path(CGRect(x: b.x - 3.5, y: b.y - 3.5, width: 7, height: 7)), with: .color(.black))
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .accessibilityHidden(true)
    }

    /// Route points scaled into 0…1 with a margin, keeping the aspect ratio.
    private var points: [CGPoint] {
        var coords = Polyline.decode(ride.polyline)
        if coords.count < 2 { coords = [ride.pickupCoordinate, ride.dropoffCoordinate] }
        if coords.count > 60 { let step = coords.count / 60 + 1; coords = coords.enumerated().filter { $0.offset % step == 0 || $0.offset == coords.count - 1 }.map(\.element) }
        let lats = coords.map(\.latitude), lngs = coords.map(\.longitude)
        guard let minLat = lats.min(), let maxLat = lats.max(), let minLng = lngs.min(), let maxLng = lngs.max() else { return [] }
        let span = max(maxLat - minLat, maxLng - minLng, 0.0005)
        let margin = 0.2
        return coords.map { c in
            let x = (c.longitude - minLng) / span, y = (maxLat - c.latitude) / span
            let ox = (1 - (maxLng - minLng) / span) / 2, oy = (1 - (maxLat - minLat) / span) / 2
            return CGPoint(x: margin + (x + ox) * (1 - 2 * margin), y: margin + (y + oy) * (1 - 2 * margin))
        }
    }
}
