package org.disasternet.app.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.disasternet.app.R
import org.disasternet.app.domain.model.DutyCycleMode
import org.disasternet.app.domain.model.LocationPrecision
import org.disasternet.app.ui.components.BannerTone
import org.disasternet.app.ui.components.DisasterNetTopBar
import org.disasternet.app.ui.components.HonestBanner
import org.disasternet.app.ui.viewmodel.DisasterNetUiState

@Composable
fun SettingsScreen(
    state: DisasterNetUiState,
    onBack: () -> Unit,
    onSetAlias: (String) -> Unit,
    onSetLanguage: (String) -> Unit,
    onToggleRelay: (Boolean) -> Unit,
    onSetDutyCycle: (DutyCycleMode) -> Unit,
    onSetEmergencyMode: (Boolean) -> Unit,
    onSetDefaultPrecision: (LocationPrecision) -> Unit,
    onSaveGateway: (Boolean, String, String) -> Unit,
    onSyncGatewayNow: () -> Unit,
    onPruneExpired: () -> Unit,
    onWipeMessages: () -> Unit,
    onResetIdentity: () -> Unit
) {
    var aliasInput by remember(state.settings.alias) { mutableStateOf(state.settings.alias) }
    var gatewayEnabled by remember(state.settings.gatewayEnabled) { mutableStateOf(state.settings.gatewayEnabled) }
    var gatewayUrl by remember(state.settings.gatewayBaseUrl) { mutableStateOf(state.settings.gatewayBaseUrl) }
    var gatewayToken by remember(state.settings.gatewayToken) { mutableStateOf(state.settings.gatewayToken) }
    var confirmResetIdentity by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(title = stringResource(R.string.settings_title), onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Device Alias
            item {
                OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = aliasInput,
                            onValueChange = { aliasInput = it },
                            label = { Text(stringResource(R.string.settings_alias_label)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onSetAlias(aliasInput) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(stringResource(R.string.settings_save_alias))
                        }
                    }
                }
            }

            // Language (English / Bengali / Hindi)
            item {
                OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("en" to "English", "bn" to "বাংলা", "hi" to "हिन्दी").forEach { (tag, label) ->
                                FilterChip(
                                    selected = state.settings.languageTag == tag,
                                    onClick = { onSetLanguage(tag) },
                                    label = { Text(label) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Relaying & Duty Cycle & Emergency Mode
            item {
                OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.settings_relay_toggle), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.settings_relay_desc), style = MaterialTheme.typography.bodyMedium)
                            }
                            Switch(
                                checked = state.settings.relayEnabled,
                                onCheckedChange = onToggleRelay
                            )
                        }

                        Text(stringResource(R.string.settings_duty_cycle), style = MaterialTheme.typography.titleMedium)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(
                                DutyCycleMode.LOW_POWER to stringResource(R.string.settings_duty_low),
                                DutyCycleMode.BALANCED to stringResource(R.string.settings_duty_balanced),
                                DutyCycleMode.ACTIVE_DRILL to stringResource(R.string.settings_duty_active)
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = state.settings.dutyCycleMode == mode,
                                    onClick = { onSetDutyCycle(mode) },
                                    label = { Text(label) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.settings_emergency_mode), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.settings_emergency_desc), style = MaterialTheme.typography.bodyMedium)
                            }
                            Switch(
                                checked = state.settings.emergencyMode,
                                onCheckedChange = onSetEmergencyMode
                            )
                        }

                        Text("Default Location Precision", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                LocationPrecision.OFF to "Off",
                                LocationPrecision.COARSE_1KM to "~1 km",
                                LocationPrecision.EXACT to "Exact"
                            ).forEach { (prec, label) ->
                                FilterChip(
                                    selected = state.settings.defaultLocationPrecision == prec,
                                    onClick = { onSetDefaultPrecision(prec) },
                                    label = { Text(label) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Optional Internet Gateway
            item {
                OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_gateway_title), style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.settings_gateway_enable), modifier = Modifier.weight(1f))
                            Switch(checked = gatewayEnabled, onCheckedChange = { gatewayEnabled = it })
                        }
                        OutlinedTextField(
                            value = gatewayUrl,
                            onValueChange = { gatewayUrl = it },
                            label = { Text(stringResource(R.string.settings_gateway_url)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = gatewayToken,
                            onValueChange = { gatewayToken = it },
                            label = { Text(stringResource(R.string.settings_gateway_token)) },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onSaveGateway(gatewayEnabled, gatewayUrl, gatewayToken) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Save Gateway")
                            }
                            OutlinedButton(
                                enabled = state.settings.gatewayEnabled && state.settings.gatewayBaseUrl.isNotBlank(),
                                onClick = onSyncGatewayNow,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(stringResource(R.string.settings_gateway_sync_now))
                            }
                        }
                    }
                }
            }

            // Privacy & Traffic Analysis Notice
            item {
                HonestBanner(
                    text = stringResource(R.string.settings_privacy_notice),
                    tone = BannerTone.INFO
                )
            }

            // Data Deletion Controls
            item {
                OutlinedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_data_deletion), style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(
                            onClick = onPruneExpired,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(stringResource(R.string.settings_clear_expired))
                        }
                        OutlinedButton(
                            onClick = onWipeMessages,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(stringResource(R.string.settings_wipe_messages))
                        }
                        Button(
                            onClick = { confirmResetIdentity = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(stringResource(R.string.settings_reset_identity))
                        }
                    }
                }
            }
        }
    }

    if (confirmResetIdentity) {
        AlertDialog(
            onDismissRequest = { confirmResetIdentity = false },
            title = { Text(stringResource(R.string.settings_reset_identity)) },
            text = { Text("This deletes all stored messages, peer trust records, and rotates your Ed25519 + HPKE keys. Contacts must re-verify you.") },
            confirmButton = {
                Button(
                    onClick = {
                        onResetIdentity()
                        confirmResetIdentity = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { confirmResetIdentity = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
