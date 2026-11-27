package org.disasternet.app.ui.screens

import android.os.Bundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.disasternet.app.R
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.LocationPayload
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.ui.components.BannerTone
import org.disasternet.app.ui.components.DisasterNetTopBar
import org.disasternet.app.ui.components.HonestBanner
import org.disasternet.app.ui.components.formatRelativeAge
import org.disasternet.app.ui.components.parseResourceBody
import org.disasternet.app.ui.components.parseSosBody
import org.disasternet.app.ui.theme.EmergencyTeal
import org.disasternet.app.ui.theme.SosCrimson
import org.disasternet.app.ui.viewmodel.DisasterNetUiState
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView

private data class MapPinItem(
    val id: String,
    val title: String,
    val kind: MessageKind,
    val verifiedAuthority: Boolean,
    val location: LocationPayload,
    val createdAt: Long
)

@Composable
fun EmergencyMapScreen(
    state: DisasterNetUiState,
    onBack: () -> Unit,
    onDownloadRegion: (regionName: String, latMin: Double, lonMin: Double, latMax: Double, lonMax: Double) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showDownloadDialog by remember { mutableStateOf(false) }

    val pins = remember(state.allMessages) {
        state.allMessages.mapNotNull { msg ->
            if (msg.status == DeliveryState.EXPIRED) return@mapNotNull null
            when (msg.kind) {
                MessageKind.SOS -> {
                    val body = parseSosBody(msg) ?: return@mapNotNull null
                    if (body.cancelled || body.location == null) null
                    else MapPinItem(
                        id = msg.id,
                        title = "SOS: ${body.category.name} — ${body.note.ifBlank { "No note" }}",
                        kind = MessageKind.SOS,
                        verifiedAuthority = false,
                        location = body.location,
                        createdAt = msg.createdAt
                    )
                }
                MessageKind.RESOURCE -> {
                    val body = parseResourceBody(msg) ?: return@mapNotNull null
                    val loc = body.location ?: return@mapNotNull null
                    MapPinItem(
                        id = msg.id,
                        title = "${body.category.name}: ${body.title}",
                        kind = MessageKind.RESOURCE,
                        verifiedAuthority = body.authorityVerified,
                        location = loc,
                        createdAt = msg.createdAt
                    )
                }
                else -> null
            }
        }
    }

    val hasPack = state.mapPacks.isNotEmpty()
    val mapInitOk = remember(hasPack) {
        if (!hasPack) false
        else runCatching {
            MapLibre.getInstance(context)
            true
        }.getOrDefault(false)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(title = stringResource(R.string.map_title), onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                HonestBanner(
                    text = stringResource(R.string.map_route_warning),
                    tone = BannerTone.WARNING
                )
            }

            if (!hasPack || !mapInitOk) {
                item {
                    HonestBanner(
                        text = stringResource(R.string.map_unavailable_offline),
                        tone = BannerTone.INFO
                    )
                }
                item {
                    OfflineCoordinatePlot(pins = pins)
                }
            } else {
                item {
                    val pack = state.mapPacks.first()
                    val mapView = remember {
                        MapView(context).apply { onCreate(Bundle()) }
                    }
                    DisposableEffect(lifecycleOwner, mapView) {
                        val observer = LifecycleEventObserver { _, event ->
                            when (event) {
                                Lifecycle.Event.ON_START -> mapView.onStart()
                                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                                Lifecycle.Event.ON_STOP -> mapView.onStop()
                                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                                else -> Unit
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                            runCatching { mapView.onDestroy() }
                        }
                    }

                    OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text("Region: ${pack.regionName}", style = MaterialTheme.typography.titleMedium)
                            AndroidView(
                                factory = {
                                    mapView.apply {
                                        getMapAsync { map ->
                                            map.setStyle(pack.styleUri) {
                                                pins.forEach { pin ->
                                                    @Suppress("DEPRECATION")
                                                    map.addMarker(
                                                        MarkerOptions()
                                                            .position(LatLng(pin.location.lat, pin.location.lon))
                                                            .title(pin.title)
                                                    )
                                                }
                                                pins.firstOrNull()?.let { first ->
                                                    map.cameraPosition = CameraPosition.Builder()
                                                        .target(LatLng(first.location.lat, first.location.lon))
                                                        .zoom(12.0)
                                                        .build()
                                                }
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(240.dp)
                            )
                            Text(
                                text = "${pack.attribution} • Updated ${formatRelativeAge(pack.downloadedAt)}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = { showDownloadDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.map_download_region))
                }
            }

            item {
                Text(stringResource(R.string.map_saved_pins, pins.size), style = MaterialTheme.typography.titleMedium)
            }

            if (pins.isEmpty()) {
                item {
                    HonestBanner(text = stringResource(R.string.map_no_pins), tone = BannerTone.INFO)
                }
            } else {
                items(pins, key = { it.id }) { pin ->
                    OutlinedCard(
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row {
                                Icon(
                                    Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = if (pin.kind == MessageKind.SOS) SosCrimson else EmergencyTeal
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(pin.title, style = MaterialTheme.typography.titleMedium)
                            }
                            val statusLabel = if (pin.verifiedAuthority) {
                                stringResource(R.string.resources_authority_label)
                            } else {
                                stringResource(R.string.resources_community_label)
                            }
                            Text(
                                text = "Coords: ${"%.4f".format(pin.location.lat)}, ${"%.4f".format(pin.location.lon)} • ±${pin.location.accuracyMeters.toInt()}m",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "$statusLabel • Reported ${formatRelativeAge(pin.createdAt)}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            item {
                Text(stringResource(R.string.map_attribution), style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    if (showDownloadDialog) {
        var regionName by remember { mutableStateOf("Local Drill Zone") }
        var centerLat by remember { mutableStateOf("22.5726") }
        var centerLon by remember { mutableStateOf("88.3639") }

        AlertDialog(
            onDismissRequest = { showDownloadDialog = false },
            title = { Text(stringResource(R.string.map_download_region)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = regionName,
                        onValueChange = { regionName = it },
                        label = { Text("Region Name") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = centerLat,
                        onValueChange = { centerLat = it },
                        label = { Text("Center Latitude") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = centerLon,
                        onValueChange = { centerLon = it },
                        label = { Text("Center Longitude") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val lat = centerLat.toDoubleOrNull() ?: 22.5726
                        val lon = centerLon.toDoubleOrNull() ?: 88.3639
                        onDownloadRegion(regionName, lat - 0.05, lon - 0.05, lat + 0.05, lon + 0.05)
                        showDownloadDialog = false
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showDownloadDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun OfflineCoordinatePlot(pins: List<MapPinItem>) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Relative Coordinate Grid (Offline)", style = MaterialTheme.typography.titleMedium)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
            ) {
                drawLine(gridColor, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2f)
                drawLine(gridColor, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2f)
                if (pins.isNotEmpty()) {
                    val minLat = pins.minOf { it.location.lat }
                    val maxLat = pins.maxOf { it.location.lat }
                    val minLon = pins.minOf { it.location.lon }
                    val maxLon = pins.maxOf { it.location.lon }
                    val latSpan = (maxLat - minLat).coerceAtLeast(0.01)
                    val lonSpan = (maxLon - minLon).coerceAtLeast(0.01)

                    pins.forEach { pin ->
                        val x = (((pin.location.lon - minLon) / lonSpan) * 0.76 + 0.12).toFloat() * size.width
                        val y = (1.0 - (((pin.location.lat - minLat) / latSpan) * 0.76 + 0.12)).toFloat() * size.height
                        drawCircle(
                            color = if (pin.kind == MessageKind.SOS) SosCrimson else Color(0xFF0E7C7B),
                            radius = 12f,
                            center = Offset(x, y)
                        )
                    }
                }
            }
        }
    }
}
