package com.nova.driver.feature.common

import android.location.Location
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.RoundCap
import com.google.maps.android.PolyUtil
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.Polygon
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import com.nova.designsystem.components.MapBackdrop
import com.nova.designsystem.components.MapOverlayScope
import com.nova.designsystem.theme.NovaTheme
import com.nova.driver.BuildConfig
import com.nova.driver.R
import com.nova.driver.data.DriverStore
import com.nova.driver.data.api.SurgeCell
import com.nova.designsystem.icons.NovaIcons
import kotlinx.coroutines.launch

/**
 * The real Google map, in Nova's map palette (same practices as the rider app's NovaMap):
 * map chrome off, north up, the driver's own blue location dot, and [contentPadding] so camera fits
 * and the Google logo stay clear of sheets. [fit] are the points the camera frames (route, stops);
 * with [follow] the camera then tracks the driver, pausing for 10 s after they pan the map.
 * With no MAPS_API_KEY the drawn [MapBackdrop] is shown, so development builds still work.
 *
 * During a trip ([navigating]) the camera switches to Uber-style heading-up 3D (tilt 45°, the map
 * turning with the car) and the location dot becomes a navigation puck; a button toggles back to
 * north-up. [routeEncoded] is the live route to the next stop, used to keep the puck on the road.
 */
