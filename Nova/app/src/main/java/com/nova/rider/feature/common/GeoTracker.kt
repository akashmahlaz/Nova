package com.nova.rider.feature.common

import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.SphericalUtil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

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
    private var variance = 1.0 // position variance in m^2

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

        // Predict step
        lat += vLat * dt
        lng += vLng * dt
        variance += dt * dt * processNoiseMps2 * processNoiseMps2

        // Kalman gain
        val r = acc * acc
        val k = variance / (variance + r)

        // Update state & velocity estimate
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
        val decay = exp(-0.18 * t) // gentle deceleration if ping stays missing
        val distMeters = speedMps * t * decay
        return SphericalUtil.computeOffset(LatLng(lat, lng), distMeters, headingDeg)
    }
}

/**
 * Snaps [point] onto the closest segment of [route] if within [maxDistMeters].
 * Keeps the car locked onto the road geometry instead of cutting across blocks.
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

/** Computes a dead-reckoned offset from raw [lat]/[lng] using [speedMps] and [headingDeg]. */
fun deadReckonOffset(lat: Double, lng: Double, speedMps: Double, headingDeg: Double, elapsedSec: Double): LatLng {
    val t = elapsedSec.coerceIn(0.0, 6.0)
    val d = speedMps * t * exp(-0.18 * t)
    val rad = Math.toRadians(headingDeg)
    val dLat = (d * cos(rad)) / 111_320.0
    val dLng = (d * sin(rad)) / (111_320.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.1))
    return LatLng(lat + dLat, lng + dLng)
}
