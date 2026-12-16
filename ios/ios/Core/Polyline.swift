import CoreLocation

/// Decodes a Google encoded polyline (precision 5), as the quote and ride endpoints return.
nonisolated enum Polyline {
    static func decode(_ encoded: String?) -> [CLLocationCoordinate2D] {
        guard let encoded, !encoded.isEmpty else { return [] }
        let bytes = Array(encoded.utf8)
        var coords: [CLLocationCoordinate2D] = []
        var index = 0, lat = 0, lng = 0
        func next() -> Int? {
            var result = 0, shift = 0
            while index < bytes.count {
                let b = Int(bytes[index]) - 63
                index += 1
                result |= (b & 0x1F) << shift
                shift += 5
                if b < 0x20 { return (result & 1) != 0 ? ~(result >> 1) : (result >> 1) }
            }
            return nil
        }
        while index < bytes.count {
            guard let dLat = next(), let dLng = next() else { break }
            lat += dLat; lng += dLng
            coords.append(CLLocationCoordinate2D(latitude: Double(lat) / 1e5, longitude: Double(lng) / 1e5))
        }
        return coords
    }
}
