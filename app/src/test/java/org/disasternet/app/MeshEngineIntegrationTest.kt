package org.disasternet.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.disasternet.app.data.local.DisasterNetDatabase
import org.disasternet.app.data.local.MeshPersistenceStore
import org.disasternet.app.data.local.PeerEntity
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.LocationPayload
import org.disasternet.app.domain.model.MessageEnvelope
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.domain.model.SosCategory
import org.disasternet.app.domain.model.TrustState
import org.disasternet.app.domain.routing.RoutingPolicy
import org.disasternet.app.mesh.MeshEngine
import org.disasternet.app.mesh.SendOutcome
import org.disasternet.app.security.IdentityManager
import org.disasternet.app.security.InMemoryIdentityKeyStore
import org.disasternet.app.ui.components.parseChatText
import org.disasternet.app.ui.components.parseSosBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MeshEngineIntegrationTest {

    private class TestNode(
        val name: String,
        val db: DisasterNetDatabase,
        val identity: IdentityManager,
        val transport: SimulatedTransport,
        val scope: CoroutineScope,
        val engine: MeshEngine
    ) {
        val persistence = MeshPersistenceStore(db)

        fun close() {
            engine.shutdown()
            scope.cancel()
            db.close()
        }
    }

    private fun createNode(
        name: String,
        network: SimulatedMeshNetwork,
        clock: MutableClock,
        relayEnabled: Boolean = true,
        dbFile: File? = null,
        existingIdentity: IdentityManager? = null
    ): TestNode {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = if (dbFile == null) {
            Room.inMemoryDatabaseBuilder(context, DisasterNetDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        } else {
            Room.databaseBuilder(context, DisasterNetDatabase::class.java, dbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
        }
        val persistence = MeshPersistenceStore(db)
        val identity = existingIdentity ?: IdentityManager(InMemoryIdentityKeyStore())
        val transport = network.createTransport(name)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engine = MeshEngine(
            identity = identity,
            persistence = persistence,
            transport = transport,
            aliasProvider = { name },
            isRelayEnabled = { relayEnabled },
            scope = scope,
            clock = clock,
            enablePeriodicTicker = false
        )
        engine.start()
        return TestNode(name, db, identity, transport, scope, engine)
    }

    private suspend fun awaitUntil(timeoutMs: Long = 5_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(25L)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    @Test
    fun t01_twoPhonesExchangeEncryptedMessagesBothWaysOffline() = runBlocking {
        val clock = MutableClock()
        val network = SimulatedMeshNetwork()
        val a = createNode("PhoneA", network, clock)
        val b = createNode("PhoneB", network, clock)
        try {
            network.connectBidirectional("PhoneA", "PhoneB")
            awaitUntil {
                a.db.peerDao().getById(b.identity.getPeerId()) != null &&
                    b.db.peerDao().getById(a.identity.getPeerId()) != null
            }

            val sendA = a.engine.sendPrivateChat(b.identity.getPeerId(), "Hello from A") as SendOutcome.Queued
            val sendB = b.engine.sendPrivateChat(a.identity.getPeerId(), "Reply from B") as SendOutcome.Queued

            awaitUntil {
                a.db.messageDao().getById(sendA.messageId)?.status == DeliveryState.DELIVERED &&
                    b.db.messageDao().getById(sendB.messageId)?.status == DeliveryState.DELIVERED
            }

            val receivedOnB = b.db.messageDao().getById(sendA.messageId)!!
            val receivedOnA = a.db.messageDao().getById(sendB.messageId)!!
            assertEquals("Hello from A", parseChatText(receivedOnB))
            assertEquals("Reply from B", parseChatText(receivedOnA))
        } finally {
            a.close()
            b.close()
        }
    }

    @Test
    fun t02_threePhoneRelayDeliversE2eeMessageWithoutDirectACLinkAndRelayCannotRead() = runBlocking {
        val clock = MutableClock()
        val network = SimulatedMeshNetwork()
        val a = createNode("PhoneA", network, clock)
        val b = createNode("PhoneB", network, clock, relayEnabled = true)
        val c = createNode("PhoneC", network, clock)
        try {
            // A and C pre-exchanged verified public identities before disaster separated them.
            a.engine.upsertKnownPeer(
                PeerEntity(
                    peerId = c.identity.getPeerId(),
                    alias = "PhoneC",
                    signingPublicKey = c.identity.getSigningPublicKeyBase64(),
                    encryptionPublicKey = c.identity.getEncryptionPublicKeyBase64(),
                    trustState = TrustState.VERIFIED,
                    lastSeenAt = clock.nowMillis()
                )
            )
            c.engine.upsertKnownPeer(
                PeerEntity(
                    peerId = a.identity.getPeerId(),
                    alias = "PhoneA",
                    signingPublicKey = a.identity.getSigningPublicKeyBase64(),
                    encryptionPublicKey = a.identity.getEncryptionPublicKeyBase64(),
                    trustState = TrustState.VERIFIED,
                    lastSeenAt = clock.nowMillis()
                )
            )

            // Connect ONLY A <-> B and B <-> C (no direct A <-> C connection!).
            network.connectBidirectional("PhoneA", "PhoneB")
            network.connectBidirectional("PhoneB", "PhoneC")
            awaitUntil {
                a.engine.liveConnections.value.values.any { it.handshakeComplete } &&
                    b.engine.liveConnections.value.values.count { it.handshakeComplete } == 2 &&
                    c.engine.liveConnections.value.values.any { it.handshakeComplete }
            }

            val secretText = "Need insulin at North Gate"
            val queued = a.engine.sendPrivateChat(c.identity.getPeerId(), secretText) as SendOutcome.Queued

            // Wait for C to receive and A to receive end-to-end ACK back through B.
            awaitUntil {
                c.db.messageDao().getById(queued.messageId) != null &&
                    a.db.messageDao().getById(queued.messageId)?.status == DeliveryState.DELIVERED
            }

            // Verify B relayed ciphertext blindly and CANNOT read plaintext!
            val relayCopyOnB = b.db.messageDao().getById(queued.messageId)!!
            assertTrue(relayCopyOnB.encrypted)
            assertNull(relayCopyOnB.decryptedBody)
            assertFalse(relayCopyOnB.body.contains(secretText))

            // Verify C decrypted the exact message and zero A <-> C frames occurred directly.
            val deliveredOnC = c.db.messageDao().getById(queued.messageId)!!
            assertEquals(secretText, parseChatText(deliveredOnC))
            assertTrue(
                network.transmittedFrames.none { (from, to, _) ->
                    (from == "PhoneA" && to == "PhoneC") || (from == "PhoneC" && to == "PhoneA")
                }
            )
        } finally {
            a.close()
            b.close()
            c.close()
        }
    }

    @Test
    fun t03_storeAndForwardSurvivesMiddlePhoneDisconnectAndProcessRestart() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFileB = File.createTempFile("disasternet_b_restart_", ".db", context.cacheDir)
        dbFileB.delete()

        val clock = MutableClock()
        val network = SimulatedMeshNetwork()
        val a = createNode("PhoneA", network, clock)
        val bIdentity = IdentityManager(InMemoryIdentityKeyStore())
        var b = createNode("PhoneB", network, clock, dbFile = dbFileB, existingIdentity = bIdentity)
        val c = createNode("PhoneC", network, clock)
        try {
            a.engine.upsertKnownPeer(
                PeerEntity(
                    peerId = c.identity.getPeerId(),
                    alias = "PhoneC",
                    signingPublicKey = c.identity.getSigningPublicKeyBase64(),
                    encryptionPublicKey = c.identity.getEncryptionPublicKeyBase64(),
                    trustState = TrustState.VERIFIED,
                    lastSeenAt = clock.nowMillis()
                )
            )
            c.engine.upsertKnownPeer(
                PeerEntity(
                    peerId = a.identity.getPeerId(),
                    alias = "PhoneA",
                    signingPublicKey = a.identity.getSigningPublicKeyBase64(),
                    encryptionPublicKey = a.identity.getEncryptionPublicKeyBase64(),
                    trustState = TrustState.VERIFIED,
                    lastSeenAt = clock.nowMillis()
                )
            )

            // Phase 1: A meets B while C is disconnected.
            network.connectBidirectional("PhoneA", "PhoneB")
            awaitUntil { a.engine.liveConnections.value.values.any { it.handshakeComplete } }

            val sent = a.engine.sendPrivateChat(c.identity.getPeerId(), "Delayed check-in") as SendOutcome.Queued
            awaitUntil {
                b.db.messageDao().getById(sent.messageId) != null &&
                    a.db.messageDao().getById(sent.messageId)?.status == DeliveryState.RELAYED
            }

            // Phase 2: Disconnect A and completely shut down B (closing Room DB).
            network.disconnectBidirectional("PhoneA", "PhoneB")
            b.close()

            // Phase 3: Restart B reopening the same Room DB file, then meet C later!
            clock.advanceBy(15 * 60 * 1000L)
            b = createNode("PhoneB", network, clock, dbFile = dbFileB, existingIdentity = bIdentity)
            network.connectBidirectional("PhoneB", "PhoneC")

            awaitUntil { c.db.messageDao().getById(sent.messageId) != null }
            assertEquals("Delayed check-in", parseChatText(c.db.messageDao().getById(sent.messageId)!!))
        } finally {
            a.close()
            b.close()
            c.close()
            dbFileB.delete()
        }
    }

    @Test
    fun t04_triangleLoopDeduplicatesAndRespectsHopLimits() = runBlocking {
        val clock = MutableClock()
        val network = SimulatedMeshNetwork()
        val a = createNode("PhoneA", network, clock)
        val b = createNode("PhoneB", network, clock)
        val c = createNode("PhoneC", network, clock)
        try {
            network.connectBidirectional("PhoneA", "PhoneB")
            network.connectBidirectional("PhoneB", "PhoneC")
            network.connectBidirectional("PhoneC", "PhoneA")
            awaitUntil {
                a.engine.liveConnections.value.values.count { it.handshakeComplete } == 2 &&
                    b.engine.liveConnections.value.values.count { it.handshakeComplete } == 2 &&
                    c.engine.liveConnections.value.values.count { it.handshakeComplete } == 2
            }

            val queued = a.engine.sendBroadcastChat("Water tanker at Gate 2") as SendOutcome.Queued
            awaitUntil {
                b.db.messageDao().getById(queued.messageId) != null &&
                    c.db.messageDao().getById(queued.messageId) != null
            }

            // Trigger additional maintenance ticks and verify zero duplicates stored.
            a.engine.triggerMaintenanceTick()
            b.engine.triggerMaintenanceTick()
            c.engine.triggerMaintenanceTick()

            assertEquals(1, a.db.messageDao().countAll())
            assertEquals(1, b.db.messageDao().countAll())
            assertEquals(1, c.db.messageDao().countAll())
        } finally {
            a.close()
            b.close()
            c.close()
        }
    }

    @Test
    fun t07_forgedAckFromRelayIsRejectedAndDoesNotMarkDelivered() = runBlocking {
        val clock = MutableClock()
        val network = SimulatedMeshNetwork()
        val a = createNode("PhoneA", network, clock)
        val attacker = createNode("RelayAttacker", network, clock)
        val c = createNode("PhoneC", network, clock)
        try {
            a.engine.upsertKnownPeer(
                PeerEntity(
                    peerId = c.identity.getPeerId(),
                    alias = "PhoneC",
                    signingPublicKey = c.identity.getSigningPublicKeyBase64(),
                    encryptionPublicKey = c.identity.getEncryptionPublicKeyBase64(),
                    trustState = TrustState.VERIFIED,
                    lastSeenAt = clock.nowMillis()
                )
            )
            network.connectBidirectional("PhoneA", "RelayAttacker")
            awaitUntil { a.engine.liveConnections.value.values.any { it.handshakeComplete } }

            val queued = a.engine.sendPrivateChat(c.identity.getPeerId(), "Private note") as SendOutcome.Queued
            awaitUntil {
                a.db.messageDao().getById(queued.messageId)?.status == DeliveryState.RELAYED
            }

            // Attacker crafts a signed ACK claiming to be C's receipt for queued.messageId.
            val now = clock.nowMillis()
            val forgedAckBody = """{"receiptId":"forged-1","targetMessageId":"${queued.messageId}","recipientId":"${c.identity.getPeerId()}","receivedAt":$now}"""
            val forgedAck = attacker.identity.signEnvelope(
                MessageEnvelope(
                    id = UUID.randomUUID().toString(),
                    senderId = attacker.identity.getPeerId(),
                    senderSigningKey = attacker.identity.getSigningPublicKeyBase64(),
                    recipientId = a.identity.getPeerId(),
                    kind = MessageKind.ACK,
                    createdAt = now,
                    expiresAt = now + 3_600_000L,
                    priority = RoutingPolicy.PRIORITY_ACK,
                    body = forgedAckBody,
                    encrypted = false,
                    hopsRemaining = 5
                )
            )
            val accepted = a.engine.ingestExternalEnvelope(forgedAck)
            assertTrue(accepted) // Valid ACK envelope addressed to A, but...
            // ...inner receipt verification rejects it because senderId != original recipient C!
            assertNotEquals(
                DeliveryState.DELIVERED,
                a.db.messageDao().getById(queued.messageId)?.status
            )
            assertTrue(a.engine.metrics.value.droppedInvalidCount >= 1)
        } finally {
            a.close()
            attacker.close()
            c.close()
        }
    }

    @Test
    fun t08_sosBroadcastCancellationAndExpiryBehaveHonestly() = runBlocking {
        val clock = MutableClock()
        val network = SimulatedMeshNetwork()
        val a = createNode("PhoneA", network, clock)
        val b = createNode("PhoneB", network, clock)
        try {
            network.connectBidirectional("PhoneA", "PhoneB")
            awaitUntil { a.engine.liveConnections.value.values.any { it.handshakeComplete } }

            val loc = LocationPayload(
                lat = RoutingPolicy.roundCoordinateCoarse(22.5726),
                lon = RoutingPolicy.roundCoordinateCoarse(88.3639),
                accuracyMeters = 35f,
                capturedAt = clock.nowMillis(),
                rounded = true,
                stale = false
            )
            val sos = a.engine.sendSos(
                category = SosCategory.MEDICAL,
                note = "First aid needed",
                location = loc,
                ttlMs = 3_600_000L
            ) as SendOutcome.Queued

            awaitUntil {
                b.db.messageDao().getById(sos.messageId) != null &&
                    a.db.messageDao().getById(sos.messageId)?.status == DeliveryState.RELAYED
            }

            // SOS custody NEVER promotes to DELIVERED (no false rescue acknowledgement).
            val storedSosOnA = a.db.messageDao().getById(sos.messageId)!!
            assertEquals(DeliveryState.RELAYED, storedSosOnA.status)
            val parsedLoc = parseSosBody(b.db.messageDao().getById(sos.messageId)!!)!!.location!!
            assertTrue(parsedLoc.rounded)
            assertEquals(22.57, parsedLoc.lat, 0.0001)

            // Sender issues signed cancellation.
            val cancel = a.engine.cancelSos(sos.messageId) as SendOutcome.Queued
            awaitUntil { b.db.messageDao().getById(cancel.messageId) != null }
            val cancelBody = parseSosBody(b.db.messageDao().getById(cancel.messageId)!!)!!
            assertTrue(cancelBody.cancelled)
            assertEquals(sos.messageId, cancelBody.targetAlertId)

            // Advance past TTL and run maintenance -> transitions to EXPIRED and is not retried.
            clock.advanceBy(4_000_000L)
            a.engine.triggerMaintenanceTick()
            b.engine.triggerMaintenanceTick()
            assertEquals(DeliveryState.EXPIRED, a.db.messageDao().getById(sos.messageId)?.status)
            assertEquals(DeliveryState.EXPIRED, b.db.messageDao().getById(sos.messageId)?.status)
        } finally {
            a.close()
            b.close()
        }
    }
}