@Composable
fun DriverMap(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    fit: List<LatLng> = emptyList(),
    follow: Boolean = false,
    /** Zoom when centring on the driver alone (15 = streets, 13 = the surge area around them). */
    zoom: Float = 15f,
    dimmed: Boolean = false,
    /** On an active trip: navigation puck + heading-up 3D camera. */
    navigating: Boolean = false,
    /** Live route to the next stop, for snapping the puck onto the road. */
    routeEncoded: String? = null,
    /** The rider waiting at the pickup, drawn as a pulsing dot while driving to them. */
    riderAt: LatLng? = null,
    // Opens on the driver's last known position when we have one (never a default city).
    cameraPositionState: CameraPositionState = rememberCameraPositionState {
        DriverStore.location?.let { position = CameraPosition.fromLatLngZoom(it.toLatLng(), zoom) }
    },
    fallback: MapOverlayScope.() -> Unit = {},
    content: @Composable @GoogleMapComposable () -> Unit = {},
) {
    if (!BuildConfig.MAPS_ENABLED) {
        MapBackdrop(modifier, dimmed = dimmed, overlay = fallback)
        return
    }
    val me = DriverStore.location
    LaunchedEffect(Unit) { DriverStore.locate() }
    val nova = NovaTheme.colors
    val scheme = MaterialTheme.colorScheme
    val style = remember(nova.mapLand, nova.mapWater, nova.mapPark, nova.mapRoad, scheme.onSurfaceVariant, scheme.surface) {
        MapStyleOptions(novaMapStyle(nova.mapLand, nova.mapWater, nova.mapPark, nova.mapRoad, scheme.onSurfaceVariant, scheme.surface))
    }
    // Panning the map stops following (as in Uber and Maps) until the recenter button is tapped.
    var panned by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(cameraPositionState.isMoving) {
        if (cameraPositionState.isMoving && cameraPositionState.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE) panned = true
    }
    var recenterTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Smoothed position and course (Kalman + road snapping + dead reckoning), shared by the puck
    // and the camera so they never disagree about which way the car is going.
    val route = remember(routeEncoded) { routeEncoded?.let(::decodeRoute).orEmpty() }
    val track = rememberDriverTrack(me, route, navigating)
    // North-up is the default; navigation can hand the camera to the car (heading-up 3D).
    var northUp by rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val headingUp = follow && navigating && me != null && !panned && !northUp

    // Frame the route/stops once they are known; otherwise centre on the driver.
    val fitKey = fit.joinToString { String.format(java.util.Locale.US, "%.4f,%.4f", it.latitude, it.longitude) }
    var placed by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(fitKey, me != null, headingUp) {
        // While navigating, the 3D camera owns the view; a bounds fit would fight it.
        if (headingUp) return@LaunchedEffect
        val points = fit + listOfNotNull(me?.toLatLng())
        if (points.isEmpty()) return@LaunchedEffect
        if (fit.isEmpty() && placed) return@LaunchedEffect
        cameraPositionState.fitTo(points, singleZoom = zoom)
        placed = true
    }
    // First fix: jump straight to the driver (works before the map has loaded).
    LaunchedEffect(me != null) {
        if (me != null && fit.isEmpty() && cameraPositionState.position.zoom < 5f) cameraPositionState.position = CameraPosition.fromLatLngZoom(me.toLatLng(), zoom)
    }

    // Heading-up 3D camera: tilted, zoomed to street level, bearing following the car.
    LaunchedEffect(headingUp, track.position?.latitude, track.position?.longitude, track.heading) {
        val at = track.position
        if (!headingUp || at == null) return@LaunchedEffect
        runCatching {
            cameraPositionState.animate(
                CameraUpdateFactory.newCameraPosition(CameraPosition(at, 17f, 45f, track.heading)),
                700,
            )
        }
    }
    // Plain follow: centre on the driver, north up (skipped while the 3D camera is in charge).
    LaunchedEffect(me?.latitude, me?.longitude, recenterTick, headingUp) {
        if (!follow || me == null || panned || headingUp) return@LaunchedEffect
        val current = cameraPositionState.position.zoom
        val z = if (current >= 10f) current else zoom
        runCatching { cameraPositionState.animate(CameraUpdateFactory.newCameraPosition(CameraPosition(track.position ?: me.toLatLng(), z, 0f, 0f)), 800) }
    }
    // Switching to north-up flattens the camera, so north really is up (panning mid-navigation
    // keeps the tilted view, as in Uber, until the driver asks for north-up).
    LaunchedEffect(northUp) {
        if (!northUp) return@LaunchedEffect
        runCatching {
            val z = cameraPositionState.position.zoom.coerceAtLeast(zoom)
            cameraPositionState.animate(CameraUpdateFactory.newCameraPosition(CameraPosition(cameraPositionState.position.target, z, 0f, 0f)), 500)
        }
    }
    Box(modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState,
            contentPadding = contentPadding,
            // Once we have a fix our own puck is drawn: the stock blue dot is too small to see
            // against a tilted navigation map and can't turn with the car.
            // The cloud map ID carries the look; the JSON style is only used without one.
            googleMapOptionsFactory = { com.google.android.gms.maps.GoogleMapOptions().apply { if (BuildConfig.MAPS_MAP_ID.isNotBlank()) mapId(BuildConfig.MAPS_MAP_ID) } },
            properties = MapProperties(isMyLocationEnabled = me == null && DriverStore.hasLocationPermission(), mapStyleOptions = style.takeIf { BuildConfig.MAPS_MAP_ID.isBlank() }),
            uiSettings = MapUiSettings(
                compassEnabled = false, indoorLevelPickerEnabled = false, mapToolbarEnabled = false,
                myLocationButtonEnabled = false, rotationGesturesEnabled = false, tiltGesturesEnabled = false, zoomControlsEnabled = false,
            ),
            content = {
                // Rider's waiting spot, under the route line.
                riderAt?.let { RiderDotMarker(it.latitude, it.longitude) }
                content()
                DriverPuckMarker(track, navigating = navigating, accuracyMeters = me?.accuracy?.toDouble() ?: 12.0)
            },
        )
        if (dimmed) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)))
        // Heading-up / north-up switch during a trip, where Uber puts it: above the bottom sheet.
        if (navigating && me != null && !dimmed) {
            MapFab(
                if (northUp) NovaIcons.Nav else NovaIcons.Globe,
                if (northUp) "Switch to heading-up view" else "Switch to north-up view",
                onClick = {
                    northUp = !northUp
                    // Returning to heading-up also un-pans, so the camera takes over again.
                    if (!northUp) panned = false
                    recenterTick++
                },
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
            )
        }
        // Recenter on the driver after they've moved the map away.
        if (panned && me != null && !dimmed) {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            MapFab(
                NovaIcons.Nav, "Recenter on my location",
                onClick = {
                    panned = false; recenterTick++
                    scope.launch {
                        val z = cameraPositionState.position.zoom.takeIf { it >= 10f } ?: zoom
                        runCatching { cameraPositionState.animate(CameraUpdateFactory.newCameraPosition(CameraPosition(track.position ?: me.toLatLng(), z, 0f, 0f)), 600) }
                    }
                },
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp + if (navigating) 68.dp else 0.dp),
            )
        }
    }
}

