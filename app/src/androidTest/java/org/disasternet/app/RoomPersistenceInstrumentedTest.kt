package org.disasternet.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.disasternet.app.data.local.DisasterNetDatabase
import org.disasternet.app.data.local.MeshPersistenceStore
import org.disasternet.app.data.local.MessageEntity
import org.disasternet.app.data.local.ReceiptEntity
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.MessageKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomPersistenceInstrumentedTest {

    private lateinit var db: DisasterNetDatabase
    private lateinit var store: MeshPersistenceStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DisasterNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = MeshPersistenceStore(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun atomicDeduplicationBetterHopUpgradeCustodyAndReceiptTransitions() = runBlocking {
        val now = 1_795_755_600_000L
        val incoming = MessageEntity(
            id = "m-100",
            senderId = "peer-a",
            senderSigningKey = "key-a",
            recipientId = "peer-c",
            kind = MessageKind.CHAT,
            createdAt = now,
            expiresAt = now + 3_600_000L,
            priority = 10,
            body = "cipher",
            encrypted = true,
            signature = "sig",
            hopBudget = 2,
            status = DeliveryState.QUEUED,
            isLocal = false,
            receivedAt = now
        )

        val first = store.saveIncomingMessageAtomically(incoming, "peer-b", now)
        assertTrue(first.newlySaved)
        assertFalse(first.upgradedBetterHop)

        // Same or lower hop budget is deduplicated
        val dup = store.saveIncomingMessageAtomically(incoming.copy(hopBudget = 2), "peer-d", now + 100)
        assertFalse(dup.newlySaved)
        assertFalse(dup.upgradedBetterHop)

        // Strictly better hop budget upgrades without creating a duplicate row
        val better = store.saveIncomingMessageAtomically(incoming.copy(hopBudget = 4), "peer-e", now + 200)
        assertFalse(better.newlySaved)
        assertTrue(better.upgradedBetterHop)
        assertEquals(4, store.messageDao.getById("m-100")?.hopBudget)

        // Custody + verified receipt progression
        store.recordCustodyAckAtomically("m-100", "peer-f", now + 300)
        assertEquals(DeliveryState.RELAYED, store.messageDao.getById("m-100")?.status)

        store.recordDeliveryReceiptAtomically(
            ReceiptEntity(
                receiptId = "r-1",
                targetMessageId = "m-100",
                recipientId = "peer-c",
                signature = "sig-c",
                timestamp = now + 400,
                verified = true
            )
        )
        assertEquals(DeliveryState.DELIVERED, store.messageDao.getById("m-100")?.status)
    }
}
