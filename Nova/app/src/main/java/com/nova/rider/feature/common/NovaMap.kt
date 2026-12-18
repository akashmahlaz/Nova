package com.nova.rider.feature.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import com.google.maps.android.SphericalUtil
import com.google.maps.android.compose.MarkerState
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.RoundCap
import com.google.maps.android.PolyUtil
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberUpdatedMarkerState
import com.nova.designsystem.components.MapBackdrop
import com.nova.designsystem.components.MapOverlayScope
import com.nova.designsystem.theme.NovaTheme
import com.nova.rider.BuildConfig
import com.nova.rider.R
import com.nova.rider.data.auth.GeoPoint

/**
 * The real Google map, dressed in Nova's map palette so it reads like the designed MapBackdrop.
 *
 * Practices applied:
 *   * Map chrome is off (zoom buttons, toolbar, compass, POI icons): sheets and FABs own the UI, as
 *     in every major ride-hailing app. Tilt/rotate are off so north stays up and pins stay legible.
 *   * `contentPadding` tells the map which part is hidden under the bottom sheet, so camera fits
 *     and the Google logo (required attribution) stay in the visible area.
 *   * With no MAPS_API_KEY configured the drawn [MapBackdrop] is shown instead of a blank grey map,
 *     so the app still works in development.
 */
@Composable
fun NovaMap(
    cameraPositionState: CameraPositionState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    showMyLocation: Boolean = false,
    gesturesEnabled: Boolean = true,
    fallback: MapOverlayScope.() -> Unit = {},
    content: @Composable @GoogleMapComposable () -> Unit = {},
) {
    if (!BuildConfig.MAPS_ENABLED) {
        MapBackdrop(modifier, overlay = fallback)
        return
    }
    val nova = NovaTheme.colors
    val scheme = MaterialTheme.colorScheme
    val style = remember(nova.mapLand, nova.mapWater, nova.mapPark, nova.mapRoad, scheme.onSurfaceVariant, scheme.surface) {
        MapStyleOptions(
            novaMapStyle(
                land = nova.mapLand, water = nova.mapWater, park = nova.mapPark, road = nova.mapRoad,
                label = scheme.onSurfaceVariant, labelHalo = scheme.surface,
            ),
        )
    }
    GoogleMap(
        modifier = modifier.fillMaxSize(),
        cameraPositionState = cameraPositionState,
        contentPadding = contentPadding,
        // The cloud map ID carries the look; the JSON style is only used without one.
        googleMapOptionsFactory = { com.google.android.gms.maps.GoogleMapOptions().apply { if (BuildConfig.MAPS_MAP_ID.isNotBlank()) mapId(BuildConfig.MAPS_MAP_ID) } },
        properties = MapProperties(isMyLocationEnabled = showMyLocation, mapStyleOptions = style.takeIf { BuildConfig.MAPS_MAP_ID.isBlank() }),
        uiSettings = MapUiSettings(
            compassEnabled = false,
            indoorLevelPickerEnabled = false,
            mapToolbarEnabled = false,
            myLocationButtonEnabled = false,
            rotationGesturesEnabled = false,
            tiltGesturesEnabled = false,
            zoomControlsEnabled = false,
            scrollGesturesEnabled = gesturesEnabled,
            zoomGesturesEnabled = gesturesEnabled,
        ),
        content = content,
    )
}

/** Pickup: the design's hollow ring. */
@Composable
@GoogleMapComposable
fun PickupMarker(at: GeoPoint) {
    val ink = MaterialTheme.colorScheme.onSurface
    MarkerComposable(ink, state = rememberUpdatedMarkerState(at.toLatLng()), anchor = Offset(0.5f, 0.5f)) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White).border(5.dp, ink, CircleShape))
    }
}

/** Intermediate stop: the design's tertiary dot. */
@Composable
@GoogleMapComposable
fun StopMarker(at: GeoPoint) {
    val fill = MaterialTheme.colorScheme.tertiary
    MarkerComposable(fill, state = rememberUpdatedMarkerState(at.toLatLng()), anchor = Offset(0.5f, 0.5f)) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(fill))
        }
    }
}

/** Drop-off: the design's rounded square with a white core. */
@Composable
@GoogleMapComposable
fun DestinationMarker(at: GeoPoint) {
    val ink = MaterialTheme.colorScheme.onSurface
    MarkerComposable(ink, state = rememberUpdatedMarkerState(at.toLatLng()), anchor = Offset(0.5f, 0.5f)) {
        Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(ink), contentAlignment = Alignment.Center) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(Color.White))
        }
    }
}

/** A GPS fix older than this (ms) is treated as late, and the car coasts forward instead. */
private const val FIX_STALE_MS = 4_200L
/** Past this much silence the car stops being projected: a lost connection must not drive it away. */
private const val MAX_DRIFT_SECS = 30.0

/**
 * Marker state shared by the moving cars: the filtered fix (Kalman + road snapping), a glide
 * animation between fixes, and dead reckoning when a ping is late. Owns the effects so both
 * markers behave identically.
 */
