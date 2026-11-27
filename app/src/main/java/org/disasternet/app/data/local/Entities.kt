package org.disasternet.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.TrustState

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["status", "expiresAt"]),
        Index(value = ["recipientId", "createdAt"]),
        Index(value = ["kind", "expiresAt"])
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val senderId: String,
    val senderSigningKey: String,
    val recipientId: String,
    val kind: MessageKind,
    val createdAt: Long,
    val expiresAt: Long,
    val priority: Int,
    val body: String,
    val decryptedBody: String? = null,
    val encrypted: Boolean = false,
    val signature: String,
    val hopBudget: Int,
    val observedHops: Int = 0,
    val status: DeliveryState,
    val isLocal: Boolean,
    val receivedAt: Long,
    val custodyCount: Int = 0,
    val lastRelayPeerId: String? = null,
    val deliveredAt: Long? = null
)

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val peerId: String,
    val alias: String,
    val signingPublicKey: String,
    val encryptionPublicKey: String,
    val trustState: TrustState,
    val lastSeenAt: Long,
    val relayCount: Int = 0,
    val observedHops: Int = 1,
    val isTrustedContact: Boolean = false,
    val isMuted: Boolean = false
)

@Entity(
    tableName = "forward_states",
    primaryKeys = ["messageId", "peerId"],
    indices = [Index(value = ["peerId", "confirmedReceipt", "nextRetryAt"])]
)
data class ForwardStateEntity(
    val messageId: String,
    val peerId: String,
    val lastAttemptAt: Long = 0L,
    val nextRetryAt: Long = 0L,
    val attemptCount: Int = 0,
    val confirmedReceipt: Boolean = false,
    val sentHopBudget: Int = 0
)

@Entity(
    tableName = "receipts",
    indices = [Index(value = ["targetMessageId"])]
)
data class ReceiptEntity(
    @PrimaryKey val receiptId: String,
    val targetMessageId: String,
    val recipientId: String,
    val signature: String,
    val timestamp: Long,
    val verified: Boolean
)

@Entity(
    tableName = "seen_messages",
    indices = [Index(value = ["expiresAt"])]
)
data class SeenMessageEntity(
    @PrimaryKey val messageId: String,
    val bestObservedHopBudget: Int,
    val expiresAt: Long,
    val firstSeenAt: Long,
    val originPeerId: String
)

@Entity(tableName = "offline_map_packs")
data class OfflineMapPackEntity(
    @PrimaryKey val packId: String,
    val regionName: String,
    val styleUri: String,
    val boundsJson: String,
    val attribution: String,
    val downloadedAt: Long,
    val sizeBytes: Long,
    val status: String
)
