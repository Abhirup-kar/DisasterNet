package org.disasternet.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.disasternet.app.R
import org.disasternet.app.data.local.PeerEntity
import org.disasternet.app.domain.model.TrustState
import org.disasternet.app.transport.PermissionHelper
import org.disasternet.app.ui.components.BannerTone
import org.disasternet.app.ui.components.DisasterNetTopBar
import org.disasternet.app.ui.components.HonestBanner
import org.disasternet.app.ui.components.MyIdentityQrDialog
import org.disasternet.app.ui.components.PeerVerificationDialog
import org.disasternet.app.ui.components.TrustBadge
import org.disasternet.app.ui.components.formatRelativeAge
import org.disasternet.app.ui.viewmodel.DisasterNetUiState

@Composable
fun NearbyDevicesScreen(
    state: DisasterNetUiState,
    hasNearbyPermissions: Boolean,
    onBack: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onToggleRelay: (Boolean) -> Unit,
    onRequestConnection: (String) -> Unit,
    onDisconnectEndpoint: (String) -> Unit,
    onVerifyPeer: (String) -> Unit,
    onToggleTrusted: (String, Boolean) -> Unit,
    onSetBlocked: (String, Boolean) -> Unit,
    onOpenChat: (String) -> Unit,
    onImportUri: (String) -> Unit
) {
    val context = LocalContext.current
    var showMyQr by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var peerToVerify by remember { mutableStateOf<PeerEntity?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(title = stringResource(R.string.nearby_title), onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.transportError != null) {
                item {
                    HonestBanner(text = state.transportError, tone = BannerTone.DANGER)
                }
            }

            // Own Identity & QR Verification Card
            item {
                OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.nearby_my_identity), style = MaterialTheme.typography.titleMedium)
                        Text("${state.settings.alias} • Code: ${state.myShortCode}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showMyQr = true },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.nearby_show_qr))
                            }
                            OutlinedButton(
                                onClick = { showImportDialog = true },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Import URI")
                            }
                        }
                    }
                }
            }

            // Permissions & Radio Control Card
            item {
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.nearby_permissions_title), style = MaterialTheme.typography.titleMedium)
                        HonestBanner(
                            text = if (hasNearbyPermissions) {
                                stringResource(R.string.nearby_permissions_ok)
                            } else {
                                stringResource(R.string.nearby_permissions_missing)
                            },
                            tone = if (hasNearbyPermissions) BannerTone.SAFE else BannerTone.WARNING
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!hasNearbyPermissions) {
                                Button(
                                    onClick = {
                                        val all = (PermissionHelper.requiredNearbyPermissions() +
                                            PermissionHelper.optionalNotificationPermission()).distinct()
                                        permLauncher.launch(all.toTypedArray())
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(stringResource(R.string.nearby_grant_permissions))
                                }
                            } else {
                                Button(
                                    onClick = { onToggleRelay(!state.settings.relayEnabled) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(Icons.Default.BluetoothSearching, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (state.settings.relayEnabled) {
                                            stringResource(R.string.nearby_stop_relay)
                                        } else {
                                            stringResource(R.string.nearby_start_relay)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Discovered Nearby Peers
            item {
                Text(stringResource(R.string.nearby_discovered_peers), style = MaterialTheme.typography.titleMedium)
            }
            if (state.discoveredPeers.isEmpty()) {
                item {
                    HonestBanner(text = stringResource(R.string.nearby_no_discovered), tone = BannerTone.INFO)
                }
            } else {
                items(state.discoveredPeers, key = { it.endpointId }) { ep ->
                    OutlinedCard(shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .padding(12.dp)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ep.endpointName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Endpoint ${ep.endpointId} • ${formatRelativeAge(ep.discoveredAt)}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            Button(
                                onClick = { onRequestConnection(ep.endpointId) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(stringResource(R.string.nearby_connect))
                            }
                        }
                    }
                }
            }

            // Known / Connected Peers
            item {
                Text(stringResource(R.string.nearby_connected_peers), style = MaterialTheme.typography.titleMedium)
            }
            if (state.allPeers.isEmpty()) {
                item {
                    HonestBanner(text = stringResource(R.string.nearby_no_known), tone = BannerTone.INFO)
                }
            } else {
                items(state.allPeers, key = { it.peerId }) { peer ->
                    val liveEntry = state.liveConnections.values.find { it.peerId == peer.peerId }
                    OutlinedCard(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peer.alias, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = if (liveEntry != null) {
                                            "Connected now • Relayed ${peer.relayCount}"
                                        } else {
                                            "Offline • Last seen ${formatRelativeAge(peer.lastSeenAt)}"
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                TrustBadge(peer.trustState)
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = peer.isTrustedContact,
                                    onCheckedChange = { onToggleTrusted(peer.peerId, it) },
                                    enabled = peer.trustState != TrustState.BLOCKED
                                )
                                Text(stringResource(R.string.nearby_trust_contact))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (peer.trustState != TrustState.BLOCKED) {
                                    Button(
                                        onClick = { onOpenChat(peer.peerId) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text(stringResource(R.string.nearby_open_chat))
                                    }
                                    OutlinedButton(
                                        onClick = { peerToVerify = peer },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text(stringResource(R.string.nearby_verify))
                                    }
                                }
                                if (liveEntry != null) {
                                    OutlinedButton(
                                        onClick = { onDisconnectEndpoint(liveEntry.endpointId) },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text(stringResource(R.string.nearby_disconnect))
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        onSetBlocked(peer.peerId, peer.trustState != TrustState.BLOCKED)
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text(
                                        if (peer.trustState == TrustState.BLOCKED) {
                                            stringResource(R.string.nearby_unblock)
                                        } else {
                                            stringResource(R.string.nearby_block)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMyQr) {
        MyIdentityQrDialog(
            alias = state.settings.alias,
            peerId = state.myPeerId,
            shortCode = state.myShortCode,
            verificationUri = state.myVerificationUri,
            onDismiss = { showMyQr = false }
        )
    }

    peerToVerify?.let { peer ->
        PeerVerificationDialog(
            peer = peer,
            onMarkVerified = { onVerifyPeer(peer.peerId) },
            onDismiss = { peerToVerify = null }
        )
    }

    if (showImportDialog) {
        var uriInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Verified Peer URI") },
            text = {
                OutlinedTextField(
                    value = uriInput,
                    onValueChange = { uriInput = it },
                    label = { Text("disasternet://peer/v1?...") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportUri(uriInput)
                        showImportDialog = false
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showImportDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
