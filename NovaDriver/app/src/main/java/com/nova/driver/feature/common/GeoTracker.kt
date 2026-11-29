package com.nova.driver.feature.common

import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.SphericalUtil
import kotlin.math.cos
import kotlin.math.max

/**
 * 2D constant-velocity Kalman filter for noisy GPS coordinates.
 * State: [lat, lng, vLat, vLng] (degrees, degrees/sec).
 * Rejects urban-canyon jumps by weighting each fix by its accuracy (meters).
 */
class GpsKalmanFilter(private val processNoiseMps2: Double = 3.0) {
    private var initialized = false
    private var lastTimeMs = 0L
    private var lat = 0.0
    private var lng = 0.0
    private var vLat = 0.0
    private var vLng = 0.0
    private var variance = 1.0

    fun update(rawLat: Double, rawLng: Double, accuracyMeters: Double = 12.0, nowMs: Long = System.currentTimeMillis()): LatLng {
        val acc = max(accuracyMeters, 3.0)
        if (!initialized) {
            initialized = true
            lat = rawLat
            lng = rawLng
            lastTimeMs = nowMs
            variance = acc * acc
            return LatLng(lat, lng)
        }

        val dt = ((nowMs - lastTimeMs).coerceIn(50L, 15_000L)) / 1000.0
        lastTimeMs = nowMs

        lat += vLat * dt
        lng += vLng * dt
        variance += dt * dt * processNoiseMps2 * processNoiseMps2

        val r = acc * acc
        val k = variance / (variance + r)

        val innovLat = rawLat - lat
        val innovLng = rawLng - lng
        lat += k * innovLat
        lng += k * innovLng
        vLat = (k * innovLat / dt) * 0.6 + vLat * 0.4
        vLng = (k * innovLng / dt) * 0.6 + vLng * 0.4
        variance *= (1.0 - k)

        return LatLng(lat, lng)
    }

    /** Projects forward from the last filtered state when a GPS ping is delayed. */
    fun deadReckon(speedMps: Double, headingDeg: Double, elapsedSec: Double): LatLng? {
        if (!initialized || speedMps < 0.8 || elapsedSec <= 0.0) return if (initialized) LatLng(lat, lng) else null
        val t = elapsedSec.coerceAtMost(6.0)
        val decay = kotlin.math.exp(-0.18 * t)
        val distMeters = speedMps * t * decay
        return SphericalUtil.computeOffset(LatLng(lat, lng), distMeters, headingDeg)
    }
}

/**
 * Snaps [point] onto the closest segment of [route] if within [maxDistMeters].
 */
fun snapToPolyline(point: LatLng, route: List<LatLng>, maxDistMeters: Double = 45.0): LatLng {
    if (route.size < 2) return point
    var best = point
    var bestDist = Double.MAX_VALUE
    val cosLat = cos(Math.toRadians(point.latitude))

    for (i in 0 until route.size - 1) {
        val a = route[i]
        val b = route[i + 1]
        val dx = (b.longitude - a.longitude) * cosLat
        val dy = b.latitude - a.latitude
        val lenSq = dx * dx + dy * dy
        val t = if (lenSq <= 1e-16) 0.0 else {
            (((point.longitude - a.longitude) * cosLat * dx + (point.latitude - a.latitude) * dy) / lenSq).coerceIn(0.0, 1.0)
        }
        val proj = LatLng(a.latitude + t * (b.latitude - a.latitude), a.longitude + t * (b.longitude - a.longitude))
        val d = SphericalUtil.computeDistanceBetween(point, proj)
        if (d < bestDist) {
            bestDist = d
            best = proj
        }
    }
    return if (bestDist <= maxDistMeters) best else point
}
