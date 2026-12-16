import MapKit
import SwiftUI

/// Home tab: live map with nearby cars and the "Where to?" card (canvas: Main).
struct HomeView: View {
    @Environment(AppModel.self) private var app
    @State private var booking = BookingModel.shared
    @State private var weather = WeatherWatch.shared
    @State private var camera: MapCameraPosition = .userLocation(fallback: .region(
        MKCoordinateRegion(center: LocationService.fallback, latitudinalMeters: 1600, longitudinalMeters: 1600)))
    @State private var satellite = false
    @State private var cars: [NearbyCar] = []
    @State private var saved: [SavedPlace] = []
    @State private var etaMinutes: [String: Int] = [:]
    @State private var showSearch = false
    @State private var showSchedule = false
    @State private var searchPurpose: SearchPurpose = .destination

    var body: some View {
        @Bindable var booking = booking
        NavigationStack(path: $booking.path) {
            home
                .navigationDestination(for: BookingRoute.self) { route in
                    switch route {
                    case .pickup: PickupView(target: .pickup)
                    case .pin: PickupView(target: .dropoff)
                    case .options: RideOptionsView()
                    case .finding(let id): FindingView(rideId: id)
                    case .trip(let id): TripHostView(rideId: id)
                    case .noDrivers(let id): NoDriversView(rideId: id)
                    case .receipt(let id): ReceiptView(rideId: id)
                    case .lowRating(let id, let stars): LowRatingView(rideId: id, stars: stars)
                    case .fareReview(let id): FareReviewView(rideId: id)
                    case .lostItem(let id): LostItemView(rideId: id)
                    case .support(let id, let title): SupportChatView(ticketId: id, title: title)
                    }
                }
        }
        .sheet(isPresented: $showSearch, onDismiss: { Task { await loadPlaces() } }) {
            SearchView(purpose: searchPurpose) { showSearch = false }
                .presentationDetents([.large])
                .presentationCornerRadius(38)
        }
        .sheet(isPresented: $showSchedule) {
            ScheduleView(mode: .planAhead) {
                showSchedule = false
                searchPurpose = .destination
                showSearch = true
            }
        }
        .task { await resumeActiveRide() }
    }

    private var home: some View {
        ZStack(alignment: .bottom) {
            map
            if locationOff {
                Color(red: 242 / 255, green: 242 / 255, blue: 247 / 255).opacity(0.55)
                    .ignoresSafeArea()
                    .allowsHitTesting(false)
                VStack(spacing: 0) {
                    MovePinHint().padding(.top, 150)
                    Spacer()
                }
                LocationOffCard(onMap: { booking.path = [.pickup] },
                                onType: { searchPurpose = .destination; showSearch = true })
                    .ignoresSafeArea(edges: .bottom)
            } else {
                VStack(spacing: 0) {
                    HStack(alignment: .top) {
                        WeatherChip(hasHome: savedPlace("home") != nil)
                        Spacer()
                        mapControls
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 4)
                    Spacer()
                }
                homeCard
                    .padding(.horizontal, 8)
                    .padding(.bottom, 10)
            }
        }
        .animation(.smooth, value: locationOff)
        .toolbar(.hidden, for: .navigationBar)
        .task(id: "cars") { await pollCars() }
        .task { await loadPlaces() }
        .task { await weather.refresh(at: app.location.coordinate) }
    }

    // MARK: Map

    private var map: some View {
        Map(position: $camera) {
            UserAnnotation()
            ForEach(cars) { car in
                Annotation("Nova car", coordinate: .init(latitude: car.lat, longitude: car.lng), anchor: .center) {
                    CarGlyph(heading: car.heading ?? 0)
                }
                .annotationTitles(.hidden)
            }
        }
        .mapStyle(satellite ? .hybrid(elevation: .flat, pointsOfInterest: .excludingAll) : .nova)
        .ignoresSafeArea()
    }

