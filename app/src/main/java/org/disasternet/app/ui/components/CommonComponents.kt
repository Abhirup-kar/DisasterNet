package org.disasternet.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.disasternet.app.R
import org.disasternet.app.data.local.MessageEntity
import org.disasternet.app.data.local.PeerEntity
import org.disasternet.app.domain.model.ChatBody
import org.disasternet.app.domain.model.CheckInBody
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.LocationPrecision
import org.disasternet.app.domain.model.PendingPairingRequest
import org.disasternet.app.domain.model.ResourceBody
import org.disasternet.app.domain.model.SosBody
import org.disasternet.app.domain.model.TrustState
import org.disasternet.app.domain.model.WireCodec
import org.disasternet.app.security.IdentityManager
import org.disasternet.app.security.QrCodeGenerator
import org.disasternet.app.ui.theme.HighContrastSafe
import org.disasternet.app.ui.theme.LocalEmergencyMode
import org.disasternet.app.ui.theme.SafeGreen
import org.disasternet.app.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisasterNetTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {}
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondary,
            titleContentColor = MaterialTheme.colorScheme.onSecondary,
            navigationIconContentColor = MaterialTheme.colorScheme.onSecondary,
            actionIconContentColor = MaterialTheme.colorScheme.onSecondary
        )
    )
}

enum class BannerTone { INFO, WARNING, DANGER, SAFE }

@Composable
fun HonestBanner(
    text: String,
    tone: BannerTone = BannerTone.INFO,
    modifier: Modifier = Modifier
) {
    val emergency = LocalEmergencyMode.current
    val (icon, bg, fg, border) = when (tone) {
        BannerTone.INFO -> Quad(
            Icons.Default.Info,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            MaterialTheme.colorScheme.outline
        )
        BannerTone.WARNING -> Quad(
            Icons.Default.Warning,
            if (emergency) Color(0xFF332400) else Color(0xFFFEF3C7),
            if (emergency) Color.White else Color(0xFF78350F),
            if (emergency) MaterialTheme.colorScheme.primary else WarningAmber
        )
        BannerTone.DANGER -> Quad(
            Icons.Default.ErrorOutline,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.error
        )
        BannerTone.SAFE -> Quad(
            Icons.Default.CheckCircle,
            if (emergency) Color(0xFF00331A) else Color(0xFFDCFCE7),
            if (emergency) Color.White else Color(0xFF14532D),
            if (emergency) HighContrastSafe else SafeGreen
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(if (emergency) 2.dp else 1.dp, border)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = fg
            )
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
fun DeliveryStateChip(
    state: DeliveryState,
    isLocal: Boolean,
    modifier: Modifier = Modifier
) {
    val emergency = LocalEmergencyMode.current
    val (icon, label) = when {
        !isLocal && state != DeliveryState.EXPIRED -> Icons.Default.CheckCircle to "Received"
        state == DeliveryState.QUEUED -> Icons.Default.Schedule to stringResource(R.string.state_queued)
        state == DeliveryState.SENDING -> Icons.Default.Upload to stringResource(R.string.state_sending)
        state == DeliveryState.RELAYED -> Icons.Default.Sync to stringResource(R.string.state_relayed)
        state == DeliveryState.DELIVERED -> Icons.Default.DoneAll to stringResource(R.string.state_delivered)
        state == DeliveryState.EXPIRED -> Icons.Default.EventBusy to stringResource(R.string.state_expired)
        else -> Icons.Default.ErrorOutline to stringResource(R.string.state_failed)
    }

    val tint = when (state) {
        DeliveryState.DELIVERED -> if (emergency) HighContrastSafe else SafeGreen
        DeliveryState.EXPIRED, DeliveryState.FAILED -> MaterialTheme.colorScheme.error
        DeliveryState.RELAYED -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun TrustBadge(trustState: TrustState) {
    val emergency = LocalEmergencyMode.current
    val (icon, label, tint) = when (trustState) {
        TrustState.VERIFIED -> Triple(
            Icons.Default.VerifiedUser,
            stringResource(R.string.trust_verified),
            if (emergency) HighContrastSafe else SafeGreen
        )
        TrustState.PAIRED_UNVERIFIED -> Triple(
            Icons.Default.Warning,
            stringResource(R.string.trust_unverified),
            if (emergency) MaterialTheme.colorScheme.primary else WarningAmber
        )
        TrustState.BLOCKED -> Triple(
            Icons.Default.Block,
            stringResource(R.string.trust_blocked),
            MaterialTheme.colorScheme.error
        )
        TrustState.DISCOVERED -> Triple(
            Icons.Default.Info,
            stringResource(R.string.trust_discovered),
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, tint)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun PairingConfirmationDialog(
    request: PendingPairingRequest,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onReject,
        title = { Text(stringResource(R.string.pairing_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.pairing_body, request.endpointName))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = request.authenticationDigits,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onAccept,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.pairing_accept))
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onReject,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.pairing_reject))
            }
        }
    )
}

