package org.disasternet.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.disasternet.app.R
import org.disasternet.app.data.local.MessageEntity
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.domain.model.TrustState
import org.disasternet.app.ui.components.BannerTone
import org.disasternet.app.ui.components.DeliveryStateChip
import org.disasternet.app.ui.components.DisasterNetTopBar
import org.disasternet.app.ui.components.HonestBanner
import org.disasternet.app.ui.components.TrustBadge
import org.disasternet.app.ui.components.formatTimestamp
import org.disasternet.app.ui.components.parseChatText
import org.disasternet.app.ui.theme.LocalEmergencyMode
import org.disasternet.app.ui.viewmodel.DisasterNetUiState

@Composable
fun MessagesListScreen(
    state: DisasterNetUiState,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit
) {
    val chatMessages = remember(state.allMessages) {
        state.allMessages.filter {
            it.kind == MessageKind.CHAT || it.kind == MessageKind.CHECKIN
        }
    }
    val broadcastCount = remember(chatMessages) {
        chatMessages.count { it.recipientId == ProtocolConstants.BROADCAST_RECIPIENT }
    }
    val nonBlockedPeers = remember(state.allPeers) {
        state.allPeers.filter { it.trustState != TrustState.BLOCKED }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(title = stringResource(R.string.messages_title), onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedCard(
                    onClick = { onOpenThread(ProtocolConstants.BROADCAST_RECIPIENT) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Campaign,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.messages_broadcast_channel),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.messages_broadcast_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("$broadcastCount", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }

            if (nonBlockedPeers.isEmpty()) {
                item {
                    HonestBanner(
                        text = stringResource(R.string.messages_empty),
                        tone = BannerTone.INFO
                    )
                }
            } else {
                items(nonBlockedPeers, key = { it.peerId }) { peer ->
                    val peerThreadMsgs = chatMessages.filter {
                        (it.senderId == peer.peerId && it.recipientId == state.myPeerId) ||
                            (it.senderId == state.myPeerId && it.recipientId == peer.peerId)
                    }
                    val last = peerThreadMsgs.firstOrNull()
                    OutlinedCard(
                        onClick = { onOpenThread(peer.peerId) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Person, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(peer.alias, style = MaterialTheme.typography.titleMedium)
                                }
                                TrustBadge(peer.trustState)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = "Encrypted",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = last?.let { parseChatText(it) } ?: "Private HPKE encrypted thread",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (last != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = formatTimestamp(last.createdAt),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    DeliveryStateChip(last.status, last.isLocal)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatThreadScreen(
    state: DisasterNetUiState,
    threadId: String,
    onBack: () -> Unit,
    onSendBroadcast: (String) -> Unit,
    onSendPrivate: (peerId: String, text: String) -> Unit
) {
    val isBroadcast = threadId == ProtocolConstants.BROADCAST_RECIPIENT
    val peer = remember(state.allPeers, threadId) {
        state.allPeers.find { it.peerId == threadId }
    }
    val messages = remember(state.allMessages, threadId, state.myPeerId) {
        state.allMessages.filter { msg ->
            if (isBroadcast) {
                msg.kind == MessageKind.CHAT && msg.recipientId == ProtocolConstants.BROADCAST_RECIPIENT
            } else {
                (msg.kind == MessageKind.CHAT || msg.kind == MessageKind.CHECKIN) &&
                    ((msg.senderId == state.myPeerId && msg.recipientId == threadId) ||
                        (msg.senderId == threadId && msg.recipientId == state.myPeerId))
            }
        }.sortedBy { it.createdAt }
    }
    var composerText by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        DisasterNetTopBar(
            title = if (isBroadcast) {
                stringResource(R.string.messages_broadcast_channel)
            } else {
                peer?.alias ?: threadId.take(12)
            },
            onBack = onBack
        )

        val bannerText = when {
            isBroadcast -> stringResource(R.string.messages_public_warning)
            peer?.trustState == TrustState.VERIFIED -> stringResource(R.string.messages_e2ee_verified)
            else -> stringResource(R.string.messages_e2ee_unverified)
        }
        val bannerTone = when {
            isBroadcast -> BannerTone.WARNING
            peer?.trustState == TrustState.VERIFIED -> BannerTone.SAFE
            else -> BannerTone.WARNING
        }

        HonestBanner(
            text = bannerText,
            tone = bannerTone,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val senderName = if (msg.isLocal) {
                    state.settings.alias
                } else {
                    state.allPeers.find { it.peerId == msg.senderId }?.alias ?: msg.senderId.take(8)
                }
                ChatBubble(msg = msg, senderAlias = senderName)
            }
        }

        Surface(
            tonalElevation = 4.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .padding(12.dp)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = composerText,
                    onValueChange = { if (it.length <= ProtocolConstants.MAX_TEXT_LENGTH) composerText = it },
                    placeholder = { Text(stringResource(R.string.messages_compose_hint)) },
                    maxLines = 4,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val trimmed = composerText.trim()
                        if (trimmed.isNotEmpty()) {
                            if (isBroadcast) onSendBroadcast(trimmed) else onSendPrivate(threadId, trimmed)
                            composerText = ""
                        }
                    },
                    enabled = composerText.isNotBlank(),
                    modifier = Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 52.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.messages_send)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    msg: MessageEntity,
    senderAlias: String
) {
    val emergency = LocalEmergencyMode.current
    val bgColor = if (msg.isLocal) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (msg.isLocal) Alignment.End else Alignment.Start
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = bgColor),
            border = BorderStroke(if (emergency) 2.dp else 1.dp, MaterialTheme.colorScheme.outline),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(senderAlias, style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = if (msg.encrypted) "HPKE E2EE" else "Public",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Text(
                    text = parseChatText(msg),
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = formatTimestamp(msg.createdAt),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = stringResource(
                                R.string.messages_hops_custody,
                                msg.hopBudget,
                                msg.custodyCount
                            ),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    DeliveryStateChip(msg.status, msg.isLocal)
                }
            }
        }
    }
}