/** A GPS fix older than this (ms) is treated as late, and the puck coasts forward instead. */
private const val FIX_STALE_MS = 4_200L
/** Past this much silence the puck stops being projected: a lost fix must not drive it away. */
private const val MAX_DRIFT_SECS = 30.0

/** Smoothed driver position and course, shared by the puck marker and the camera. */
internal class DriverTrack(val position: LatLng?, val heading: Float)

/**
 * Filters the raw GPS fixes through a Kalman filter weighted by their accuracy, snaps the result
 * to the live route while navigating, and dead-reckons forward when a fix is late and the car is
 * moving. Rendering then only has to glide to [DriverTrack.position].
 */
@Composable
private fun rememberDriverTrack(me: Location?, route: List<LatLng>, navigating: Boolean): DriverTrack {
    val kalman = remember { GpsKalmanFilter() }
    var position by remember { androidx.compose.runtime.mutableStateOf(me?.toLatLng()) }
    var heading by remember { androidx.compose.runtime.mutableFloatStateOf(me?.takeIf { it.hasBearing() }?.bearing ?: 0f) }
    // When the last real fix landed; dead reckoning only starts once pings are late.
    var fixedAt by remember { mutableLongStateOf(0L) }

    LaunchedEffect(me?.latitude, me?.longitude, me?.accuracy, route, navigating) {
        val fix = me ?: return@LaunchedEffect
        val smoothed = kalman.update(fix.latitude, fix.longitude, fix.accuracy.toDouble())
        // On a known route the puck sits on the road, never on a rooftop across the block.
        position = if (navigating && route.size >= 2) snapToPolyline(smoothed, route) else smoothed
        if (fix.hasBearing()) heading = fix.bearing
        fixedAt = System.currentTimeMillis()
    }

    // Late fix while moving: coast along the last course, staying on the road when we have one.
    LaunchedEffect(navigating, route, fixedAt) {
        val fix = me ?: return@LaunchedEffect
        val speed = if (fix.hasSpeed()) fix.speed.toDouble() else 0.0
        if (speed <= 0.8) return@LaunchedEffect
        while (true) {
            delay(1_000)
            val elapsed = (System.currentTimeMillis() - fixedAt) / 1_000.0
            if (elapsed * 1_000 < FIX_STALE_MS) continue
            // Give up after half a minute of silence rather than sliding the puck off the map.
            if (elapsed > MAX_DRIFT_SECS) break
            val projected = kalman.deadReckon(speed, heading.toDouble(), elapsed) ?: continue
            position = if (navigating && route.size >= 2) snapToPolyline(projected, route, 60.0) else projected
        }
    }
    return DriverTrack(position, heading)
}

/**
 * The driver on their own map. Idle: the same top-down car sprite riders see, turned to the course.
 * On a trip ([navigating]): Uber's navigation puck — white disc, blue chevron, accuracy halo — so
 * it reads at a glance on a tilted, moving map.
 */
