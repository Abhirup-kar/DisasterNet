package org.disasternet.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.TrustState

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Query(
        "SELECT * FROM messages " +
            "WHERE (recipientId = :broadcastRecipient AND kind = :chatKind) " +
            "OR (kind IN (:chatKind, :checkinKind) AND " +
            "((senderId = :myPeerId AND recipientId = :peerId) OR (senderId = :peerId AND recipientId = :myPeerId))) " +
            "ORDER BY createdAt ASC"
    )
    fun observeChatHistory(
        myPeerId: String,
        peerId: String,
        broadcastRecipient: String = "BROADCAST",
        chatKind: MessageKind = MessageKind.CHAT,
        checkinKind: MessageKind = MessageKind.CHECKIN
    ): Flow<List<MessageEntity>>

    @Query(
        "SELECT * FROM messages WHERE kind = :chatKind AND recipientId = :broadcastRecipient ORDER BY createdAt ASC"
    )
    fun observeBroadcastChat(
        broadcastRecipient: String = "BROADCAST",
        chatKind: MessageKind = MessageKind.CHAT
    ): Flow<List<MessageEntity>>

    @Query(
        "SELECT * FROM messages WHERE kind = :sosKind ORDER BY createdAt DESC"
    )
    fun observeAllSos(sosKind: MessageKind = MessageKind.SOS): Flow<List<MessageEntity>>

    @Query(
        "SELECT * FROM messages WHERE kind = :resourceKind ORDER BY createdAt DESC"
    )
    fun observeAllResources(resourceKind: MessageKind = MessageKind.RESOURCE): Flow<List<MessageEntity>>

    @Query("SELECT COUNT(*) FROM messages WHERE status IN (:queued, :sending) AND isLocal = 1")
    fun observeLocalPendingCount(
        queued: DeliveryState = DeliveryState.QUEUED,
        sending: DeliveryState = DeliveryState.SENDING
    ): Flow<Int>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE status IN (:states) AND expiresAt > :nowMs AND hopBudget > 0")
    suspend fun getEligibleForForwarding(
        nowMs: Long,
        states: List<DeliveryState> = listOf(
            DeliveryState.QUEUED,
            DeliveryState.SENDING,
            DeliveryState.RELAYED
        )
    ): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE expiresAt > :nowMs AND (recipientId = 'BROADCAST' OR encrypted = 1)")
    suspend fun getGatewayUploadCandidates(nowMs: Long): List<MessageEntity>

    @Query("SELECT id FROM messages WHERE expiresAt > :nowMs ORDER BY receivedAt DESC LIMIT :limit")
    suspend fun getKnownActiveIds(nowMs: Long, limit: Int): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: MessageEntity): Long

    @Query("UPDATE messages SET hopBudget = :hopBudget WHERE id = :id AND hopBudget < :hopBudget")
    suspend fun upgradeHopBudget(id: String, hopBudget: Int)

    @Query(
        "UPDATE messages SET status = :newStatus WHERE id = :id AND status IN (:allowedPrevious)"
    )
    suspend fun updateStatusIfIn(
        id: String,
        newStatus: DeliveryState,
        allowedPrevious: List<DeliveryState>
    )

    @Query(
        "UPDATE messages SET custodyCount = custodyCount + 1, lastRelayPeerId = :relayPeerId, " +
            "status = CASE WHEN status IN ('QUEUED', 'SENDING') THEN 'RELAYED' ELSE status END " +
            "WHERE id = :id"
    )
    suspend fun recordCustody(id: String, relayPeerId: String)

    @Query(
        "UPDATE messages SET status = :delivered, deliveredAt = :deliveredAt " +
            "WHERE id = :id AND recipientId = :expectedRecipientId AND recipientId != 'BROADCAST'"
    )
    suspend fun markDelivered(
        id: String,
        expectedRecipientId: String,
        deliveredAt: Long,
        delivered: DeliveryState = DeliveryState.DELIVERED
    )

    @Query(
        "UPDATE messages SET status = :expired WHERE expiresAt <= :nowMs AND status IN (:pending)"
    )
    suspend fun markExpired(
        nowMs: Long,
        expired: DeliveryState = DeliveryState.EXPIRED,
        pending: List<DeliveryState> = listOf(
            DeliveryState.QUEUED,
            DeliveryState.SENDING,
            DeliveryState.RELAYED
        )
    ): Int

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun countAll(): Int

    @Query(
        "DELETE FROM messages WHERE id IN (" +
            "SELECT id FROM messages WHERE status IN ('EXPIRED', 'DELIVERED') ORDER BY receivedAt ASC LIMIT :excess" +
            ")"
    )
    suspend fun pruneOldestCompleted(excess: Int)

    @Query("DELETE FROM messages WHERE expiresAt <= :nowMs")
    suspend fun deleteExpired(nowMs: Long): Int

    @Query("DELETE FROM messages")
    suspend fun deleteAll()
}