private class GlidingCarState(val marker: MarkerState, val rotation: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>)

@Composable
private fun rememberGlidingCar(
    at: GeoPoint,
    heading: Float?,
    speedMps: Double?,
    accuracyMeters: Double,
    route: List<LatLng>,
): GlidingCarState {
    val kalman = remember { GpsKalmanFilter() }
    val marker = remember { MarkerState(at.toLatLng()) }
    val rotation = remember { Animatable(heading ?: 0f) }
    // Where the car is heading next: the smoothed fix, or a projected point between fixes.
    var goal by remember { mutableStateOf(at.toLatLng()) }
    var goalVersion by remember { mutableIntStateOf(0) }
    // When the last real fix was applied. Dead reckoning starts only once pings are late.
    var fixedAt by remember { mutableLongStateOf(0L) }

    LaunchedEffect(at.lat, at.lng, accuracyMeters) {
        val smoothed = kalman.update(at.lat, at.lng, accuracyMeters)
        // On a known route the car sits on the road, never on a rooftop across the block.
        goal = if (route.size >= 2) snapToPolyline(smoothed, route) else smoothed
        fixedAt = System.currentTimeMillis()
        goalVersion++
    }

    // Glide to each new goal. A newer goal cancels the glide and continues from where the car is,
    // so the movement stays continuous instead of jumping back to the last fix.
    LaunchedEffect(goalVersion) {
        val from = marker.position
        val to = goal
        val moved = SphericalUtil.computeDistanceBetween(from, to)
        if (moved < 0.5) return@LaunchedEffect
        if (heading == null && moved > 5) launch { rotation.turnTo(SphericalUtil.computeHeading(from, to).toFloat()) }
        if (moved > 2_000) { marker.position = to; return@LaunchedEffect }
        // Short corrections ease quickly; real fix-to-fix hops take the fix interval.
        Animatable(0f).animateTo(1f, tween(if (moved > 60) 3_600 else 900, easing = LinearEasing)) {
            marker.position = SphericalUtil.interpolate(from, to, value.toDouble())
        }
    }

    // Dead reckoning: while moving, a late fix is bridged by projecting the last filtered state
    // forward along the current course (and onto the road when there is one).
    LaunchedEffect(speedMps, heading, fixedAt, route) {
        val speed = speedMps ?: return@LaunchedEffect
        val bearing = heading?.toDouble() ?: return@LaunchedEffect
        if (speed <= 0.8) return@LaunchedEffect
        while (true) {
            delay(1_000)
            val elapsed = (System.currentTimeMillis() - fixedAt) / 1_000.0
            if (elapsed * 1_000 < FIX_STALE_MS) continue
            // Give up after half a minute of silence: the ride has probably ended or the socket died.
            if (elapsed > MAX_DRIFT_SECS) break
            val projected = kalman.deadReckon(speed, bearing, elapsed) ?: continue
            goal = if (route.size >= 2) snapToPolyline(projected, route, 60.0) else projected
            goalVersion++
        }
    }

    LaunchedEffect(heading) { heading?.let { rotation.turnTo(it) } }
    return GlidingCarState(marker, rotation)
}

/**
 * The assigned driver's car. Fixes arrive about every 4 s: each one is smoothed by a Kalman filter
 * (weighted by its GPS accuracy), snapped to the route when we have one, and the car glides between
 * them so it never lags. When a fix is late and the car is moving, dead reckoning keeps it rolling.
 * Without a heading the bearing of travel is used. Jumps over 2 km (reconnect) snap instead of
 * sliding across town.
 */
@Composable
@GoogleMapComposable
fun DriverCarMarker(
    at: GeoPoint,
    heading: Float? = null,
    speedMps: Double? = null,
    accuracyMeters: Double = 12.0,
    routeEncoded: String? = null,
) {
    val fill = MaterialTheme.colorScheme.primary
    val route = remember(routeEncoded) { routeEncoded?.let(::decodeRoute).orEmpty() }
    val car = rememberGlidingCar(at, heading, speedMps, accuracyMeters, route)
    MarkerComposable(
        fill, state = car.marker, anchor = Offset(0.5f, 0.5f), flat = true, rotation = car.rotation.value,
        contentDescription = "Your driver",
    ) {
        TopDownCar(Modifier.size(width = 26.dp, height = 48.dp), body = Color.White)
    }
}

/**
 * A free car near the rider (Home map, before booking). Same filtering and gliding as
 * [DriverCarMarker], smaller and in the neutral ink colour so the rider's own driver stands out
 * later. Turns only after a real move, so GPS jitter doesn't spin the car.
 */
@Composable
@GoogleMapComposable
fun NearbyCarMarker(at: GeoPoint, heading: Float? = null) {
    val ink = MaterialTheme.colorScheme.onSurface
    val car = rememberGlidingCar(at, heading, speedMps = null, accuracyMeters = 15.0, route = emptyList())
    MarkerComposable(ink, state = car.marker, anchor = Offset(0.5f, 0.5f), flat = true, rotation = car.rotation.value, contentDescription = "Nearby car") {
        TopDownCar(Modifier.size(width = 22.dp, height = 40.dp), body = Color.White)
    }
}