@Composable
@GoogleMapComposable
internal fun DriverPuckMarker(track: DriverTrack, navigating: Boolean, accuracyMeters: Double = 12.0) {
    val at = track.position ?: return
    val state = remember { com.google.maps.android.compose.MarkerState(at) }
    val rotation = remember { Animatable(track.heading) }
    // Glide between fixes so the puck moves continuously instead of hopping every ~5 s.
    LaunchedEffect(at.latitude, at.longitude) {
        val from = state.position
        val to = at
        val moved = com.google.maps.android.SphericalUtil.computeDistanceBetween(from, to)
        if (moved < 0.5) return@LaunchedEffect
        if (moved > 2_000) { state.position = to; return@LaunchedEffect }
        Animatable(0f).animateTo(1f, tween(if (moved > 60) 3_600 else 900, easing = LinearEasing)) {
            state.position = com.google.maps.android.SphericalUtil.interpolate(from, to, value.toDouble())
        }
    }
    LaunchedEffect(track.heading) { rotation.turnTo(track.heading) }
    MarkerComposable(
        "driver", navigating, state = state, anchor = Offset(0.5f, 0.5f), flat = true, rotation = rotation.value,
        contentDescription = "Your location",
    ) {
        if (navigating) {
            val blue = MaterialTheme.colorScheme.primary
            val halo = (56.0 + accuracyMeters * 0.8).coerceIn(56.0, 88.0).dp
            Box(Modifier.size(halo), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(blue.copy(alpha = 0.16f), radius = size.minDimension / 2f)
                }
                DriverCarSprite()
            }
        } else {
            DriverCarSprite()
        }
    }
}

/** The car as riders see it: top-down sedan, nose up, shadow baked into the sprite. */
@Composable
private fun DriverCarSprite() {
    Image(
        painter = painterResource(id = R.drawable.ic_map_car),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(width = 26.dp, height = 48.dp),
    )
}

/**
 * Uber-style navigation puck: a soft accuracy halo, a white disc and a blue chevron pointing along
 * the course (the marker's own rotation turns it, so it stays correct in north-up too).
 */
@Composable
private fun NavigationPuck(accuracyMeters: Double) {
    val blue = MaterialTheme.colorScheme.primary
    // A weak fix (high accuracy value) gets a wider halo, so it looks as unsure as it is.
    val halo = (44.0 + accuracyMeters * 1.1).coerceIn(44.0, 84.0).dp
    Box(Modifier.size(halo), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            drawCircle(blue.copy(alpha = 0.16f), radius = r)
            drawCircle(Color.White, radius = r * 0.52f)
            drawCircle(blue.copy(alpha = 0.30f), radius = r * 0.52f, style = Stroke(width = 1.5.dp.toPx()))
            // Chevron: a wide V pointing up, centred on the disc.
            val w = r * 0.30f
            val h = r * 0.24f
            val chevron = Path().apply {
                moveTo(center.x, center.y - h)
                lineTo(center.x + w, center.y + h * 0.75f)
                lineTo(center.x, center.y + h * 0.15f)
                lineTo(center.x - w, center.y + h * 0.75f)
                close()
            }
            drawPath(chevron, blue)
        }
    }
}

/**
 * The rider waiting at the pickup: a pulsing blue dot (Uber's live rider marker). Drawn on the
 * map's draw phase, so the pulse costs a redraw, not a recomposition.
 */
@Composable
@GoogleMapComposable
fun RiderDotMarker(lat: Double, lng: Double) {
    val blue = MaterialTheme.colorScheme.primary
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(1_600, easing = LinearEasing))
        }
    }
    MarkerComposable(
        blue, state = rememberUpdatedMarkerState(LatLng(lat, lng)), anchor = Offset(0.5f, 0.5f),
        contentDescription = "Rider waiting here",
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                // Expanding ring that fades as it grows, then restarts.
                drawCircle(blue.copy(alpha = 0.30f * (1f - pulse.value)), radius = r * (0.35f + 0.65f * pulse.value))
            }
            Box(Modifier.size(18.dp).clip(CircleShape).background(blue).border(3.dp, Color.White, CircleShape))
        }
    }
}

/** Turns to [degrees] by the shortest way (350° -> 10° is +20°, not -340°). */
private suspend fun Animatable<Float, *>.turnTo(degrees: Float) {
    val delta = ((degrees - value) % 360f + 540f) % 360f - 180f
    animateTo(value + delta, tween(600))
}

