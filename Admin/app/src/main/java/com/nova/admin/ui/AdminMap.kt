package com.nova.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.RoundCap
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import com.nova.admin.BuildConfig
import com.nova.admin.data.DispatchDriver
import com.nova.admin.ui.nd.Nd

/**
 * Self-contained Google encoded polyline decoder (avoids requiring android-maps-utils).
 */
fun decodeAdminPolyline(encoded: String): List<LatLng> {
    if (encoded.isBlank()) return emptyList()
    val result = ArrayList<LatLng>()
    var index = 0
    val len = encoded.length
    var lat = 0
    var lng = 0
    while (index < len) {
        var b: Int
        var shift = 0
        var res = 0
        do {
            b = encoded[index++].code - 63
            res = res or ((b and 0x1f) shl shift)
            shift += 5
        } while (b >= 0x20 && index < len)
        val dLat = if ((res and 1) != 0) (res shr 1).inv() else (res shr 1)
        lat += dLat

        shift = 0
        res = 0
        while (index < len) {
            b = encoded[index++].code - 63
            res = res or ((b and 0x1f) shl shift)
            shift += 5
            if (b < 0x20) break
        }
        val dLng = if ((res and 1) != 0) (res shr 1).inv() else (res shr 1)
        lng += dLng
        result.add(LatLng(lat / 1e5, lng / 1e5))
    }
    return result
}

private suspend fun CameraPositionState.fitAdminBounds(points: List<LatLng>, paddingPx: Int = 96) {
    if (points.isEmpty()) return
    runCatching {
        if (points.size == 1) {
            animate(CameraUpdateFactory.newLatLngZoom(points.first(), 14.5f))
        } else {
            val bounds = LatLngBounds.builder().apply { points.forEach(::include) }.build()
            try {
                animate(CameraUpdateFactory.newLatLngBounds(bounds, paddingPx))
            } catch (_: Exception) {
                move(CameraUpdateFactory.newLatLngZoom(bounds.center, 12.5f))
            }
        }
    }
}

/**
 * Real Google Map for a trip: pickup pin, drop-off pin, decoded route polyline, and live moving
 * driver marker with progress pill. Falls back gracefully if MAPS_API_KEY is not configured.
 */
@Composable
fun AdminTripMap(
    pickupLat: Double,
    pickupLng: Double,
    dropoffLat: Double,
    dropoffLng: Double,
    polyline: String,
    driverLat: Double? = null,
    driverLng: Double? = null,
    driverName: String? = null,
    statusLabel: String? = null,
    height: Dp = 220.dp,
    modifier: Modifier = Modifier,
) {
    val hasCoords = (pickupLat != 0.0 || pickupLng != 0.0) && (dropoffLat != 0.0 || dropoffLng != 0.0)
    val shape = RoundedCornerShape(16.dp)
    if (!BuildConfig.MAPS_ENABLED || !hasCoords) {
        Box(
            modifier = modifier.fillMaxWidth().height(height).clip(shape).background(Nd.field),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (!BuildConfig.MAPS_ENABLED) "Add MAPS_API_KEY in local.properties for live map" else "Waiting for route coordinates",
                    style = MaterialTheme.typography.labelLarge,
                    color = Nd.ink,
                )
                if (statusLabel != null) {
                    Text(statusLabel, style = MaterialTheme.typography.bodySmall, color = Nd.inkSoft)
                }
            }
        }
        return
    }

    val pickup = remember(pickupLat, pickupLng) { LatLng(pickupLat, pickupLng) }
    val dropoff = remember(dropoffLat, dropoffLng) { LatLng(dropoffLat, dropoffLng) }
    val driver = remember(driverLat, driverLng) {
        if (driverLat != null && driverLng != null) LatLng(driverLat, driverLng) else null
    }
    val routePoints = remember(polyline) { decodeAdminPolyline(polyline) }
    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(driver ?: pickup, 13.5f)
    }

    LaunchedEffect(pickup, dropoff, driver, routePoints.size) {
        val pts = buildList {
            add(pickup)
            add(dropoff)
            driver?.let { add(it) }
            if (routePoints.size >= 2) {
                add(routePoints[routePoints.size / 2])
            }
        }
        camera.fitAdminBounds(pts)
    }

    Box(modifier.fillMaxWidth().height(height).clip(shape)) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = camera,
            contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
            uiSettings = MapUiSettings(
                compassEnabled = false,
                indoorLevelPickerEnabled = false,
                mapToolbarEnabled = false,
                myLocationButtonEnabled = false,
                rotationGesturesEnabled = false,
                tiltGesturesEnabled = false,
                zoomControlsEnabled = false,
            ),
        ) {
            if (routePoints.size >= 2) {
                Polyline(
                    points = routePoints,
                    color = Nd.coral,
                    width = 11f,
                    jointType = JointType.ROUND,
                    startCap = RoundCap(),
                    endCap = RoundCap(),
                )
            } else {
                Polyline(
                    points = listOf(pickup, dropoff),
                    color = Nd.coral,
                    width = 9f,
                    jointType = JointType.ROUND,
                )
            }

            // Pickup marker: green ring
            MarkerComposable(
                keys = arrayOf("pickup", pickup),
                state = rememberUpdatedMarkerState(pickup),
                anchor = Offset(0.5f, 0.5f),
            ) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White).border(5.dp, Nd.green, CircleShape))
            }

            // Drop-off marker: dark square
            MarkerComposable(
                keys = arrayOf("dropoff", dropoff),
                state = rememberUpdatedMarkerState(dropoff),
                anchor = Offset(0.5f, 0.5f),
            ) {
                Box(
                    Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(Nd.ink),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(Color.White))
                }
            }

            // Live driver marker
            if (driver != null) {
                MarkerComposable(
                    keys = arrayOf("driver", driver, driverName.orEmpty()),
                    state = rememberUpdatedMarkerState(driver),
                    anchor = Offset(0.5f, 0.5f),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Nd.coral)
                            .border(2.dp, Color.White, RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White))
                        Text(
                            driverName?.substringBefore(' ')?.take(10) ?: "Driver",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        if (!statusLabel.isNullOrBlank()) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.94f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(statusLabel, style = MaterialTheme.typography.labelMedium, color = Nd.ink)
            }
        }
    }
}

