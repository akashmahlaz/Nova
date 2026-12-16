import MapKit
import SwiftUI

/// Drag-the-map pin to confirm a pickup or drop a destination (canvas: Pickup).
struct PickupView: View {
    enum Target { case pickup, dropoff }
    var target: Target

    @Environment(AppModel.self) private var app
    @State private var booking = BookingModel.shared
    @State private var weather = WeatherWatch.shared
    @State private var camera: MapCameraPosition = .automatic
    @State private var place: Place?
    @State private var spots: [Place] = []
    @State private var walk: MKRoute?
    @State private var cardHeight: CGFloat = 300
    @State private var moving = false
    @State private var loading = false

    var body: some View {
        GeometryReader { geo in
            let top = geo.safeAreaInsets.top
            let screenHeight = geo.size.height + top + geo.safeAreaInsets.bottom
            // Pin tip sits in the middle of the map area left above the card.
            let tipOnScreen = max(top + 120, (screenHeight - cardHeight - 8) / 2 + 24)
            let pin = CGPoint(x: geo.size.width / 2, y: tipOnScreen - top)
            let frame = geo.frame(in: .global)
            let pinGlobal = CGPoint(x: frame.minX + pin.x, y: frame.minY + pin.y)
            ZStack(alignment: .topLeading) {
                MapReader { proxy in
                    Map(position: $camera) {
                        UserAnnotation()
                        if let walk, target == .pickup {
                            MapPolyline(walk.polyline)
                                .stroke(Color(hex: 0x0A84FF), style: StrokeStyle(lineWidth: 4, lineCap: .round, dash: [1, 7]))
                        }
                        ForEach(spots) { spot in
                            Annotation(spot.name, coordinate: spot.point.coordinate, anchor: .leading) {
                                Button { moveTo(spot) } label: { SpotLabel(name: spot.name) }.buttonStyle(.plain)
                            }
                            .annotationTitles(.hidden)
                        }
                    }
                    .mapStyle(.nova)
                    .onMapCameraChange(frequency: .continuous) { _ in moving = true }
                    .onMapCameraChange(frequency: .onEnd) { _ in
                        moving = false
                        if let c = proxy.convert(pinGlobal, from: .global) { Task { await settle(at: c) } }
                    }
                    .ignoresSafeArea()
                }

                CenterPin(label: target == .pickup ? "Pickup here" : "Drop-off here", lifted: moving)
                    .position(x: pin.x, y: pin.y - 31)
                    .allowsHitTesting(false)

                GlassCircleButton(systemImage: "chevron.left", label: "Back") { leave() }
                    .padding(.leading, 16)

                VStack { Spacer(); card }
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
        .onAppear(perform: start)
    }

    // MARK: Card

    private var card: some View {
        VStack(alignment: .leading, spacing: 14) {
            Grabber().frame(maxWidth: .infinity)
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(target == .pickup ? "Confirm your pickup" : "Set your destination").nova(22, .bold, tracking: -0.4)
                    Text("Drag the map to move the pin").nova(15).foregroundStyle(Nova.secondary)
                }
                Spacer()
                Button(action: leave) {
                    Image(systemName: "xmark").font(.system(size: 16, weight: .semibold)).foregroundStyle(.black)
                        .frame(width: 44, height: 44).background(Circle().fill(Nova.fill))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
            }

            HStack(spacing: 12) {
                Image(systemName: "mappin")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(Nova.cobalt)
                    .frame(width: 40, height: 40)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Nova.tint))
                VStack(alignment: .leading, spacing: 0) {
                    Text(place?.name ?? "Finding the address…").nova(17, .semibold).lineLimit(1)
                    Text(detail).nova(13).foregroundStyle(Nova.secondary).lineLimit(1)
                }
                Spacer(minLength: 0)
                if loading { ProgressView() }
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))

