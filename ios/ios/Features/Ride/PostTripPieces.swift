import CoreLocation
import MapKit
import SwiftUI

/// Shared parts of the after-ride screens (TripEnd, Receipt, LowRating, FareReview, LostItem).

/// Back button and centred title on the grey screens.
struct GreyPageHeader: View {
    var title: String?
    var onBack: () -> Void
    var trailing: AnyView?

    init(title: String? = nil, onBack: @escaping () -> Void, trailing: AnyView? = nil) {
        self.title = title
        self.onBack = onBack
        self.trailing = trailing
    }

    var body: some View {
        HStack {
            WhiteCircleButton(systemImage: "chevron.left", label: "Back", action: onBack)
            Spacer()
            if let title { Text(title).nova(17, .semibold) }
            Spacer()
            if let trailing { trailing } else { Color.clear.frame(width: 44, height: 44) }
        }
    }
}

struct WhiteCircleButton: View {
    var systemImage: String
    var label: String
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: systemImage).font(.system(size: 18, weight: .semibold)).foregroundStyle(.black)
                .frame(width: 44, height: 44)
                .background(Circle().fill(.white).shadow(color: .black.opacity(0.06), radius: 1.5, y: 1))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// Lays chips out in rows, centred, wrapping like CSS flex-wrap.
struct WrapLayout: Layout {
    var spacing: CGFloat = 8
    var center = true

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(width: proposal.width ?? .infinity, subviews: subviews)
        let height = rows.map(\.height).reduce(0, +) + spacing * CGFloat(max(0, rows.count - 1))
        let width = rows.map(\.width).max() ?? 0
        return CGSize(width: proposal.width ?? width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(width: bounds.width, subviews: subviews) {
            var x = center ? bounds.minX + (bounds.width - row.width) / 2 : bounds.minX
            for i in row.items {
                let size = subviews[i].sizeThatFits(.unspecified)
                subviews[i].place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + spacing
        }
    }

    private struct Row { var items: [Int] = []; var width: CGFloat = 0; var height: CGFloat = 0 }

    private func arrange(width: CGFloat, subviews: Subviews) -> [Row] {
        var rows: [Row] = []
        var row = Row()
        for (i, v) in subviews.enumerated() {
            let size = v.sizeThatFits(.unspecified)
            let needed = row.items.isEmpty ? size.width : row.width + spacing + size.width
            if needed > width, !row.items.isEmpty {
                rows.append(row)
                row = Row()
            }
            row.width = row.items.isEmpty ? size.width : row.width + spacing + size.width
            row.height = max(row.height, size.height)
            row.items.append(i)
        }
        if !row.items.isEmpty { rows.append(row) }
        return rows
    }
}

/// Selectable chip: tint when on; grey fill (or white with a hairline) when off.
struct TagChip: View {
    var title: String
    var on: Bool
    var height: CGFloat = 34
    var whiteOff = false
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(on ? Nova.onTint : .black)
                .padding(.horizontal, 12)
                .frame(height: height)
                .background {
                    Capsule().fill(on ? Nova.tint : (whiteOff ? .white : Nova.fill))
                }
                .overlay {
                    if whiteOff && !on { Capsule().stroke(Nova.separator, lineWidth: 0.5) }
                }
                .fixedSize()
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// "Label ........ value" line used on the receipt.
struct ValueLine: View {
    var label: String
    var value: String
    var size: CGFloat = 15
    var weight: Font.Weight = .regular
    var color: Color = .black
    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(label)
            Spacer(minLength: 12)
            Text(value).multilineTextAlignment(.trailing)
        }
        .font(.system(size: size, weight: weight))
        .tracking(-0.2)
        .foregroundStyle(color)
        .padding(.vertical, 6)
        .accessibilityElement(children: .combine)
    }
}

/// The ride's route, quoted (cobalt) on a non-interactive map.
struct RouteMapCard: View {
    var ride: Ride
    var height: CGFloat
    var radius: CGFloat = 22

    var body: some View {
        let route = Polyline.decode(ride.polyline)
        let coords = route.count > 1 ? route : [ride.pickupCoordinate, ride.dropoffCoordinate]
        let region = MKCoordinateRegion.fitting(coords, padding: 1.5)
        Map(initialPosition: region.map { MapCameraPosition.region($0) } ?? MapCameraPosition.automatic, interactionModes: []) {
            if route.count > 1 {
                MapPolyline(coordinates: route).stroke(.white, style: StrokeStyle(lineWidth: 9, lineCap: .round, lineJoin: .round))
                MapPolyline(coordinates: route).stroke(Nova.cobalt, style: StrokeStyle(lineWidth: 5, lineCap: .round, lineJoin: .round))
            }
            Annotation("Pickup", coordinate: ride.pickupCoordinate, anchor: .center) {
                Circle().fill(Nova.cobalt).frame(width: 22, height: 22)
                    .overlay(Circle().stroke(.white, lineWidth: 4))
                    .shadow(color: .black.opacity(0.3), radius: 3, y: 2)
            }
            .annotationTitles(.hidden)
            Annotation("Drop-off", coordinate: ride.dropoffCoordinate, anchor: .center) {
                RoundedRectangle(cornerRadius: 5).fill(.black).frame(width: 20, height: 20)
                    .overlay(RoundedRectangle(cornerRadius: 5).stroke(.white, lineWidth: 4))
                    .shadow(color: .black.opacity(0.3), radius: 3, y: 2)
            }
            .annotationTitles(.hidden)
        }
        .mapStyle(.nova)
        .allowsHitTesting(false)
        .frame(height: height)
        .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
        .accessibilityLabel("Map of your route from \(ride.pickupTitle) to \(ride.dropoffTitle)")
    }
}

extension Ride {
    /// How the ride was paid, as the receipt shows it.
    var paymentText: String {
        switch paymentMethod {
        case "apple_pay"?: return "Apple Pay"
        case "cash"?: return "Cash"
        case "card"?, nil: return BookingModel.shared.cards.first.map { "\(($0.brand ?? "Card").capitalized) •• \($0.last4 ?? "")" } ?? "Card"
        case let other?: return other.replacingOccurrences(of: "_", with: " ").capitalized
        }
    }

    /// Minutes from start to end of the trip.
    var tripMinutes: Int? {
        guard let s = startedAt, let e = endedAt else { return durationSeconds.map { max(1, $0 / 60) } }
        return max(1, Int(e.timeIntervalSince(s) / 60))
    }

    /// GST included in a NZ price (15%, so 3/23 of the total).
    static func gst(of cents: Int) -> Int { Int((Double(cents) * 3 / 23).rounded()) }
}