    private var mapControls: some View {
        VStack(spacing: 0) {
            Menu {
                Picker("Map style", selection: $satellite) {
                    Label("Standard", systemImage: "map").tag(false)
                    Label("Satellite", systemImage: "globe.asia.australia").tag(true)
                }
            } label: {
                Image(systemName: "square.3.layers.3d")
                    .font(.system(size: 19, weight: .medium))
                    .foregroundStyle(Color(hex: 0x1C1C1E))
                    .frame(width: 48, height: 48)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel("Map options")
            Rectangle().fill(Nova.separator).frame(width: 28, height: 0.5)
            Button {
                withAnimation(.smooth) {
                    camera = .userLocation(fallback: .region(MKCoordinateRegion(center: app.location.coordinate, latitudinalMeters: 1600, longitudinalMeters: 1600)))
                }
            } label: {
                Image(systemName: "location.fill")
                    .font(.system(size: 18, weight: .medium))
                    .foregroundStyle(Color(hex: 0x0A84FF))
                    .frame(width: 48, height: 48)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel("Show my location")
        }
        .buttonStyle(.plain)
        .glassControl(RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    // MARK: Card

    private var homeCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Grabber().frame(maxWidth: .infinity)
            Text(greeting).nova(22, .bold, tracking: -0.4).padding(.top, 4)

            HStack(spacing: 8) {
                Button { searchPurpose = .destination; showSearch = true } label: {
                    HStack(spacing: 10) {
                        Image(systemName: "magnifyingglass").font(.system(size: 18, weight: .medium))
                        Text("Where to?").nova(17, .medium)
                        Spacer(minLength: 0)
                    }
                    .foregroundStyle(Nova.tertiary)
                    .padding(.horizontal, 16)
                    .frame(height: 50)
                    .background(Capsule().fill(Nova.fill))
                    .contentShape(Capsule())
                }
                Button { showSchedule = true } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "clock").font(.system(size: 16, weight: .semibold))
                        Text(booking.scheduledAt.map(Self.shortTime) ?? "Now").nova(15, .semibold)
                    }
                    .foregroundStyle(.black)
                    .padding(.horizontal, 14)
                    .frame(height: 50)
                    .background(Capsule().fill(Nova.fill))
                    .contentShape(Capsule())
                }
                .accessibilityLabel("Schedule a ride")
            }
            .buttonStyle(.plain)

            HStack(spacing: 8) {
                placeTile(kind: "home", title: "Home", systemImage: "house", tinted: true)
                placeTile(kind: "work", title: "Work", systemImage: "briefcase", tinted: false)
            }

            ForEach(Preferences.recentPlaces.prefix(2)) { place in
                Button { Task { await booking.book(to: place) } } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "clock")
                            .font(.system(size: 16, weight: .medium))
                            .foregroundStyle(Color(hex: 0x1C1C1E))
                            .frame(width: 36, height: 36)
                            .background(Circle().fill(Nova.fill))
                        VStack(alignment: .leading, spacing: 0) {
                            Text(place.name).nova(16, .semibold).lineLimit(1)
                            Text(place.address ?? "").nova(13).foregroundStyle(Nova.secondary).lineLimit(1)
                        }
                        Spacer(minLength: 0)
                        Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Nova.chevron)
                    }
                    .padding(.vertical, 8)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 12)
        .glassCard(radius: 34)
    }

    private func placeTile(kind: String, title: String, systemImage: String, tinted: Bool) -> some View {
        let place = savedPlace(kind)
        return Button {
            if let place {
                Task { await booking.book(to: Place(placeId: nil, name: place.label ?? title, address: place.address, lat: place.lat, lng: place.lng)) }
            } else {
                searchPurpose = .savePlace(kind)
                showSearch = true
            }
        } label: {
            HStack(spacing: 10) {
                Image(systemName: systemImage).font(.system(size: 18, weight: .medium))
                VStack(alignment: .leading, spacing: 0) {
                    Text(title).nova(15, .bold)
                    Text(tileSubtitle(place)).nova(12).foregroundStyle(tinted ? Nova.onTint : Nova.secondary).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .foregroundStyle(tinted ? Nova.onTint : .black)
            .padding(.horizontal, 12)
            .frame(maxWidth: .infinity)
            .frame(height: 56)
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(tinted ? Nova.tint : Nova.fill))
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func tileSubtitle(_ place: SavedPlace?) -> String {
        guard let place else { return "Add" }
        let suburb = Place(placeId: nil, name: place.label ?? "", address: place.address, lat: place.lat, lng: place.lng).suburb
        if let m = etaMinutes[place.id] { return "\(suburb) · \(m) min" }
        return suburb
    }

    private func savedPlace(_ kind: String) -> SavedPlace? { saved.first { $0.kind == kind } }

    /// Location is off and no pickup has been chosen yet (canvas: LocationOff).
    private var locationOff: Bool { app.location.isDenied && booking.pickup == nil }

    private var greeting: String {
        let h = Calendar.current.component(.hour, from: .now)
        let part = h < 12 ? "Good morning" : (h < 18 ? "Good afternoon" : "Good evening")
        if let name = app.session.user?.firstName, !name.isEmpty { return "\(part), \(name)" }
        return part
    }

    static func shortTime(_ d: Date) -> String { d.formatted(date: .omitted, time: .shortened) }

    // MARK: Data

    private func pollCars() async {
        while !Task.isCancelled {
            if let r = try? await NovaAPI.nearbyDrivers(app.location.point) {
                withAnimation(.linear(duration: 1)) { cars = r.cars }
            }
            try? await Task.sleep(for: .seconds(4))
        }
    }

    private func loadPlaces() async {
        guard let list = try? await NovaAPI.savedPlaces() else { return }
        saved = list
        let from = MKMapItem(location: CLLocation(latitude: app.location.coordinate.latitude, longitude: app.location.coordinate.longitude), address: nil)
        for place in list where place.kind == "home" || place.kind == "work" {
            let request = MKDirections.Request()
            request.source = from
            request.destination = MKMapItem(location: CLLocation(latitude: place.lat, longitude: place.lng), address: nil)
            request.transportType = .automobile
            if let eta = try? await MKDirections(request: request).calculateETA() {
                etaMinutes[place.id] = max(1, Int((eta.expectedTravelTime / 60).rounded()))
            }
        }
    }

    /// Opens the live ride screen when the app starts with a ride in progress.
    private func resumeActiveRide() async {
        guard booking.path.isEmpty, let ride = try? await NovaAPI.activeRide(), ride.status.isLive else { return }
        booking.path = ride.status == .requested ? [.finding(ride.id)] : [.trip(ride.id)]
    }
}

/// "Rain from 5 PM" glass chip (canvas top-left). Hidden when no rain is due.
struct WeatherChip: View {
    var hasHome: Bool
    @State private var weather = WeatherWatch.shared

    var body: some View {
        if let hint = weather.hint {
            Menu {
                Text("Forecast from Apple Weather")
                if let url = weather.legalURL { Link("Weather data sources", destination: url) }
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "cloud.rain")
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(Color(hex: 0x1F5FBF))
                        .frame(width: 30, height: 30)
                        .background(Circle().fill(Color(hex: 0xDCE8FB)))
                    VStack(alignment: .leading, spacing: 0) {
                        Text(title(hint)).nova(13, .semibold, line: 16)
                        Text(subtitle(hint)).nova(13, line: 16).foregroundStyle(Nova.secondary)
                    }
                    .multilineTextAlignment(.leading)
                }
                .foregroundStyle(.black)
                .padding(.leading, 10)
                .padding(.trailing, 14)
                .padding(.vertical, 8)
                .frame(maxWidth: 250, alignment: .leading)
            }
            .buttonStyle(.plain)
            .glassControl(RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
    }

    private func title(_ h: WeatherWatch.Hint) -> String {
        switch h {
        case .rainingNow: "Raining now"
        case .rainFrom(let d): "Rain from \(d.formatted(.dateTime.hour()))"
        }
    }

    private func subtitle(_ h: WeatherWatch.Hint) -> String {
        switch h {
        case .rainingNow: "Drivers may take a little longer"
        case .rainFrom: hasHome ? "Book home early to stay dry" : "Book ahead to stay dry"
        }
    }
}
