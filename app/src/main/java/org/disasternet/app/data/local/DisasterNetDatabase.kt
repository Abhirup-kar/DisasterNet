package org.disasternet.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.withTransaction
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.domain.model.TrustState

class DisasterNetTypeConverters {
    @TypeConverter
    fun fromMessageKind(value: MessageKind): String = value.name

    @TypeConverter
    fun toMessageKind(value: String): MessageKind = MessageKind.valueOf(value)

    @TypeConverter
    fun fromDeliveryState(value: DeliveryState): String = value.name

    @TypeConverter
    fun toDeliveryState(value: String): DeliveryState = DeliveryState.valueOf(value)

    @TypeConverter
    fun fromTrustState(value: TrustState): String = value.name

    @TypeConverter
    fun toTrustState(value: String): TrustState = TrustState.valueOf(value)
}

@Database(
    entities = [
        MessageEntity::class,
        PeerEntity::class,
        ForwardStateEntity::class,
        ReceiptEntity::class,
        SeenMessageEntity::class,
        OfflineMapPackEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(DisasterNetTypeConverters::class)
abstract class DisasterNetDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun peerDao(): PeerDao
    abstract fun forwardStateDao(): ForwardStateDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun seenMessageDao(): SeenMessageDao
    abstract fun offlineMapPackDao(): OfflineMapPackDao

    companion object {
        @Volatile
        private var instance: DisasterNetDatabase? = null

        fun getInstance(context: Context): DisasterNetDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DisasterNetDatabase::class.java,
                    "disasternet_mesh.db"
                ).build().also { instance = it }
            }
        }
    }
}

data class SaveIncomingOutcome(
    val newlySaved: Boolean,
    val upgradedBetterHop: Boolean
)

/**
 * Atomic transactional persistence facade matching Blueprint Section 06/07/08.
 */
class MeshPersistenceStore(
    private val db: DisasterNetDatabase
) {
    val messageDao: MessageDao get() = db.messageDao()
    val peerDao: PeerDao get() = db.peerDao()
    val forwardStateDao: ForwardStateDao get() = db.forwardStateDao()
    val receiptDao: ReceiptDao get() = db.receiptDao()
    val seenMessageDao: SeenMessageDao get() = db.seenMessageDao()
    val offlineMapPackDao: OfflineMapPackDao get() = db.offlineMapPackDao()

    suspend fun saveIncomingMessageAtomically(
        entity: MessageEntity,
        incomingPeerId: String?,
        nowMs: Long
    ): SaveIncomingOutcome = db.withTransaction {
        val existingSeen = seenMessageDao.get(entity.id)
        if (existingSeen != null) {
            if (entity.hopBudget > existingSeen.bestObservedHopBudget) {
                seenMessageDao.updateBestHopBudget(entity.id, entity.hopBudget)
                messageDao.upgradeHopBudget(entity.id, entity.hopBudget)
                forwardStateDao.requeueBetterHop(
                    messageId = entity.id,
                    excludedPeerId = incomingPeerId ?: "",
                    newBudget = entity.hopBudget
                )
                return@withTransaction SaveIncomingOutcome(newlySaved = false, upgradedBetterHop = true)
            }
            return@withTransaction SaveIncomingOutcome(newlySaved = false, upgradedBetterHop = false)
        }

        seenMessageDao.insertIgnore(
            SeenMessageEntity(
                messageId = entity.id,
                bestObservedHopBudget = entity.hopBudget,
                expiresAt = entity.expiresAt,
                firstSeenAt = nowMs,
                originPeerId = entity.senderId
            )
        )
        val insertedRow = messageDao.insertIgnore(entity)
        if (incomingPeerId != null) {
            forwardStateDao.upsert(
                ForwardStateEntity(
                    messageId = entity.id,
                    peerId = incomingPeerId,
                    confirmedReceipt = true,
                    sentHopBudget = entity.hopBudget
                )
            )
        }
        val count = messageDao.countAll()
        if (count > ProtocolConstants.MAX_STORED_MESSAGES) {
            messageDao.pruneOldestCompleted(count - ProtocolConstants.MAX_STORED_MESSAGES)
        }
        SaveIncomingOutcome(newlySaved = insertedRow != -1L, upgradedBetterHop = false)
    }

    suspend fun saveLocalMessageAtomically(
        entity: MessageEntity,
        nowMs: Long
    ) = db.withTransaction {
        seenMessageDao.insertIgnore(
            SeenMessageEntity(
                messageId = entity.id,
                bestObservedHopBudget = entity.hopBudget,
                expiresAt = entity.expiresAt,
                firstSeenAt = nowMs,
                originPeerId = entity.senderId
            )
        )
        messageDao.insertIgnore(entity)
        val count = messageDao.countAll()
        if (count > ProtocolConstants.MAX_STORED_MESSAGES) {
            messageDao.pruneOldestCompleted(count - ProtocolConstants.MAX_STORED_MESSAGES)
        }
    }

    suspend fun enqueueForPeersAtomically(
        messageId: String,
        peerIds: List<String>,
        hopBudget: Int
    ) = db.withTransaction {
        for (peerId in peerIds) {
            forwardStateDao.insertIgnore(
                ForwardStateEntity(
                    messageId = messageId,
                    peerId = peerId,
                    nextRetryAt = 0L,
                    confirmedReceipt = false,
                    sentHopBudget = hopBudget
                )
            )
        }
    }

    suspend fun recordCustodyAckAtomically(
        messageId: String,
        custodianPeerId: String,
        nowMs: Long
    ) = db.withTransaction {
        val existing = forwardStateDao.get(messageId, custodianPeerId)
        if (existing?.confirmedReceipt == true) return@withTransaction
        if (existing == null) {
            forwardStateDao.upsert(
                ForwardStateEntity(
                    messageId = messageId,
                    peerId = custodianPeerId,
                    lastAttemptAt = nowMs,
                    confirmedReceipt = true
                )
            )
        } else {
            forwardStateDao.markConfirmed(messageId, custodianPeerId)
        }
        messageDao.recordCustody(messageId, custodianPeerId)
    }

    suspend fun recordDeliveryReceiptAtomically(
        receipt: ReceiptEntity
    ) = db.withTransaction {
        receiptDao.insertIgnore(receipt)
        if (receipt.verified) {
            messageDao.markDelivered(
                id = receipt.targetMessageId,
                expectedRecipientId = receipt.recipientId,
                deliveredAt = receipt.timestamp
            )
        }
    }

    suspend fun expireOverdue(nowMs: Long): Int = db.withTransaction {
        val expiredCount = messageDao.markExpired(nowMs)
        seenMessageDao.deleteExpired(nowMs)
        forwardStateDao.deleteForExpiredMessages(nowMs)
        expiredCount
    }

    suspend fun wipeMessagesAndQueue() = db.withTransaction {
        forwardStateDao.deleteAll()
        receiptDao.deleteAll()
        seenMessageDao.deleteAll()
        messageDao.deleteAll()
    }
}
