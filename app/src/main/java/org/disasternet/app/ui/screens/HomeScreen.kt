package org.disasternet.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.disasternet.app.R
import org.disasternet.app.ui.components.BannerTone
import org.disasternet.app.ui.components.DisasterNetTopBar
import org.disasternet.app.ui.components.HonestBanner
import org.disasternet.app.ui.components.SafeCheckInDialog
import org.disasternet.app.ui.theme.HighContrastSafe
import org.disasternet.app.ui.theme.HighContrastSos
import org.disasternet.app.ui.theme.LocalEmergencyMode
import org.disasternet.app.ui.theme.SafeGreen
import org.disasternet.app.ui.theme.SosCrimson
import org.disasternet.app.ui.viewmodel.DisasterNetUiState

@Composable
fun HomeScreen(
    state: DisasterNetUiState,
    onToggleRelay: (Boolean) -> Unit,
    onNavigateSos: () -> Unit,
    onSendCheckIn: (note: String, includeLocation: Boolean) -> Unit,
    onNavigateMessages: () -> Unit,
    onNavigateNearby: () -> Unit,
    onNavigateResources: () -> Unit,
    onNavigateMap: () -> Unit,
    onNavigateMesh: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    val emergency = LocalEmergencyMode.current
    var showCheckInDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(title = stringResource(R.string.app_name))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Explicit network & relay status card matching Blueprint Page 12 wireframe
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.WifiOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondary
                            )
                            Spacer(Modifier.width(8.dp))
                            val connectedCount = state.liveConnections.size
                            Text(
                                text = if (state.settings.gatewayEnabled) {
                                    stringResource(R.string.status_gateway_peers, connectedCount)
                                } else {
                                    stringResource(R.string.status_offline_peers, connectedCount)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.messages_queued_count, state.localQueuedCount),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (state.settings.relayEnabled) {
                                    stringResource(R.string.relay_on)
                                } else {
                                    stringResource(R.string.relay_off)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                            Text(
                                text = "Radio: ${state.radioState.name} • ${state.settings.dutyCycleMode.name}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.85f)
                            )
                        }
                        val relayDesc = if (state.settings.relayEnabled) {
                            stringResource(R.string.relay_on)
                        } else {
                            stringResource(R.string.relay_off)
                        }
                        Switch(
                            checked = state.settings.relayEnabled,
                            onCheckedChange = onToggleRelay,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics { contentDescription = relayDesc }
                        )
                    }
                }
            }

            // Prominent SOS & Safe Check-in controls
            Button(
                onClick = onNavigateSos,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (emergency) HighContrastSos else SosCrimson,
                    contentColor = if (emergency) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
            ) {
                Icon(Icons.Default.Sos, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.action_send_sos),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold)
                )
            }

            Button(
                onClick = { showCheckInDialog = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (emergency) HighContrastSafe else SafeGreen,
                    contentColor = if (emergency) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.action_i_am_safe),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }

            // 2x3 Navigation Grid matching Blueprint Page 12 wireframe
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomeNavTile(
                    title = stringResource(R.string.nav_messages),
                    subtitle = "${state.allMessages.count { it.kind == org.disasternet.app.domain.model.MessageKind.CHAT }} msgs",
                    icon = Icons.Default.Chat,
                    onClick = onNavigateMessages,
                    modifier = Modifier.weight(1f)
                )
                HomeNavTile(
                    title = stringResource(R.string.nav_nearby_devices),
                    subtitle = "${state.discoveredPeers.size} found",
                    icon = Icons.Default.Devices,
                    onClick = onNavigateNearby,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomeNavTile(
                    title = stringResource(R.string.nav_resources),
                    subtitle = "${state.allMessages.count { it.kind == org.disasternet.app.domain.model.MessageKind.RESOURCE }} reports",
                    icon = Icons.Default.Inventory,
                    onClick = onNavigateResources,
                    modifier = Modifier.weight(1f)
                )
                HomeNavTile(
                    title = stringResource(R.string.nav_map),
                    subtitle = "${state.mapPacks.size} packs",
                    icon = Icons.Default.Map,
                    onClick = onNavigateMap,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomeNavTile(
                    title = stringResource(R.string.nav_mesh_network),
                    subtitle = "${state.allPeers.size} nodes",
                    icon = Icons.Default.Hub,
                    onClick = onNavigateMesh,
                    modifier = Modifier.weight(1f)
                )
                HomeNavTile(
                    title = stringResource(R.string.nav_settings),
                    subtitle = state.settings.alias,
                    icon = Icons.Default.Settings,
                    onClick = onNavigateSettings,
                    modifier = Modifier.weight(1f)
                )
            }

            HonestBanner(
                text = stringResource(R.string.alerts_reach_participating_only),
                tone = BannerTone.WARNING
            )
        }
    }

    if (showCheckInDialog) {
        SafeCheckInDialog(
            trustedContacts = state.trustedContacts,
            onSendCheckIn = onSendCheckIn,
            onDismiss = { showCheckInDialog = false }
        )
    }
}

@Composable
private fun HomeNavTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val emergency = LocalEmergencyMode.current
    OutlinedCard(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (emergency) 2.dp else 1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.defaultMinSize(minHeight = 92.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
