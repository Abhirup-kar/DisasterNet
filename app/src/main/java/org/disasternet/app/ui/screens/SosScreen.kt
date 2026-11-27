package org.disasternet.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.disasternet.app.R
import org.disasternet.app.domain.model.CachedOfficialHelplines
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.LocationPrecision
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.SosCategory
import org.disasternet.app.location.LocationFixState
import org.disasternet.app.transport.PermissionHelper
import org.disasternet.app.ui.components.BannerTone
import org.disasternet.app.ui.components.DeliveryStateChip
import org.disasternet.app.ui.components.DisasterNetTopBar
import org.disasternet.app.ui.components.HonestBanner
import org.disasternet.app.ui.components.formatExpiryRemaining
import org.disasternet.app.ui.components.formatRelativeAge
import org.disasternet.app.ui.components.parseSosBody
import org.disasternet.app.ui.theme.SosCrimson
import org.disasternet.app.ui.viewmodel.DisasterNetUiState

@Composable
fun SosScreen(
    state: DisasterNetUiState,
    onBack: () -> Unit,
    onRequestLocationFix: (LocationPrecision) -> Unit,
    onClearLocationFix: () -> Unit,
    onSendSos: (SosCategory, String, LocationPrecision, Int) -> Unit,
    onCancelSos: (String) -> Unit
) {
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf(SosCategory.MEDICAL) }
    var note by remember { mutableStateOf("") }
    var precision by remember { mutableStateOf(state.settings.defaultLocationPrecision) }
    var ttlHours by remember { mutableIntStateOf(6) }
    var showConfirmDialog by remember { mutableStateOf(false) }

    val locPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRequestLocationFix(precision)
    }

    val sosEvents = remember(state.allMessages) {
        state.allMessages.filter { it.kind == MessageKind.SOS }
    }
    // Map targetAlertId -> senderId of cancellation to enforce authentic cancellation only.
    val cancelledBySender = remember(sosEvents) {
        sosEvents.mapNotNull { msg ->
            val body = parseSosBody(msg)
            if (body != null && body.cancelled && body.targetAlertId != null && msg.status != DeliveryState.EXPIRED) {
                body.targetAlertId to msg.senderId
            } else {
                null
            }
        }.groupBy({ it.first }, { it.second })
    }
    val alerts = remember(sosEvents) {
        sosEvents.filter { parseSosBody(it)?.cancelled != true }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(title = stringResource(R.string.sos_title), onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                HonestBanner(
                    text = stringResource(R.string.sos_disclaimer),
                    tone = BannerTone.DANGER
                )
            }

            // SOS Composer Card
            item {
                OutlinedCard(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(stringResource(R.string.sos_category_label), style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SosCategory.entries.forEach { cat ->
                                val label = when (cat) {
                                    SosCategory.MEDICAL -> stringResource(R.string.sos_cat_medical)
                                    SosCategory.EVACUATION -> stringResource(R.string.sos_cat_evacuation)
                                    SosCategory.FOOD_WATER -> stringResource(R.string.sos_cat_food_water)
                                    SosCategory.OTHER -> stringResource(R.string.sos_cat_other)
                                }
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = cat },
                                    label = { Text(label) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = note,
                            onValueChange = { if (it.length <= 500) note = it },
                            label = { Text(stringResource(R.string.sos_details_label)) },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(stringResource(R.string.sos_expiry_label), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 6, 12, 24).forEach { hrs ->
                                FilterChip(
                                    selected = ttlHours == hrs,
                                    onClick = { ttlHours = hrs },
                                    label = { Text("${hrs}h") },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }

                        Text(stringResource(R.string.sos_location_label), style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                LocationPrecision.OFF to stringResource(R.string.sos_precision_off),
                                LocationPrecision.COARSE_1KM to stringResource(R.string.sos_precision_coarse),
                                LocationPrecision.EXACT to stringResource(R.string.sos_precision_exact)
                            ).forEach { (prec, label) ->
                                FilterChip(
                                    selected = precision == prec,
                                    onClick = {
                                        precision = prec
                                        if (prec == LocationPrecision.OFF) {
                                            onClearLocationFix()
                                        }
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }

                        if (precision != LocationPrecision.OFF) {
                            OutlinedButton(
                                onClick = {
                                    if (PermissionHelper.hasAnyLocationPermission(context)) {
                                        onRequestLocationFix(precision)
                                    } else {
                                        locPermLauncher.launch(PermissionHelper.locationPermissions().toTypedArray())
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.sos_fetch_fix))
                            }
                            LocationFixStatusText(state.locationFixState)
                        }

                        Button(
                            onClick = { showConfirmDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = SosCrimson),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                        ) {
                            Icon(Icons.Default.Sos, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.action_send_sos))
                        }
                    }
                }
            }

            // Active SOS & Survivor Finder Feed
            item {
                Text(stringResource(R.string.sos_active_alerts), style = MaterialTheme.typography.titleMedium)
            }

            items(alerts, key = { it.id }) { msg ->
                val body = parseSosBody(msg)
                val isCancelled = cancelledBySender[msg.id]?.contains(msg.senderId) == true
                val senderAlias = if (msg.isLocal) {
                    state.settings.alias
                } else {
                    state.allPeers.find { it.peerId == msg.senderId }?.alias ?: msg.senderId.take(8)
                }

                OutlinedCard(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isCancelled) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${body?.category?.name ?: "SOS"} • $senderAlias",
                                style = MaterialTheme.typography.titleMedium
                            )
                            DeliveryStateChip(msg.status, msg.isLocal)
                        }

                        HonestBanner(
                            text = if (isCancelled) {
                                stringResource(R.string.sos_cancelled_badge)
                            } else {
                                stringResource(R.string.sos_unverified_badge)
                            },
                            tone = if (isCancelled) BannerTone.SAFE else BannerTone.WARNING
                        )

                        if (!body?.note.isNullOrBlank()) {
                            Text(body!!.note, style = MaterialTheme.typography.bodyLarge)
                        }

                        body?.location?.let { loc ->
                            val staleTag = if (loc.stale) " • STALE" else ""
                            val roundedTag = if (loc.rounded) " (rounded ~1 km)" else " (exact)"
                            Text(
                                text = "Location: ${"%.4f".format(loc.lat)}, ${"%.4f".format(loc.lon)}$roundedTag • ±${loc.accuracyMeters.toInt()}m$staleTag",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Text(
                            text = "${formatRelativeAge(msg.createdAt)} • ${formatExpiryRemaining(msg.expiresAt)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = stringResource(R.string.sos_custody_notice, msg.custodyCount),
                            style = MaterialTheme.typography.labelMedium
                        )

                        if (msg.senderId == state.myPeerId && !isCancelled && msg.status != DeliveryState.EXPIRED) {
                            OutlinedButton(
                                onClick = { onCancelSos(msg.id) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(stringResource(R.string.sos_cancel_my_alert))
                            }
                        }
                    }
                }
            }

            // Cached Verified Emergency Helplines (requires cellular service)
            item {
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.sos_official_help_title), style = MaterialTheme.typography.titleMedium)
                        CachedOfficialHelplines.defaults.forEach { helpline ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(helpline.title, style = MaterialTheme.typography.bodyLarge)
                                    Text(helpline.regionNote, style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${helpline.number}"))
                                        runCatching { context.startActivity(intent) }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(Icons.Default.Call, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.sos_call_helpline, helpline.number))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text(stringResource(R.string.sos_confirm_title)) },
            text = { Text(stringResource(R.string.sos_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        onSendSos(selectedCategory, note, precision, ttlHours)
                        note = ""
                        showConfirmDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SosCrimson),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showConfirmDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
fun LocationFixStatusText(fixState: LocationFixState) {
    when (fixState) {
        LocationFixState.Idle -> Text("No GNSS fix attached yet.", style = MaterialTheme.typography.labelMedium)
        LocationFixState.Acquiring -> Text("Acquiring GNSS fix (offline)…", style = MaterialTheme.typography.labelMedium)
        LocationFixState.PermissionRequired -> HonestBanner(
            text = "Location permission required only for attaching coordinates.",
            tone = BannerTone.WARNING
        )
        is LocationFixState.Unavailable -> HonestBanner(text = fixState.reason, tone = BannerTone.WARNING)
        is LocationFixState.Ready -> {
            val p = fixState.payload
            val staleNote = if (p.stale) " (STALE fix)" else ""
            Text(
                text = "Fix ready: ${"%.4f".format(p.lat)}, ${"%.4f".format(p.lon)} • ±${p.accuracyMeters.toInt()}m$staleNote",
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}
