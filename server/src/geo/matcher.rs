//! Map matching: pull GPS fixes onto the road the car is actually driving.
//!
//! A phone in a city reports a fix 5–30 m off the road (multipath, urban canyons), so a rider
//! watching the live map sees the car drift through buildings and cut corners. Before a fix is
//! broadcast we project it onto the live route to the next stop: the same Google polyline the
//! driver's navigation is following, which is road geometry by definition.
//!
//! Two pieces, both cheap enough to run per ping:
//!   * [decode_polyline] reads Google's encoded polyline format (also used by the apps).
//!   * [snap] projects a point onto the nearest segment in local planar metres.
//!
//! Decoded routes are memoised by their encoded text in [geometry], so the few hundred active
//! rides in a city cost one decode each instead of one per 4-second ping.

use std::{
    collections::hash_map::DefaultHasher,
    hash::{Hash, Hasher},
    sync::{Arc, LazyLock},
};

use dashmap::DashMap;

/// (latitude, longitude) in degrees.
pub type Pt = (f64, f64);

/// Decoded routes, keyed by a hash of the encoded polyline.
static ROUTES: LazyLock<DashMap<u64, Arc<Vec<Pt>>>> = LazyLock::new(DashMap::new);
/// Above this many cached routes the map is cleared (each entry is a live trip's geometry).
const ROUTE_CACHE_MAX: usize = 512;

/// Decodes a Google encoded polyline into (lat, lng) pairs. Malformed input yields the points
/// decoded so far, which is always a usable prefix.
pub fn decode_polyline(encoded: &str) -> Vec<Pt> {
    let mut points = Vec::new();
    let mut bytes = encoded.bytes().peekable();
    let (mut lat, mut lng) = (0i64, 0i64);
    while bytes.peek().is_some() {
        let (Some(dlat), Some(dlng)) = (read_delta(&mut bytes), read_delta(&mut bytes)) else { break };
        lat += dlat;
        lng += dlng;
        points.push((lat as f64 / 1e5, lng as f64 / 1e5));
    }
    points
}

fn read_delta(bytes: &mut std::iter::Peekable<std::str::Bytes<'_>>) -> Option<i64> {
    let mut result = 0i64;
    let mut shift = 0;
    loop {
        let byte = i64::from(bytes.next()?) - 63;
        result |= (byte & 0x1f) << shift;
        shift += 5;
        if byte < 0x20 {
            break;
        }
        if shift > 60 {
            return None; // longer than any real coordinate delta: stop instead of overflowing
        }
    }
    // Zig-zag: the low bit is the sign.
    Some(if result & 1 != 0 { !(result >> 1) } else { result >> 1 })
}

/// The decoded geometry of `encoded`, memoised. Callers get a shared `Arc`, so a busy route is
/// decoded once and then only borrowed.
pub fn geometry(encoded: &str) -> Arc<Vec<Pt>> {
    let mut hasher = DefaultHasher::new();
    encoded.hash(&mut hasher);
    let key = hasher.finish();
    if let Some(hit) = ROUTES.get(&key) {
        return hit.value().clone();
    }
    let geom = Arc::new(decode_polyline(encoded));
    if ROUTES.len() >= ROUTE_CACHE_MAX {
        ROUTES.clear();
    }
    ROUTES.insert(key, geom.clone());
    geom
}

/// Projects `point` onto the closest segment of `route`, returning the point on the road.
/// `None` when the route has fewer than two points or the closest road is farther than `max_m`
/// (a car in a car park, or a wrong turn, is broadcast where it really is).
pub fn snap(point: Pt, route: &[Pt], max_m: f64) -> Option<Pt> {
    if route.len() < 2 {
        return None;
    }
    let m_per_deg_lat = 111_320.0;
    let m_per_deg_lng = 111_320.0 * point.0.to_radians().cos().abs().max(0.05);
    let mut best: Option<(f64, Pt)> = None;

    for seg in route.windows(2) {
        // Local planar metres relative to `point`, so distances are true metres at this latitude.
        let ax = (seg[0].1 - point.1) * m_per_deg_lng;
        let ay = (seg[0].0 - point.0) * m_per_deg_lat;
        let dx = (seg[1].1 - point.1) * m_per_deg_lng - ax;
        let dy = (seg[1].0 - point.0) * m_per_deg_lat - ay;
        let len2 = dx * dx + dy * dy;
        // t along the segment of the foot of the perpendicular from the fix.
        let t = if len2 <= 1e-9 { 0.0 } else { (-(ax * dx + ay * dy) / len2).clamp(0.0, 1.0) };
        let (px, py) = (ax + t * dx, ay + t * dy);
        let dist = (px * px + py * py).sqrt();
        if best.is_none_or(|(d, _)| dist < d) {
            best = Some((dist, (point.0 + py / m_per_deg_lat, point.1 + px / m_per_deg_lng)));
        }
    }
    best.filter(|(dist, _)| *dist <= max_m).map(|(_, at)| at)
}

#[cfg(test)]
mod tests {
    use super::*;

    // Google's own example: "_p~iF~ps|U_ulLnnqC_mqNvxq`@"
    #[test]
    fn decodes_a_known_polyline() {
        let pts = decode_polyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@");
        assert_eq!(pts.len(), 3);
        assert!((pts[0].0 - 38.5).abs() < 1e-6 && (pts[0].1 - -120.2).abs() < 1e-6);
        assert!((pts[2].0 - 43.252).abs() < 1e-6 && (pts[2].1 - -126.453).abs() < 1e-6);
    }

    #[test]
    fn snaps_onto_the_segment() {
        // A straight road due north at 0.0000 longitude; a fix 30 m east of it.
        let route = [(0.0, 0.0), (0.01, 0.0)];
        let at = (0.005, 30.0 / 111_320.0);
        let snapped = snap(at, &route, 60.0).expect("within 60 m");
        assert!(snapped.1.abs() < 1e-9, "pulled back onto the road: {snapped:?}");
        assert!((snapped.0 - 0.005).abs() < 1e-9);
    }

    #[test]
    fn leaves_far_off_fixes_alone() {
        let route = [(0.0, 0.0), (0.01, 0.0)];
        assert!(snap((0.005, 0.01), &route, 60.0).is_none());
    }
}