@Composable
fun MyIdentityQrDialog(
    alias: String,
    peerId: String,
    shortCode: String,
    verificationUri: String,
    onDismiss: () -> Unit
) {
    val qrBitmap = remember(verificationUri) { QrCodeGenerator.generateBitmap(verificationUri, 420) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nearby_my_identity)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(alias, style = MaterialTheme.typography.titleMedium)
                if (qrBitmap != null) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Identity QR code for $alias",
                        modifier = Modifier.size(210.dp)
                    )
                }
                Text(
                    text = "Code: $shortCode",
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace)
                )
                Text(
                    text = "Peer ID: ${peerId.take(16)}…",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                )
                OutlinedTextField(
                    value = verificationUri,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Shareable URI") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun PeerVerificationDialog(
    peer: PeerEntity,
    onMarkVerified: () -> Unit,
    onDismiss: () -> Unit
) {
    val code = remember(peer) {
        IdentityManager.deriveShortCode(peer.signingPublicKey, peer.encryptionPublicKey)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.verify_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.verify_dialog_instructions, peer.alias))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = code,
                        style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(14.dp)
                    )
                }
                Text(
                    text = "Fingerprint ID: ${peer.peerId}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onMarkVerified()
                    onDismiss()
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.verify_mark_verified))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun SafeCheckInDialog(
    trustedContacts: List<PeerEntity>,
    onSendCheckIn: (note: String, includeLocation: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val defaultNote = stringResource(R.string.checkin_note_default)
    var note by remember { mutableStateOf(defaultNote) }
    var includeLocation by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.checkin_dialog_title))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.checkin_dialog_body))
                if (trustedContacts.isEmpty()) {
                    HonestBanner(
                        text = stringResource(R.string.checkin_no_trusted_contacts),
                        tone = BannerTone.WARNING
                    )
                } else {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text(stringResource(R.string.checkin_note_label)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = includeLocation,
                            onCheckedChange = { includeLocation = it }
                        )
                        Text(stringResource(R.string.checkin_include_location))
                    }
                    Text(
                        text = "Recipients: ${trustedContacts.joinToString { it.alias }}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = trustedContacts.isNotEmpty(),
                onClick = {
                    onSendCheckIn(note, includeLocation)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = SafeGreen),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.checkin_send_button, trustedContacts.size))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

fun formatTimestamp(ts: Long): String {
    val fmt = SimpleDateFormat("HH:mm, MMM d", Locale.getDefault())
    return fmt.format(Date(ts))
}

fun formatRelativeAge(ts: Long, now: Long = System.currentTimeMillis()): String {
    val diffSec = ((now - ts) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "${diffSec}s ago"
        diffSec < 3600 -> "${diffSec / 60}m ago"
        diffSec < 86400 -> "${diffSec / 3600}h ago"
        else -> "${diffSec / 86400}d ago"
    }
}

fun formatExpiryRemaining(expiresAt: Long, now: Long = System.currentTimeMillis()): String {
    val diff = expiresAt - now
    if (diff <= 0L) return "Expired"
    val mins = diff / 60_000L
    return if (mins < 60) "Expires in ${mins}m" else "Expires in ${mins / 60}h ${mins % 60}m"
}

fun parseChatText(msg: MessageEntity): String {
    val raw = msg.decryptedBody ?: if (!msg.encrypted) msg.body else return "[Encrypted message — relay copy]"
    return runCatching {
        WireCodec.json.decodeFromString(ChatBody.serializer(), raw).text
    }.getOrElse {
        runCatching {
            val checkIn = WireCodec.json.decodeFromString(CheckInBody.serializer(), raw)
            val locText = checkIn.location?.let {
                " (${"%.4f".format(it.lat)}, ${"%.4f".format(it.lon)})"
            } ?: ""
            "[I AM SAFE] ${checkIn.note}$locText"
        }.getOrDefault(raw)
    }
}

fun parseSosBody(msg: MessageEntity): SosBody? =
    runCatching {
        WireCodec.json.decodeFromString(SosBody.serializer(), msg.decryptedBody ?: msg.body)
    }.getOrNull()

fun parseResourceBody(msg: MessageEntity): ResourceBody? =
    runCatching {
        WireCodec.json.decodeFromString(ResourceBody.serializer(), msg.decryptedBody ?: msg.body)
    }.getOrNull()