            if target == .pickup, weather.isRainingNow {
                HStack(spacing: 10) {
                    Image(systemName: "cloud.rain").font(.system(size: 18)).foregroundStyle(Color(hex: 0x1F5FBF))
                    Text("\(Text("Raining now.").bold()) Wait somewhere dry. We'll tell you when your driver is close.")
                        .nova(14, line: 19)
                        .foregroundStyle(Color(hex: 0x133B78))
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color(hex: 0xE8F1FF)))
            }

            Button(target == .pickup ? "Confirm pickup" : "Confirm destination", action: confirm)
                .buttonStyle(.novaPrimary)
                .disabled(place == nil || loading || moving)
        }
        .padding(.horizontal, 20)
        .padding(.top, 8)
        .padding(.bottom, 28)
        .glassCard(radius: 38)
        .padding(.horizontal, 8)
        .padding(.bottom, 8)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { cardHeight = $0 }
        .ignoresSafeArea(edges: .bottom)
    }

    private var detail: String {
        guard target == .pickup else { return place?.address ?? "" }
        if let walk {
            let m = max(1, Int((walk.expectedTravelTime / 60).rounded()))
            return "\(m) min walk · drivers can stop here"
        }
        return place?.address ?? "Drivers can stop here"
    }

    // MARK: Logic

    private func start() {
        let start = target == .pickup ? (booking.pickup?.point.coordinate ?? app.location.coordinate)
                                      : (booking.dropoff?.point.coordinate ?? app.location.coordinate)
        let region = MKCoordinateRegion(center: start, latitudinalMeters: 500, longitudinalMeters: 500).shiftedForSheet(fraction: 0.22)
        camera = .region(region)
    }

    private func settle(at c: CLLocationCoordinate2D) async {
        loading = true
        defer { loading = false }
        let p = LatLng(c)
        if let found = try? await NovaAPI.reverse(p) {
            // Keep the exact pin position: drivers go where the pin is.
            place = Place(placeId: found.placeId, name: found.name, address: found.address, lat: p.lat, lng: p.lng)
        } else {
            place = Place(placeId: nil, name: "Pinned location", address: nil, lat: p.lat, lng: p.lng)
        }
        if target == .pickup {
            if spots.isEmpty, let near = try? await NovaAPI.nearby(p) { spots = Array(near.prefix(4)) }
            await walkRoute(to: c)
        }
    }

    private func walkRoute(to c: CLLocationCoordinate2D) async {
        guard app.location.isAuthorized else { walk = nil; return }
        let user = app.location.coordinate
        let request = MKDirections.Request()
        request.source = MKMapItem(location: CLLocation(latitude: user.latitude, longitude: user.longitude), address: nil)
        request.destination = MKMapItem(location: CLLocation(latitude: c.latitude, longitude: c.longitude), address: nil)
        request.transportType = .walking
        walk = try? await MKDirections(request: request).calculate().routes.first
    }

    private func moveTo(_ spot: Place) {
        withAnimation(.smooth) {
            camera = .region(MKCoordinateRegion(center: spot.point.coordinate, latitudinalMeters: 500, longitudinalMeters: 500).shiftedForSheet(fraction: 0.22))
        }
    }

    private func confirm() {
        guard let place else { return }
        booking.path.removeAll { $0 == .pickup || $0 == .pin }
        switch target {
        case .pickup:
            booking.pickup = place
            booking.pickupIsCurrentLocation = false
            booking.quote = nil
            if booking.dropoff != nil, !booking.path.contains(.options) { booking.path.append(.options) }
        case .dropoff:
            Task { await booking.book(to: place) }
        }
    }

    private func leave() {
        booking.path.removeAll { $0 == .pickup || $0 == .pin }
    }
}

/// Floating "Pickup here" flag with a stem and ground shadow (canvas: 92pt wide).
struct CenterPin: View {
    var label: String
    var lifted: Bool
    var body: some View {
        VStack(spacing: 0) {
            Text(label)
                .nova(13, .bold)
                .foregroundStyle(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(Capsule().fill(Nova.cobalt))
                .shadow(color: Nova.cobalt.opacity(0.4), radius: 8, y: 6)
            Rectangle().fill(Nova.cobalt).frame(width: 3, height: 26)
            Ellipse().fill(.black.opacity(0.25)).frame(width: 14, height: 6)
                .scaleEffect(lifted ? 0.7 : 1)
        }
        .offset(y: lifted ? -8 : 0)
        .animation(.spring(duration: 0.25), value: lifted)
    }
}

/// Suggested pickup spot: white dot with cobalt ring and a label.
struct SpotLabel: View {
    var name: String
    var body: some View {
        HStack(spacing: 6) {
            Circle().fill(.white).frame(width: 12, height: 12).overlay(Circle().strokeBorder(Nova.cobalt, lineWidth: 3))
            Text(name)
                .nova(12, .semibold)
                .foregroundStyle(Nova.tertiary)
                .padding(.horizontal, 6)
                .padding(.vertical, 2)
                .background(RoundedRectangle(cornerRadius: 8).fill(.white.opacity(0.85)))
        }
    }
}