/** Pickup: the design's hollow ring. */
@Composable
@GoogleMapComposable
fun PickupMarker(lat: Double, lng: Double) {
    val ink = MaterialTheme.colorScheme.onSurface
    MarkerComposable(ink, state = rememberUpdatedMarkerState(LatLng(lat, lng)), anchor = Offset(0.5f, 0.5f)) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White).border(5.dp, ink, CircleShape))
    }
}

/** Drop-off (and the destination filter's place): the design's rounded square with a white core. */
@Composable
@GoogleMapComposable
fun DropoffMarker(lat: Double, lng: Double, fill: Color = MaterialTheme.colorScheme.onSurface) {
    MarkerComposable(fill, state = rememberUpdatedMarkerState(LatLng(lat, lng)), anchor = Offset(0.5f, 0.5f)) {
        Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(fill), contentAlignment = Alignment.Center) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(Color.White))
        }
    }
}

/** Route line from a Google encoded polyline. */
@Composable
@GoogleMapComposable
fun RouteLine(encoded: String) {
    val points = remember(encoded) { decodeRoute(encoded) }
    if (points.size < 2) return
    Polyline(points = points, color = MaterialTheme.colorScheme.primary, width = 14f, jointType = JointType.ROUND, startCap = RoundCap(), endCap = RoundCap())
}

/**
 * Surge hexagons, tinted from warm to hot by multiplier (Uber's heatmap), with the multiplier
 * label at each cell's centre.
 */
@Composable
@GoogleMapComposable
fun SurgeHexes(cells: List<SurgeCell>) {
    val warm = NovaTheme.colors.coralBright
    val hot = MaterialTheme.colorScheme.error
    val ink = MaterialTheme.colorScheme.onTertiaryContainer
    cells.forEach { cell ->
        val ring = cell.boundary.mapNotNull { p -> if (p.size >= 2) LatLng(p[0], p[1]) else null }
        if (ring.size < 3) return@forEach
        val heat = ((cell.multiplier - 1.0) / 1.0).toFloat().coerceIn(0f, 1f)
        val tint = lerp(warm, hot, heat)
        Polygon(points = ring, fillColor = tint.copy(alpha = 0.18f + 0.22f * heat), strokeColor = tint.copy(alpha = 0.7f), strokeWidth = 2f)
        val centre = LatLng(ring.sumOf { it.latitude } / ring.size, ring.sumOf { it.longitude } / ring.size)
        val label = "%.1f×".format(cell.multiplier)
        MarkerComposable(cell.cell, label, state = rememberUpdatedMarkerState(centre), anchor = Offset(0.5f, 0.5f)) {
            Box(Modifier.height(28.dp).clip(CircleShape).background(tint).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ink)
            }
        }
    }
}

fun Location.toLatLng() = LatLng(latitude, longitude)

fun decodeRoute(encoded: String): List<LatLng> =
    if (encoded.isBlank()) emptyList() else runCatching { PolyUtil.decode(encoded) }.getOrDefault(emptyList())

/** Animate so every point is visible inside the map's content padding. */
suspend fun CameraPositionState.fitTo(points: List<LatLng>, paddingPx: Int = 140, singleZoom: Float = 15f) {
    when (points.size) {
        0 -> return
        1 -> runCatching { animate(CameraUpdateFactory.newLatLngZoom(points.first(), singleZoom)) }
        else -> {
            val bounds = LatLngBounds.builder().apply { points.forEach(::include) }.build()
            // newLatLngBounds throws before the map has been laid out; fall back to centring.
            runCatching { animate(CameraUpdateFactory.newLatLngBounds(bounds, paddingPx)) }
                .onFailure { move(CameraUpdateFactory.newLatLngZoom(bounds.center, 13f)) }
        }
    }
}

/** Google Maps JSON style from Nova's design tokens (POI and transit icons hidden). */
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