/**
 * A car seen from above, nose pointing up (north), like the cars on Uber's map: photorealistic
 * top-down sedan sprite with soft ground shadow; the marker's rotation turns it to the car's heading.
 */
@Composable
fun TopDownCar(modifier: Modifier = Modifier, body: Color = Color.White) {
    Image(
        painter = painterResource(id = R.drawable.ic_map_car),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

/** Turns to [degrees] by the shortest way (350° -> 10° is +20°, not -340°). */
private suspend fun Animatable<Float, *>.turnTo(degrees: Float) {
    val delta = ((degrees - value) % 360f + 540f) % 360f - 180f
    animateTo(value + delta, tween(600))
}

/**
 * A real map around one place (the pickup), for edge states that sit on top of the map. The drawn
 * backdrop shows when there's no Maps key or no place yet. [dimmed] lays a scrim over it for dialogs.
 */
@Composable
fun PlaceMap(at: GeoPoint?, modifier: Modifier = Modifier, dimmed: Boolean = false, zoom: Float = 15f, fallback: MapOverlayScope.() -> Unit = {}) {
    if (at == null || !BuildConfig.MAPS_ENABLED) {
        MapBackdrop(modifier, dimmed = dimmed, overlay = fallback)
        return
    }
    val camera = com.google.maps.android.compose.rememberCameraPositionState {
        position = com.google.android.gms.maps.model.CameraPosition.fromLatLngZoom(at.toLatLng(), zoom)
    }
    Box(modifier.fillMaxSize()) {
        NovaMap(cameraPositionState = camera, gesturesEnabled = !dimmed) { PickupMarker(at) }
        if (dimmed) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)))
    }
}

/** Route line from a Google encoded polyline (as returned by our /v1/rides/quote). */
@Composable
@GoogleMapComposable
fun RouteLine(encoded: String) {
    val points = remember(encoded) { decodeRoute(encoded) }
    if (points.size < 2) return
    Polyline(
        points = points,
        color = MaterialTheme.colorScheme.primary,
        width = 14f,
        jointType = JointType.ROUND,
        startCap = RoundCap(),
        endCap = RoundCap(),
    )
}

fun GeoPoint.toLatLng() = LatLng(lat, lng)
fun LatLng.toGeoPoint() = GeoPoint(latitude, longitude)

fun decodeRoute(encoded: String): List<LatLng> =
    if (encoded.isBlank()) emptyList() else runCatching { PolyUtil.decode(encoded) }.getOrDefault(emptyList())

/** Animate so every point is visible inside the map's content padding. */
suspend fun CameraPositionState.fitTo(points: List<LatLng>, paddingPx: Int = 120) {
    if (points.isEmpty()) return
    try {
        if (points.size == 1) animate(CameraUpdateFactory.newLatLngZoom(points.first(), 15f))
        else {
            val bounds = LatLngBounds.builder().apply { points.forEach(::include) }.build()
            // newLatLngBounds throws before the map has been laid out (or with padding larger than
            // the map); fall back to centring, and never let a camera move crash the screen.
            try { animate(CameraUpdateFactory.newLatLngBounds(bounds, paddingPx)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { runCatching { move(CameraUpdateFactory.newLatLngZoom(bounds.center, 12f)) } }
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (_: Exception) { /* map not ready; the next fix or fit will place the camera */ }
}

/**
 * Google Maps JSON style built from Nova's design tokens, so dark mode and palette changes in the
 * design system flow into the map. POI and transit icons are hidden to keep the map calm under
 * pickup/drop-off markers.
 */
private fun novaMapStyle(land: Color, water: Color, park: Color, road: Color, label: Color, labelHalo: Color): String {
    fun hex(c: Color) = String.format(java.util.Locale.US, "#%06X", c.toArgb() and 0xFFFFFF)
    fun rule(feature: String?, element: String, stylers: String): String {
        val f = feature?.let { "\"featureType\":\"$it\"," }.orEmpty()
        return "{$f\"elementType\":\"$element\",\"stylers\":[$stylers]}"
    }
    return listOf(
        rule(null, "geometry", "{\"color\":\"${hex(land)}\"}"),
        rule("water", "geometry", "{\"color\":\"${hex(water)}\"}"),
        rule("poi.park", "geometry", "{\"color\":\"${hex(park)}\"}"),
        rule("road", "geometry", "{\"color\":\"${hex(road)}\"}"),
        rule(null, "labels.text.fill", "{\"color\":\"${hex(label)}\"}"),
        rule(null, "labels.text.stroke", "{\"color\":\"${hex(labelHalo)}\"}"),
        rule("poi", "labels.icon", "{\"visibility\":\"off\"}"),
        rule("transit", "labels.icon", "{\"visibility\":\"off\"}"),
    ).joinToString(",", "[", "]")
}