/**
 * Real Google Map showing live online & on-trip drivers (optionally around a pickup point).
 */
@Composable
fun AdminDriversMap(
    drivers: List<DispatchDriver>,
    pickupLat: Double? = null,
    pickupLng: Double? = null,
    selectedDriverId: String? = null,
    onSelectDriver: (DispatchDriver) -> Unit = {},
    height: Dp = 200.dp,
    modifier: Modifier = Modifier,
) {
    val located = remember(drivers) { drivers.filter { it.lat != null && it.lng != null } }
    val pickup = remember(pickupLat, pickupLng) {
        if (pickupLat != null && pickupLng != null) LatLng(pickupLat, pickupLng) else null
    }
    val shape = RoundedCornerShape(16.dp)
    if (!BuildConfig.MAPS_ENABLED || (located.isEmpty() && pickup == null)) {
        Box(
            modifier = modifier.fillMaxWidth().height(height).clip(shape).background(Nd.field),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (!BuildConfig.MAPS_ENABLED) "Add MAPS_API_KEY in local.properties for live driver map"
                else "No live driver GPS positions yet",
                style = MaterialTheme.typography.bodySmall,
                color = Nd.inkSoft,
            )
        }
        return
    }

    val initial = pickup ?: LatLng(located.first().lat!!, located.first().lng!!)
    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(initial, 13f)
    }

    LaunchedEffect(pickup, located.map { "${it.id}:${it.lat}:${it.lng}" }) {
        val pts = buildList {
            pickup?.let { add(it) }
            located.forEach { d -> add(LatLng(d.lat!!, d.lng!!)) }
        }
        camera.fitAdminBounds(pts)
    }

    Box(modifier.fillMaxWidth().height(height).clip(shape)) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = camera,
            uiSettings = MapUiSettings(
                compassEnabled = false,
                indoorLevelPickerEnabled = false,
                mapToolbarEnabled = false,
                myLocationButtonEnabled = false,
                rotationGesturesEnabled = false,
                tiltGesturesEnabled = false,
                zoomControlsEnabled = false,
            ),
        ) {
            if (pickup != null) {
                MarkerComposable(
                    keys = arrayOf("pickup", pickup),
                    state = rememberUpdatedMarkerState(pickup),
                    anchor = Offset(0.5f, 0.5f),
                ) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White).border(5.dp, Nd.ink, CircleShape))
                }
            }
            located.forEach { d ->
                val pos = LatLng(d.lat!!, d.lng!!)
                val selected = d.id == selectedDriverId
                val bg = when {
                    selected -> Nd.ink
                    d.onTrip -> Nd.coral
                    d.deciding -> Nd.amber
                    else -> Nd.green
                }
                MarkerComposable(
                    keys = arrayOf(d.id, pos, selected, d.onTrip, d.deciding),
                    state = rememberUpdatedMarkerState(pos),
                    anchor = Offset(0.5f, 0.5f),
                    onClick = { onSelectDriver(d); true },
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .border(2.dp, Color.White, RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            d.name.substringBefore(' ').take(10).ifEmpty { "Driver" },
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