@Dao
interface PeerDao {
    @Query("SELECT * FROM peers ORDER BY lastSeenAt DESC")
    fun observeAll(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE isTrustedContact = 1 AND trustState = :verified ORDER BY alias ASC")
    fun observeTrustedContacts(verified: TrustState = TrustState.VERIFIED): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE peerId = :peerId LIMIT 1")
    suspend fun getById(peerId: String): PeerEntity?

    @Query("SELECT * FROM peers")
    suspend fun getAllOnce(): List<PeerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(peer: PeerEntity)

    @Query("UPDATE peers SET trustState = :trustState WHERE peerId = :peerId")
    suspend fun updateTrustState(peerId: String, trustState: TrustState)

    @Query("UPDATE peers SET isTrustedContact = :trusted WHERE peerId = :peerId")
    suspend fun updateTrustedContact(peerId: String, trusted: Boolean)

    @Query("UPDATE peers SET isMuted = :muted WHERE peerId = :peerId")
    suspend fun updateMuted(peerId: String, muted: Boolean)

    @Query("UPDATE peers SET relayCount = relayCount + 1, lastSeenAt = :seenAt WHERE peerId = :peerId")
    suspend fun incrementRelayCount(peerId: String, seenAt: Long)

    @Query("DELETE FROM peers")
    suspend fun deleteAll()
}

@Dao
interface ForwardStateDao {
    @Query("SELECT * FROM forward_states WHERE messageId = :messageId")
    suspend fun getForMessage(messageId: String): List<ForwardStateEntity>

    @Query("SELECT * FROM forward_states WHERE messageId = :messageId AND peerId = :peerId LIMIT 1")
    suspend fun get(messageId: String, peerId: String): ForwardStateEntity?

    @Query(
        "SELECT * FROM forward_states WHERE peerId = :peerId AND confirmedReceipt = 0 AND nextRetryAt <= :nowMs"
    )
    suspend fun getDueForPeer(peerId: String, nowMs: Long): List<ForwardStateEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(state: ForwardStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: ForwardStateEntity)

    @Query(
        "UPDATE forward_states SET confirmedReceipt = 0, nextRetryAt = 0, sentHopBudget = :newBudget " +
            "WHERE messageId = :messageId AND peerId != :excludedPeerId AND sentHopBudget < :newBudget"
    )
    suspend fun requeueBetterHop(messageId: String, excludedPeerId: String, newBudget: Int)

    @Query(
        "UPDATE forward_states SET lastAttemptAt = :attemptAt, nextRetryAt = :nextRetryAt, " +
            "attemptCount = attemptCount + 1, sentHopBudget = :sentHopBudget " +
            "WHERE messageId = :messageId AND peerId = :peerId"
    )
    suspend fun recordAttempt(
        messageId: String,
        peerId: String,
        attemptAt: Long,
        nextRetryAt: Long,
        sentHopBudget: Int
    )

    @Query(
        "UPDATE forward_states SET confirmedReceipt = 1 WHERE messageId = :messageId AND peerId = :peerId"
    )
    suspend fun markConfirmed(messageId: String, peerId: String)

    @Query("DELETE FROM forward_states WHERE messageId IN (SELECT id FROM messages WHERE expiresAt <= :nowMs)")
    suspend fun deleteForExpiredMessages(nowMs: Long)

    @Query("DELETE FROM forward_states")
    suspend fun deleteAll()
}

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM receipts ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE verified = 1 ORDER BY timestamp DESC LIMIT 100")
    suspend fun getVerifiedReceiptsOnce(): List<ReceiptEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(receipt: ReceiptEntity)

    @Query("DELETE FROM receipts")
    suspend fun deleteAll()
}

@Dao
interface SeenMessageDao {
    @Query("SELECT * FROM seen_messages WHERE messageId = :messageId LIMIT 1")
    suspend fun get(messageId: String): SeenMessageEntity?

    @Query("SELECT messageId FROM seen_messages WHERE expiresAt > :nowMs")
    suspend fun getActiveIds(nowMs: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(seen: SeenMessageEntity)

    @Query(
        "UPDATE seen_messages SET bestObservedHopBudget = :hopBudget " +
            "WHERE messageId = :messageId AND bestObservedHopBudget < :hopBudget"
    )
    suspend fun updateBestHopBudget(messageId: String, hopBudget: Int)

    @Query("DELETE FROM seen_messages WHERE expiresAt <= :nowMs")
    suspend fun deleteExpired(nowMs: Long): Int

    @Query("DELETE FROM seen_messages")
    suspend fun deleteAll()
}

@Dao
interface OfflineMapPackDao {
    @Query("SELECT * FROM offline_map_packs ORDER BY downloadedAt DESC")
    fun observeAll(): Flow<List<OfflineMapPackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pack: OfflineMapPackEntity)

    @Query("DELETE FROM offline_map_packs WHERE packId = :packId")
    suspend fun deleteById(packId: String)

    @Query("DELETE FROM offline_map_packs")
    suspend fun deleteAll()
}
