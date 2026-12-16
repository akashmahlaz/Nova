import MapKit
import SwiftUI

/// Route preview and ride choice (canvas: RideOptions).
struct RideOptionsView: View {
    @Environment(AppModel.self) private var app
    @State private var booking = BookingModel.shared
    @State private var camera: MapCameraPosition = .automatic
    @State private var showSchedule = false
    @State private var showFare = false

    var body: some View {
        ZStack(alignment: .topLeading) {
            map
            GlassCircleButton(systemImage: "chevron.left", label: "Back") { booking.path.removeAll { $0 == .options } }
                .padding(.leading, 16)
            VStack { Spacer(); card }
        }
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
        .task(id: booking.pickup?.id.appending(booking.dropoff?.id ?? "")) {
            await booking.refreshQuote()
            await booking.loadCards()
            fit()
        }
        .sheet(isPresented: $showSchedule) {
            ScheduleView(mode: .booking) { showSchedule = false }
        }
        .sheet(isPresented: $showFare) {
            FareDetailsSheet().presentationDetents([.medium])
        }
    }

    // MARK: Map

    private var route: [CLLocationCoordinate2D] { Polyline.decode(booking.quote?.polyline) }

    private var map: some View {
        Map(position: $camera) {
            if route.count > 1 {
                MapPolyline(coordinates: route).stroke(.white, style: StrokeStyle(lineWidth: 11, lineCap: .round, lineJoin: .round))
                MapPolyline(coordinates: route).stroke(Nova.cobalt, style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
            }
            ForEach(booking.nearbyCars) { car in
                Annotation("Nova car", coordinate: .init(latitude: car.lat, longitude: car.lng), anchor: .center) {
                    CarGlyph(heading: car.heading ?? 0)
                }
                .annotationTitles(.hidden)
            }
            if let p = booking.pickup {
                Annotation("Pickup", coordinate: p.point.coordinate, anchor: .center) { PickupMarker() }
                    .annotationTitles(.hidden)
            }
            ForEach(booking.stops) { stop in
                Annotation("Stop", coordinate: stop.point.coordinate, anchor: .center) {
                    Circle().fill(.white).frame(width: 14, height: 14).overlay(Circle().strokeBorder(.black, lineWidth: 3))
                }
                .annotationTitles(.hidden)
            }
            if let d = booking.dropoff {
                Annotation("Drop-off", coordinate: d.point.coordinate, anchor: .center) {
                    DropoffMarker(label: dropoffLabel(d))
                }
                .annotationTitles(.hidden)
            }
        }
        .mapStyle(.nova)
        .ignoresSafeArea()
    }

    private func dropoffLabel(_ d: Place) -> String {
        guard let s = booking.quote?.durationSeconds else { return d.name }
        return "\(d.name) · \(max(1, s / 60)) min"
    }

    private func fit() {
        var coords = route
        if coords.isEmpty { coords = [booking.pickup, booking.dropoff].compactMap { $0?.point.coordinate } }
        if let r = MKCoordinateRegion.fitting(coords, padding: 1.6) {
            withAnimation(.smooth) { camera = .region(r.shiftedForSheet(fraction: 0.55)) }
        }
    }

    // MARK: Card

    private var card: some View {
        VStack(alignment: .leading, spacing: 10) {
            Grabber().frame(maxWidth: .infinity)
            header
            if let quote = booking.quote {
                VStack(spacing: 6) {
                    ForEach(quote.options) { option in optionRow(option) }
                }
                chips
                paymentRow
                actions
            } else if booking.isQuoting {
                ProgressView().frame(maxWidth: .infinity, minHeight: 200)
            } else {
                VStack(spacing: 12) {
                    ErrorText(message: booking.error ?? "We couldn't price this trip.")
                    Button("Try again") { Task { await booking.refreshQuote() } }.buttonStyle(.novaGray)
                }
                .padding(.vertical, 20)
            }
            if booking.quote != nil { ErrorText(message: booking.error) }
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 26)
        .glassCard(radius: 38)
        .padding(.horizontal, 8)
        .padding(.bottom, 8)
        .ignoresSafeArea(edges: .bottom)
    }

    private var header: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 0) {
                Text("Choose a ride").nova(22, .bold, tracking: -0.4)
                HStack(spacing: 0) {
                    Text(tripLine).nova(13).foregroundStyle(Nova.secondary)
                    Button("Fare details") { showFare = true }
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(Nova.cobalt)
                }
            }
            Spacer()
            if booking.quote != nil {
                TimelineView(.periodic(from: .now, by: 1)) { ctx in
                    let left = booking.heldRemaining(at: ctx.date)
                    HStack(spacing: 6) {
                        CountdownRing(progress: Double(left) / Double(max(1, booking.heldTotal)))
                        Text("Held \(left / 60):\(String(format: "%02d", left % 60))").nova(13, .bold).monospacedDigit()
                    }
                    .foregroundStyle(Nova.onTint)
                    .padding(.leading, 4).padding(.trailing, 10).padding(.vertical, 4)
                    .background(Capsule().fill(Nova.tint))
                    .accessibilityLabel("Fare held for \(left / 60) minutes \(left % 60) seconds")
                    .onChange(of: left == 0) { _, expired in
                        if expired { Task { await booking.refreshQuote() } }
                    }
                }
            }
        }
    }

    private var tripLine: String {
        guard let q = booking.quote else { return "Pricing your trip…" }
        let km = Double(q.distanceMeters ?? 0).distanceText
        let min = max(1, (q.durationSeconds ?? 0) / 60)
        return "\(km) · about \(min) min · "
    }

    private func optionRow(_ o: RideOption) -> some View {
        let selected = booking.selectedOption?.productId == o.productId
        let away = booking.minutesAway(o.productId)
        return Button { booking.selectedProductId = o.productId } label: {
            HStack(spacing: 12) {
                Image(systemName: "car.side")
                    .font(.system(size: 20))
                    .foregroundStyle(Color(hex: 0x1C1C1E))
                    .frame(width: 52, height: 36)
                    .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(.white))
                    .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(Nova.separator, lineWidth: 0.5))
                VStack(alignment: .leading, spacing: 0) {
                    HStack(spacing: 6) {
                        Text(o.name).nova(17, .semibold)
                        if booking.fastestProductId == o.productId, (booking.quote?.options.count ?? 0) > 1 {
                            Text("Fastest").nova(11, .bold).foregroundStyle(Nova.onLime)
                                .padding(.horizontal, 6).padding(.vertical, 2)
                                .background(RoundedRectangle(cornerRadius: 6).fill(Nova.lime))
                        }
                    }
                    Text(["\(o.seats ?? 4) seats", away.map { "\($0) min away" } ?? (o.description ?? "")]
                        .filter { !$0.isEmpty }.joined(separator: " · "))
                        .nova(13).foregroundStyle(Nova.secondary)
                }
                Spacer(minLength: 0)
                Text(o.fareCents.dollars).nova(17, .bold)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(selected ? .white : Nova.field))
            .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(selected ? Nova.cobalt : .clear, lineWidth: 2))
            .contentShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .sensoryFeedback(.selection, trigger: selected)
    }

    private var chips: some View {
        HStack(spacing: 8) {
            ForEach(RideNote.allCases) { note in
                let on = booking.notes.contains(note)
                Button {
                    if on { booking.notes.remove(note) } else { booking.notes.insert(note) }
                } label: { ChipLabel(title: note.title, systemImage: note.systemImage, selected: on, height: 32) }
                .buttonStyle(.plain)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
    }

    private var paymentRow: some View {
        HStack(spacing: 10) {
            Menu {
                if !booking.cards.isEmpty {
                    Button { booking.paymentChoice = "card" } label: {
                        Label("\((booking.cards[0].brand ?? "Card").capitalized) •• \(booking.cards[0].last4 ?? "")", systemImage: "creditcard")
                    }
                }
                Button { booking.paymentChoice = "apple_pay" } label: {
                    Label("Apple Pay", systemImage: "apple.logo")
                }
                Button { app.tab = .account } label: { Label("Manage in Wallet", systemImage: "wallet.pass") }
            } label: {
                HStack(spacing: 8) {
                    if booking.paysWithApplePay {
                        HStack(spacing: 1) {
                            Image(systemName: "apple.logo").font(.system(size: 10))
                            Text("Pay").font(.system(size: 11, weight: .medium))
                        }
                        .foregroundStyle(.white)
                        .frame(width: 40, height: 26)
                        .background(RoundedRectangle(cornerRadius: 5).fill(.black))
                    } else {
                        Image(systemName: "creditcard.fill").font(.system(size: 16)).frame(width: 40, height: 26)
                            .background(RoundedRectangle(cornerRadius: 5).fill(Nova.fill))
                    }
                    Text(booking.paymentLabel).nova(15, .semibold)
                    Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Nova.chevron)
                    Spacer(minLength: 0)
                }
                .foregroundStyle(.black)
            }
            Button("Edit pickup") { booking.path.append(.pickup) }
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Nova.cobalt)
        }
        .buttonStyle(.plain)
        .padding(4)
    }

    private var actions: some View {
        HStack(spacing: 8) {
            Button(action: request) {
                if booking.isRequesting { ProgressView().tint(.white) } else { Text(requestTitle) }
            }
            .buttonStyle(.novaPrimary)
            .disabled(booking.isRequesting || booking.selectedOption == nil)

            Button { showSchedule = true } label: {
                Image(systemName: "calendar").font(.system(size: 19, weight: .medium)).foregroundStyle(.black)
                    .frame(width: 52, height: 52).background(Circle().fill(Nova.fill))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Schedule for later")
        }
    }

    private var requestTitle: String {
        let o = booking.selectedOption
        let verb = booking.scheduledAt == nil ? "Request" : "Schedule"
        return "\(verb) \(o?.name ?? "Nova") · \(o?.fareCents.dollars ?? "")"
    }

    private func request() {
        Task {
            guard let ride = await booking.request() else { return }
            if ride.status == .scheduled || booking.scheduledAt != nil {
                ScheduleReminder.schedule(for: ride)
                booking.reset()
                app.tab = .activity
            } else {
                booking.path = [.finding(ride.id)]
            }
        }
    }
}

/// What makes up the quoted price.
struct FareDetailsSheet: View {
    @State private var booking = BookingModel.shared
    var body: some View {
        NavigationStack {
            List {
                if let q = booking.quote {
                    Section {
                        LabeledContent("Distance", value: Double(q.distanceMeters ?? 0).distanceText)
                        LabeledContent("Time", value: "about \(max(1, (q.durationSeconds ?? 0) / 60)) min")
                        if let s = q.surgeMultiplier, s > 1.01 {
                            LabeledContent("Busy-time pricing", value: String(format: "×%.1f", s))
                        }
                    }
                    Section {
                        ForEach(q.options) { o in LabeledContent(o.name, value: o.fareCents.dollars) }
                    } footer: {
                        Text("This is the price you pay. It only changes if the trip changes, for example a new stop or a much longer route.")
                    }
                }
            }
            .navigationTitle("Fare details")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}
