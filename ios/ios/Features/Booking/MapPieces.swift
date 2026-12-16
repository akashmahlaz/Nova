import MapKit
import SwiftUI

/// Pickup marker: cobalt dot with a white ring (canvas 22pt).
struct PickupMarker: View {
    var body: some View {
        Circle()
            .fill(Nova.cobalt)
            .frame(width: 22, height: 22)
            .overlay(Circle().strokeBorder(.white, lineWidth: 4))
            .shadow(color: .black.opacity(0.3), radius: 3, y: 2)
    }
}

/// Drop-off marker: black rounded square with a white ring (canvas 20pt).
struct DropoffMarker: View {
    var label: String? = nil
    var body: some View {
        RoundedRectangle(cornerRadius: 5, style: .continuous)
            .fill(.black)
            .frame(width: 20, height: 20)
            .overlay(RoundedRectangle(cornerRadius: 5, style: .continuous).strokeBorder(.white, lineWidth: 4))
            .shadow(color: .black.opacity(0.3), radius: 3, y: 2)
            .overlay(alignment: .bottom) {
                if let label {
                    Text(label)
                        .nova(13, .semibold)
                        .lineLimit(1)
                        .fixedSize()
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .glassCard(radius: 14)
                        .offset(y: -30)
                }
            }
    }
}

/// Muted map style shared by every booking screen.
extension MapStyle {
    static var nova: MapStyle {
        .standard(elevation: .flat, emphasis: .muted, pointsOfInterest: .excludingAll, showsTraffic: false)
    }
}

extension MKCoordinateRegion {
    /// A region that fits every coordinate with some padding.
    static func fitting(_ coords: [CLLocationCoordinate2D], padding: Double = 1.5) -> MKCoordinateRegion? {
        guard let first = coords.first else { return nil }
        var minLat = first.latitude, maxLat = first.latitude, minLng = first.longitude, maxLng = first.longitude
        for c in coords {
            minLat = min(minLat, c.latitude); maxLat = max(maxLat, c.latitude)
            minLng = min(minLng, c.longitude); maxLng = max(maxLng, c.longitude)
        }
        let span = MKCoordinateSpan(latitudeDelta: max(0.005, (maxLat - minLat) * padding),
                                    longitudeDelta: max(0.005, (maxLng - minLng) * padding))
        return MKCoordinateRegion(center: .init(latitude: (minLat + maxLat) / 2, longitude: (minLng + maxLng) / 2), span: span)
    }

    /// Moves the centre south so the content sits in the visible top part above a sheet.
    func shiftedForSheet(fraction: Double = 0.28) -> MKCoordinateRegion {
        var r = self
        r.center.latitude -= span.latitudeDelta * fraction
        r.span.latitudeDelta *= 1 + fraction * 2
        return r
    }
}

/// Small rounded chip used for ride extras and search shortcuts.
struct ChipLabel: View {
    var title: String
    var systemImage: String
    var selected = false
    var tinted = false
    var height: CGFloat = 34

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: systemImage).font(.system(size: 14, weight: .medium))
            Text(title).nova(14, .medium)
        }
        .lineLimit(1)
        .foregroundStyle(selected ? .white : (tinted ? Nova.onTint : .black))
        .padding(.horizontal, 12)
        .frame(height: height)
        .background(Capsule().fill(selected ? Nova.cobalt : (tinted ? Nova.tint : Nova.fill)))
    }
}

/// Grey rounded summary of pickup → drop-off used on several sheets.
struct RouteSummaryRows: View {
    var pickup: String
    var dropoff: String
    var stops: [String] = []

    var body: some View {
        VStack(spacing: 0) {
            row(marker: AnyView(Circle().strokeBorder(Nova.cobalt, lineWidth: 3).frame(width: 10, height: 10)), text: pickup, divider: true)
            ForEach(stops, id: \.self) { stop in
                row(marker: AnyView(Circle().fill(Nova.secondary).frame(width: 8, height: 8)), text: stop, divider: true)
            }
            row(marker: AnyView(RoundedRectangle(cornerRadius: 2).fill(.black).frame(width: 10, height: 10)), text: dropoff, divider: false)
        }
    }

    private func row(marker: AnyView, text: String, divider: Bool) -> some View {
        HStack(spacing: 12) {
            marker.frame(width: 10)
            Text(text).nova(16).lineLimit(1)
            Spacer(minLength: 0)
        }
        .frame(height: 46)
        .overlay(alignment: .bottom) { if divider { Hairline() } }
    }
}

/// Circular countdown ring (fare held, resend…).
struct CountdownRing: View {
    var progress: Double
    var size: CGFloat = 22
    var body: some View {
        ZStack {
            Circle().stroke(Color(hex: 0xD6DAF7), lineWidth: 4)
            Circle().trim(from: 0, to: max(0, min(1, progress)))
                .stroke(Nova.cobalt, style: StrokeStyle(lineWidth: 4, lineCap: .round))
                .rotationEffect(.degrees(-90))
        }
        .frame(width: size, height: size)
        .animation(.linear(duration: 1), value: progress)
    }
}
