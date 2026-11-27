package org.disasternet.app.mesh

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.disasternet.app.data.local.MessageEntity
import org.disasternet.app.data.local.MeshPersistenceStore
import org.disasternet.app.data.local.PeerEntity
import org.disasternet.app.data.local.ReceiptEntity
import org.disasternet.app.domain.model.AckBody
import org.disasternet.app.domain.model.ChatBody
import org.disasternet.app.domain.model.CheckInBody
import org.disasternet.app.domain.model.Clock
import org.disasternet.app.domain.model.DeliveryState
import org.disasternet.app.domain.model.LivePeerConnection
import org.disasternet.app.domain.model.LocationPayload
import org.disasternet.app.domain.model.MeshMetrics
import org.disasternet.app.domain.model.MessageEnvelope
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.domain.model.ResourceBody
import org.disasternet.app.domain.model.ResourceCategory
import org.disasternet.app.domain.model.SosBody
import org.disasternet.app.domain.model.SosCategory
import org.disasternet.app.domain.model.SystemClock
import org.disasternet.app.domain.model.TrustState
import org.disasternet.app.domain.model.WireCodec
import org.disasternet.app.domain.model.WireFrame
import org.disasternet.app.domain.routing.OriginRateLimiter
import org.disasternet.app.domain.routing.PendingTransmission
import org.disasternet.app.domain.routing.RoutingPolicy
import org.disasternet.app.security.IdentityManager
import org.disasternet.app.transport.MeshTransport
import org.disasternet.app.transport.TransportEvent
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID

sealed class SendOutcome {
    data class Queued(val messageId: String) : SendOutcome()
    data class Rejected(val reason: String) : SendOutcome()
}

private sealed class ActorCommand {
    data object InitAndRestore : ActorCommand()
    data class TransportEvt(val event: TransportEvent) : ActorCommand()
    data object MaintenanceTick : ActorCommand()
    data object FlushAll : ActorCommand()
    data class EnqueueAndSend(
        val action: suspend () -> SendOutcome,
        val deferred: CompletableDeferred<SendOutcome>
    ) : ActorCommand()
    data class RunMutation(
        val action: suspend () -> Unit,
        val deferred: CompletableDeferred<Unit>
    ) : ActorCommand()
    data class IngestExternalEnvelope(
        val envelope: MessageEnvelope,
        val deferred: CompletableDeferred<Boolean>
    ) : ActorCommand()
}

/**
 * Single serialized coroutine actor managing all mesh routing, deduplication, custody receipts,
 * end-to-end delivery ACKs, backoff retries, and expiry.
 */
class MeshEngine(
    private val identity: IdentityManager,
    private val persistence: MeshPersistenceStore,
    private val transport: MeshTransport,
    private val aliasProvider: () -> String,
    private val isRelayEnabled: () -> Boolean,
    private val scope: CoroutineScope,
    private val clock: Clock = SystemClock,
    private val enablePeriodicTicker: Boolean = true
) {
    private val actorChannel = Channel<ActorCommand>(capacity = 512)
    private val rateLimiter = OriginRateLimiter(clock)

    private val endpointToPeer = mutableMapOf<String, String>()
    private val peerToEndpoint = mutableMapOf<String, String>()
    private val seenCache = LinkedHashMap<String, Int>(256, 0.75f, true)

    private val _liveConnections = MutableStateFlow<Map<String, LivePeerConnection>>(emptyMap())
    val liveConnections: StateFlow<Map<String, LivePeerConnection>> = _liveConnections.asStateFlow()

    private val _metrics = MutableStateFlow(MeshMetrics())
    val metrics: StateFlow<MeshMetrics> = _metrics.asStateFlow()

    private var actorJob: Job? = null
    private var transportJob: Job? = null
    private var tickerJob: Job? = null

    fun start() {
        if (actorJob != null) return
        actorJob = scope.launch {
            for (cmd in actorChannel) {
                when (cmd) {
                    is ActorCommand.InitAndRestore -> handleInitAndRestore()
                    is ActorCommand.TransportEvt -> handleTransportEvent(cmd.event)
                    is ActorCommand.MaintenanceTick -> handleMaintenanceTick()
                    is ActorCommand.FlushAll -> handleFlushAll()
                    is ActorCommand.EnqueueAndSend -> {
                        val res = runCatching { cmd.action() }
                            .getOrElse { SendOutcome.Rejected(it.message ?: "Send error") }
                        cmd.deferred.complete(res)
                    }
                    is ActorCommand.RunMutation -> {
                        runCatching { cmd.action() }
                        cmd.deferred.complete(Unit)
                    }
                    is ActorCommand.IngestExternalEnvelope -> {
                        val accepted = runCatching {
                            ingestEnvelopeInternal(
                                envelope = cmd.envelope,
                                incomingEndpointId = null,
                                incomingPeerId = null,
                                sendCustodyAck = false
                            )
                        }.getOrDefault(false)
                        cmd.deferred.complete(accepted)
                    }
                }
            }
        }

        // Subscribe eagerly before start() returns so early transport events are never missed.
        transportJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            transport.events.collect { event ->
                actorChannel.trySend(ActorCommand.TransportEvt(event))
            }
        }

        actorChannel.trySend(ActorCommand.InitAndRestore)

        if (enablePeriodicTicker) {
            tickerJob = scope.launch {
                while (isActive) {
                    delay(5_000L)
                    actorChannel.trySend(ActorCommand.MaintenanceTick)
                }
            }
        }
    }

    fun shutdown() {
        tickerJob?.cancel()
        transportJob?.cancel()
        actorJob?.cancel()
        tickerJob = null
        transportJob = null
        actorJob = null
    }

    suspend fun triggerMaintenanceTick() {
        val deferred = CompletableDeferred<Unit>()
        actorChannel.send(ActorCommand.RunMutation({ handleMaintenanceTick() }, deferred))
        deferred.await()
    }

    suspend fun sendPrivateChat(
        recipientPeerId: String,
        text: String,
        ttlMs: Long = 24L * 60L * 60L * 1000L
    ): SendOutcome {
        val cleanText = text.trim()
        if (cleanText.isEmpty() || cleanText.length > ProtocolConstants.MAX_TEXT_LENGTH) {
            return SendOutcome.Rejected("Message text must be 1..${ProtocolConstants.MAX_TEXT_LENGTH} characters.")
        }
        val deferred = CompletableDeferred<SendOutcome>()
        actorChannel.send(
            ActorCommand.EnqueueAndSend(
                action = {
                    val peer = persistence.peerDao.getById(recipientPeerId)
                        ?: return@EnqueueAndSend SendOutcome.Rejected("Unknown peer; pair or verify contact first.")
                    if (peer.trustState == TrustState.BLOCKED) {
                        return@EnqueueAndSend SendOutcome.Rejected("Cannot message a blocked peer.")
                    }
                    if (peer.encryptionPublicKey.isBlank()) {
                        return@EnqueueAndSend SendOutcome.Rejected("Peer encryption public key missing.")
                    }
                    val now = clock.nowMillis()
                    val msgId = UUID.randomUUID().toString()
                    val plainJson = WireCodec.json.encodeToString(ChatBody.serializer(), ChatBody(cleanText))
                    val context = IdentityManager.associatedContext(identity.getPeerId(), recipientPeerId, msgId)
                    val encryptedBody = identity.encryptForPeer(
                        recipientEncryptionKeyBase64 = peer.encryptionPublicKey,
                        plaintext = plainJson.toByteArray(StandardCharsets.UTF_8),
                        associatedContext = context
                    )
                    createAndQueueLocalMessage(
                        id = msgId,
                        recipientId = recipientPeerId,
                        kind = MessageKind.CHAT,
                        body = encryptedBody,
                        decryptedBody = cleanText,
                        encrypted = true,
                        ttlMs = ttlMs,
                        now = now
                    )
                },
                deferred = deferred
            )
        )
        return deferred.await()
    }

    suspend fun sendBroadcastChat(
        text: String,
        ttlMs: Long = 12L * 60L * 60L * 1000L
    ): SendOutcome {
        val cleanText = text.trim()
        if (cleanText.isEmpty() || cleanText.length > ProtocolConstants.MAX_TEXT_LENGTH) {
            return SendOutcome.Rejected("Message text must be 1..${ProtocolConstants.MAX_TEXT_LENGTH} characters.")
        }
        val deferred = CompletableDeferred<SendOutcome>()
        actorChannel.send(
            ActorCommand.EnqueueAndSend(
                action = {
                    val now = clock.nowMillis()
                    val plainJson = WireCodec.json.encodeToString(ChatBody.serializer(), ChatBody(cleanText))
                    createAndQueueLocalMessage(
                        id = UUID.randomUUID().toString(),
                        recipientId = ProtocolConstants.BROADCAST_RECIPIENT,
                        kind = MessageKind.CHAT,
                        body = plainJson,
                        decryptedBody = cleanText,
                        encrypted = false,
                        ttlMs = ttlMs,
                        now = now
                    )
                },
                deferred = deferred
            )
        )
        return deferred.await()
    }

    suspend fun sendSos(
        category: SosCategory,
        note: String,
        location: LocationPayload?,
        ttlMs: Long = 6L * 60L * 60L * 1000L
    ): SendOutcome {
        val deferred = CompletableDeferred<SendOutcome>()
        actorChannel.send(
            ActorCommand.EnqueueAndSend(
                action = {
                    val now = clock.nowMillis()
                    val sosBody = SosBody(
                        category = category,
                        note = note.trim().take(1000),
                        location = location,
                        cancelled = false,
                        targetAlertId = null,
                        unverifiedNotice = true
                    )
                    val encoded = WireCodec.json.encodeToString(SosBody.serializer(), sosBody)
                    createAndQueueLocalMessage(
                        id = UUID.randomUUID().toString(),
                        recipientId = ProtocolConstants.BROADCAST_RECIPIENT,
                        kind = MessageKind.SOS,
                        body = encoded,
                        decryptedBody = encoded,
                        encrypted = false,
                        ttlMs = ttlMs.coerceIn(5 * 60 * 1000L, ProtocolConstants.MAX_TTL_MS),
                        now = now
                    )
                },
                deferred = deferred
            )
        )
        return deferred.await()
    }

    suspend fun cancelSos(originalAlertId: String): SendOutcome {
        val deferred = CompletableDeferred<SendOutcome>()
        actorChannel.send(
            ActorCommand.EnqueueAndSend(
                action = {
                    val original = persistence.messageDao.getById(originalAlertId)
                        ?: return@EnqueueAndSend SendOutcome.Rejected("Original SOS alert not found.")
                    if (original.senderId != identity.getPeerId()) {
                        return@EnqueueAndSend SendOutcome.Rejected("Only the original sender can cancel this SOS.")
                    }
                    val now = clock.nowMillis()
                    val cancelBody = SosBody(
                        category = SosCategory.OTHER,
                        note = "Cancelled by sender",
                        location = null,
                        cancelled = true,
                        targetAlertId = originalAlertId,
                        unverifiedNotice = true
                    )
                    val encoded = WireCodec.json.encodeToString(SosBody.serializer(), cancelBody)
                    createAndQueueLocalMessage(
                        id = UUID.randomUUID().toString(),
                        recipientId = ProtocolConstants.BROADCAST_RECIPIENT,
                        kind = MessageKind.SOS,
                        body = encoded,
                        decryptedBody = encoded,
                        encrypted = false,
                        ttlMs = 6L * 60L * 60L * 1000L,
                        now = now
                    )
                },
                deferred = deferred
            )
        )
        return deferred.await()
    }

    suspend fun sendSafeCheckIn(
        note: String,
        location: LocationPayload?,
        recipientPeerIds: List<String>
    ): List<SendOutcome> {
        if (recipientPeerIds.isEmpty()) {
            return listOf(SendOutcome.Rejected("No verified trusted contacts selected."))
        }
        val outcomes = mutableListOf<SendOutcome>()
        for (peerId in recipientPeerIds.distinct()) {
            val deferred = CompletableDeferred<SendOutcome>()
            actorChannel.send(
                ActorCommand.EnqueueAndSend(
                    action = {
                        val peer = persistence.peerDao.getById(peerId)
                            ?: return@EnqueueAndSend SendOutcome.Rejected("Trusted contact not found.")
                        if (peer.trustState != TrustState.VERIFIED) {
                            return@EnqueueAndSend SendOutcome.Rejected("Contact ${peer.alias} is not verified.")
                        }
                        val now = clock.nowMillis()
                        val msgId = UUID.randomUUID().toString()
                        val checkInBody = CheckInBody(
                            safe = true,
                            note = note.trim().take(500).ifEmpty { "I am safe." },
                            location = location
                        )
                        val plainJson = WireCodec.json.encodeToString(CheckInBody.serializer(), checkInBody)
                        val ctx = IdentityManager.associatedContext(identity.getPeerId(), peerId, msgId)
                        val encrypted = identity.encryptForPeer(
                            recipientEncryptionKeyBase64 = peer.encryptionPublicKey,
                            plaintext = plainJson.toByteArray(StandardCharsets.UTF_8),
                            associatedContext = ctx
                        )
                        createAndQueueLocalMessage(
                            id = msgId,
                            recipientId = peerId,
                            kind = MessageKind.CHECKIN,
                            body = encrypted,
                            decryptedBody = plainJson,
                            encrypted = true,
                            ttlMs = 24L * 60L * 60L * 1000L,
                            now = now
                        )
                    },
                    deferred = deferred
                )
            )
            outcomes += deferred.await()
        }
        return outcomes
    }

    suspend fun postResource(
        category: ResourceCategory,
        title: String,
        details: String,
        capacity: String,
        location: LocationPayload?,
        updateId: String? = null,
        ttlMs: Long = 24L * 60L * 60L * 1000L
    ): SendOutcome {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return SendOutcome.Rejected("Resource title is required.")
        }
        val deferred = CompletableDeferred<SendOutcome>()
        actorChannel.send(
            ActorCommand.EnqueueAndSend(
                action = {
                    val now = clock.nowMillis()
                    val body = ResourceBody(
                        category = category,
                        title = cleanTitle.take(120),
                        details = details.trim().take(600),
                        capacity = capacity.trim().take(80),
                        location = location,
                        updateId = updateId,
                        authorityVerified = false
                    )
                    val encoded = WireCodec.json.encodeToString(ResourceBody.serializer(), body)
                    createAndQueueLocalMessage(
                        id = UUID.randomUUID().toString(),
                        recipientId = ProtocolConstants.BROADCAST_RECIPIENT,
                        kind = MessageKind.RESOURCE,
                        body = encoded,
                        decryptedBody = encoded,
                        encrypted = false,
                        ttlMs = ttlMs,
                        now = now
                    )
                },
                deferred = deferred
            )
        )
        return deferred.await()
    }

    suspend fun verifyPeer(peerId: String) {
        val deferred = CompletableDeferred<Unit>()
        actorChannel.send(
            ActorCommand.RunMutation({
                persistence.peerDao.updateTrustState(peerId, TrustState.VERIFIED)
            }, deferred)
        )
        deferred.await()
    }

    suspend fun toggleTrustedContact(peerId: String, trusted: Boolean) {
        val deferred = CompletableDeferred<Unit>()
        actorChannel.send(
            ActorCommand.RunMutation({
                persistence.peerDao.updateTrustedContact(peerId, trusted)
            }, deferred)
        )
        deferred.await()
    }

    suspend fun setPeerBlocked(peerId: String, blocked: Boolean) {
        val deferred = CompletableDeferred<Unit>()
        actorChannel.send(
            ActorCommand.RunMutation({
                val next = if (blocked) TrustState.BLOCKED else TrustState.PAIRED_UNVERIFIED
                persistence.peerDao.updateTrustState(peerId, next)
                persistence.peerDao.updateMuted(peerId, blocked)
                if (blocked) {
                    peerToEndpoint[peerId]?.let { ep ->
                        transport.disconnectEndpoint(ep)
                        endpointToPeer.remove(ep)
                        peerToEndpoint.remove(peerId)
                        refreshLiveConnections()
                    }
                }
            }, deferred)
        )
        deferred.await()
    }

    suspend fun upsertKnownPeer(peer: PeerEntity) {
        val deferred = CompletableDeferred<Unit>()
        actorChannel.send(
            ActorCommand.RunMutation({
                persistence.peerDao.upsert(peer)
            }, deferred)
        )
        deferred.await()
    }

    suspend fun importPeerVerificationUri(uriString: String): Result<PeerEntity> {
        return runCatching {
            val uri = URI(uriString.trim())
            require(uri.scheme == "disasternet" && uri.host == "peer") {
                "Invalid DisasterNet verification URI"
            }
            val params = (uri.rawQuery ?: "").split("&").mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else URLDecoder.decode(part.substring(0, idx), StandardCharsets.UTF_8.name()) to
                    URLDecoder.decode(part.substring(idx + 1), StandardCharsets.UTF_8.name())
            }.toMap()
            val peerId = params["p"]?.takeIf { it.isNotBlank() } ?: error("Missing peerId")
            val alias = params["a"]?.takeIf { it.isNotBlank() } ?: "Verified Peer"
            val sigKey = params["s"]?.takeIf { it.isNotBlank() } ?: error("Missing signing key")
            val encKey = params["e"]?.takeIf { it.isNotBlank() } ?: error("Missing encryption key")
            val derived = IdentityManager.derivePeerId(java.util.Base64.getDecoder().decode(sigKey))
            require(derived == peerId) { "Peer ID does not match signing key fingerprint" }
            val entity = PeerEntity(
                peerId = peerId,
                alias = alias.take(ProtocolConstants.MAX_ALIAS_LENGTH),
                signingPublicKey = sigKey,
                encryptionPublicKey = encKey,
                trustState = TrustState.VERIFIED,
                lastSeenAt = clock.nowMillis(),
                isTrustedContact = true
            )
            upsertKnownPeer(entity)
            entity
        }
    }

    suspend fun pruneExpiredData() {
        val deferred = CompletableDeferred<Unit>()
        actorChannel.send(
            ActorCommand.RunMutation({
                val now = clock.nowMillis()
                persistence.expireOverdue(now)
                persistence.messageDao.deleteExpired(now)
            }, deferred)
        )
        deferred.await()
    }

    suspend fun wipeMessagesAndQueue() {
        val deferred = CompletableDeferred<Unit>()
        actorChannel.send(
            ActorCommand.RunMutation({
                seenCache.clear()
                rateLimiter.clear()
                persistence.wipeMessagesAndQueue()
                _metrics.value = MeshMetrics()
            }, deferred)
        )
        deferred.await()
    }

    suspend fun ingestExternalEnvelope(envelope: MessageEnvelope): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        actorChannel.send(ActorCommand.IngestExternalEnvelope(envelope, deferred))
        return deferred.await()
    }

    fun requestFlush() {
        actorChannel.trySend(ActorCommand.FlushAll)
    }

    private suspend fun handleInitAndRestore() {
        val now = clock.nowMillis()
        val expired = persistence.expireOverdue(now)
        if (expired > 0) {
            updateMetrics { copy(expiredCount = expiredCount + expired) }
        }
        val activeSeen = persistence.seenMessageDao.getActiveIds(now)
        for (id in activeSeen) {
            persistence.seenMessageDao.get(id)?.let { seen ->
                seenCache[id] = seen.bestObservedHopBudget
            }
        }
    }

    private suspend fun handleMaintenanceTick() {
        val now = clock.nowMillis()
        val expired = persistence.expireOverdue(now)
        if (expired > 0) {
            updateMetrics { copy(expiredCount = expiredCount + expired) }
        }
        handleFlushAll()
    }

    private suspend fun handleTransportEvent(event: TransportEvent) {
        when (event) {
            is TransportEvent.EndpointConnected -> {
                _liveConnections.value = _liveConnections.value + (
                    event.endpointId to LivePeerConnection(
                        endpointId = event.endpointId,
                        peerId = null,
                        alias = event.endpointName,
                        connectedAt = clock.nowMillis(),
                        handshakeComplete = false
                    )
                )
                val handshake = identity.signHandshake(
                    protocolVersion = ProtocolConstants.PROTOCOL_VERSION,
                    alias = aliasProvider().take(ProtocolConstants.MAX_ALIAS_LENGTH).ifBlank { "Node" },
                    timestamp = clock.nowMillis()
                )
                WireCodec.encodeFrame(handshake).onSuccess { bytes ->
                    transport.sendBytes(event.endpointId, bytes)
                }
            }
            is TransportEvent.EndpointDisconnected -> {
                val peerId = endpointToPeer.remove(event.endpointId)
                if (peerId != null && peerToEndpoint[peerId] == event.endpointId) {
                    peerToEndpoint.remove(peerId)
                }
                refreshLiveConnections()
            }
            is TransportEvent.BytesReceived -> handleRawFrame(event.endpointId, event.bytes)
            is TransportEvent.Error -> Unit
        }
    }

    private suspend fun handleRawFrame(endpointId: String, bytes: ByteArray) {
        val frame = WireCodec.decodeFrame(bytes).getOrElse {
            updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
            return
        }
        val now = clock.nowMillis()
        when (frame) {
            is WireFrame.Handshake -> handleHandshake(endpointId, frame, now)
            is WireFrame.Inventory -> handleInventory(endpointId, frame)
            is WireFrame.CustodyAck -> handleCustodyAck(endpointId, frame, now)
            is WireFrame.Data -> {
                val incomingPeerId = endpointToPeer[endpointId]
                if (incomingPeerId == null) {
                    updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
                    return
                }
                ingestEnvelopeInternal(
                    envelope = frame.envelope,
                    incomingEndpointId = endpointId,
                    incomingPeerId = incomingPeerId,
                    sendCustodyAck = true
                )
            }
        }
    }

    private suspend fun handleHandshake(
        endpointId: String,
        handshake: WireFrame.Handshake,
        now: Long
    ) {
        if (!IdentityManager.verifyHandshake(handshake)) {
            updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
            transport.disconnectEndpoint(endpointId)
            return
        }
        if (handshake.peerId == identity.getPeerId()) {
            transport.disconnectEndpoint(endpointId)
            return
        }
        val existing = persistence.peerDao.getById(handshake.peerId)
        if (existing?.trustState == TrustState.BLOCKED) {
            transport.disconnectEndpoint(endpointId)
            return
        }

        val updatedPeer = PeerEntity(
            peerId = handshake.peerId,
            alias = handshake.alias,
            signingPublicKey = handshake.signingPublicKey,
            encryptionPublicKey = handshake.encryptionPublicKey,
            trustState = existing?.trustState ?: TrustState.PAIRED_UNVERIFIED,
            lastSeenAt = now,
            relayCount = existing?.relayCount ?: 0,
            observedHops = existing?.observedHops ?: 1,
            isTrustedContact = existing?.isTrustedContact ?: false,
            isMuted = existing?.isMuted ?: false
        )
        persistence.peerDao.upsert(updatedPeer)
        endpointToPeer[endpointId] = handshake.peerId
        peerToEndpoint[handshake.peerId] = endpointId
        refreshLiveConnections()

        val knownIds = persistence.messageDao.getKnownActiveIds(now, ProtocolConstants.MAX_INVENTORY_IDS)
        WireCodec.encodeFrame(WireFrame.Inventory(identity.getPeerId(), knownIds)).onSuccess { bytes ->
            transport.sendBytes(endpointId, bytes)
        }

        enqueueEligibleMessagesForPeer(handshake.peerId, now)
        flushPeerInternal(handshake.peerId, now)
    }

    private suspend fun handleInventory(endpointId: String, inventory: WireFrame.Inventory) {
        val peerId = endpointToPeer[endpointId] ?: return
        if (inventory.peerId != peerId) {
            updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
            return
        }
        for (msgId in inventory.knownMessageIds.take(ProtocolConstants.MAX_INVENTORY_IDS)) {
            persistence.forwardStateDao.markConfirmed(msgId, peerId)
        }
    }

    private suspend fun handleCustodyAck(
        endpointId: String,
        ack: WireFrame.CustodyAck,
        now: Long
    ) {
        val peerId = endpointToPeer[endpointId] ?: return
        if (ack.custodianPeerId != peerId || !IdentityManager.verifyCustodyAck(ack)) {
            updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
            return
        }
        val before = persistence.messageDao.getById(ack.messageId)
        persistence.recordCustodyAckAtomically(ack.messageId, peerId, now)
        if (before != null && before.isLocal &&
            (before.status == DeliveryState.QUEUED || before.status == DeliveryState.SENDING)
        ) {
            updateMetrics { copy(relayedCount = relayedCount + 1) }
        }
    }

    private suspend fun ingestEnvelopeInternal(
        envelope: MessageEnvelope,
        incomingEndpointId: String?,
        incomingPeerId: String?,
        sendCustodyAck: Boolean
    ): Boolean {
        val now = clock.nowMillis()
        val structCheck = WireCodec.validateEnvelopeStructure(envelope, now)
        if (structCheck.isFailure) {
            val msg = structCheck.exceptionOrNull()?.message ?: ""
            if (msg.contains("expired", ignoreCase = true)) {
                updateMetrics { copy(expiredCount = expiredCount + 1) }
            } else {
                updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
            }
            return false
        }

        val senderPeer = persistence.peerDao.getById(envelope.senderId)
        if (senderPeer?.trustState == TrustState.BLOCKED || senderPeer?.isMuted == true) {
            updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
            return false
        }

        if (!IdentityManager.verifyEnvelope(envelope)) {
            updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
            return false
        }

        if (!rateLimiter.allow(envelope.senderId, envelope.kind)) {
            updateMetrics { copy(rateLimitedCount = rateLimitedCount + 1) }
            return false
        }

        val myPeerId = identity.getPeerId()
        val cachedBestBudget = seenCache[envelope.id]
        if (cachedBestBudget != null && cachedBestBudget >= envelope.hopsRemaining) {
            if (sendCustodyAck && incomingEndpointId != null) {
                sendSignedCustodyAck(incomingEndpointId, envelope.id, now)
            }
            updateMetrics { copy(duplicateSuppressedCount = duplicateSuppressedCount + 1) }
            return false
        }

        var decryptedText: String? = null
        if (envelope.recipientId == myPeerId && envelope.encrypted) {
            val ctx = IdentityManager.associatedContext(envelope.senderId, envelope.recipientId, envelope.id)
            val plain = identity.decryptFromPeer(envelope.body, ctx)
            if (plain == null) {
                updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
                return false
            }
            decryptedText = String(plain, StandardCharsets.UTF_8)
        } else if (!envelope.encrypted) {
            decryptedText = envelope.body
        }

        val entity = MessageEntity(
            id = envelope.id,
            senderId = envelope.senderId,
            senderSigningKey = envelope.senderSigningKey,
            recipientId = envelope.recipientId,
            kind = envelope.kind,
            createdAt = envelope.createdAt,
            expiresAt = envelope.expiresAt,
            priority = envelope.priority,
            body = envelope.body,
            decryptedBody = decryptedText,
            encrypted = envelope.encrypted,
            signature = envelope.signature,
            hopBudget = envelope.hopsRemaining,
            observedHops = (ProtocolConstants.DEFAULT_HOP_BUDGET - envelope.hopsRemaining).coerceAtLeast(1),
            status = if (envelope.recipientId == myPeerId) DeliveryState.DELIVERED else DeliveryState.QUEUED,
            isLocal = false,
            receivedAt = now,
            custodyCount = if (incomingPeerId != null) 1 else 0,
            lastRelayPeerId = incomingPeerId,
            deliveredAt = if (envelope.recipientId == myPeerId) now else null
        )

        val outcome = persistence.saveIncomingMessageAtomically(entity, incomingPeerId, now)
        seenCache[envelope.id] = maxOf(cachedBestBudget ?: -1, envelope.hopsRemaining)

        if (incomingPeerId != null) {
            persistence.peerDao.incrementRelayCount(incomingPeerId, now)
        }

        if (sendCustodyAck && incomingEndpointId != null) {
            sendSignedCustodyAck(incomingEndpointId, envelope.id, now)
        }

        if (!outcome.newlySaved && !outcome.upgradedBetterHop) {
            updateMetrics { copy(duplicateSuppressedCount = duplicateSuppressedCount + 1) }
            return false
        }

        if (outcome.newlySaved && envelope.recipientId == myPeerId) {
            handleAddressedToMe(envelope, decryptedText, now)
        }

        if (envelope.recipientId != myPeerId && envelope.hopsRemaining > 0 && isRelayEnabled()) {
            val targetPeers = peerToEndpoint.keys.filter { it != incomingPeerId && it != envelope.senderId }
            if (targetPeers.isNotEmpty()) {
                persistence.enqueueForPeersAtomically(envelope.id, targetPeers, envelope.hopsRemaining)
                for (peerId in targetPeers) {
                    flushPeerInternal(peerId, now)
                }
            }
        }
        return outcome.newlySaved || outcome.upgradedBetterHop
    }

    private suspend fun handleAddressedToMe(
        envelope: MessageEnvelope,
        decryptedBody: String?,
        now: Long
    ) {
        val myPeerId = identity.getPeerId()
        if (envelope.kind == MessageKind.ACK) {
            val ackJson = decryptedBody ?: envelope.body
            val ackBody = runCatching {
                WireCodec.json.decodeFromString(AckBody.serializer(), ackJson)
            }.getOrNull()
            if (ackBody == null) {
                updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
                return
            }
            val target = persistence.messageDao.getById(ackBody.targetMessageId)
            val isAuthenticAck = target != null &&
                target.isLocal &&
                target.recipientId != ProtocolConstants.BROADCAST_RECIPIENT &&
                target.recipientId == envelope.senderId &&
                ackBody.recipientId == envelope.senderId

            if (!isAuthenticAck) {
                updateMetrics { copy(droppedInvalidCount = droppedInvalidCount + 1) }
                return
            }
            val alreadyDelivered = target!!.status == DeliveryState.DELIVERED
            persistence.recordDeliveryReceiptAtomically(
                ReceiptEntity(
                    receiptId = ackBody.receiptId,
                    targetMessageId = ackBody.targetMessageId,
                    recipientId = ackBody.recipientId,
                    signature = envelope.signature,
                    timestamp = now,
                    verified = true
                )
            )
            if (!alreadyDelivered) {
                val latency = (now - target.createdAt).coerceAtLeast(0L)
                updateMetrics {
                    copy(
                        deliveredCount = deliveredCount + 1,
                        deliveryLatenciesMs = deliveryLatenciesMs + latency
                    )
                }
            }
            return
        }

        // Direct private CHAT or CHECKIN addressed to us -> generate authenticated end-to-end ACK.
        val ackId = UUID.randomUUID().toString()
        val ackBody = AckBody(
            receiptId = UUID.randomUUID().toString(),
            targetMessageId = envelope.id,
            recipientId = myPeerId,
            receivedAt = now
        )
        val encodedAck = WireCodec.json.encodeToString(AckBody.serializer(), ackBody)
        createAndQueueLocalMessage(
            id = ackId,
            recipientId = envelope.senderId,
            kind = MessageKind.ACK,
            body = encodedAck,
            decryptedBody = encodedAck,
            encrypted = false,
            ttlMs = 24L * 60L * 60L * 1000L,
            now = now
        )
    }

    private suspend fun createAndQueueLocalMessage(
        id: String,
        recipientId: String,
        kind: MessageKind,
        body: String,
        decryptedBody: String?,
        encrypted: Boolean,
        ttlMs: Long,
        now: Long
    ): SendOutcome {
        val priority = RoutingPolicy.priorityFor(kind)
        val unsigned = MessageEnvelope(
            version = ProtocolConstants.PROTOCOL_VERSION,
            id = id,
            senderId = identity.getPeerId(),
            senderSigningKey = identity.getSigningPublicKeyBase64(),
            recipientId = recipientId,
            kind = kind,
            createdAt = now,
            expiresAt = now + ttlMs,
            priority = priority,
            body = body,
            encrypted = encrypted,
            signature = "",
            hopsRemaining = ProtocolConstants.DEFAULT_HOP_BUDGET
        )
        val signed = identity.signEnvelope(unsigned)
        val entity = MessageEntity(
            id = signed.id,
            senderId = signed.senderId,
            senderSigningKey = signed.senderSigningKey,
            recipientId = signed.recipientId,
            kind = signed.kind,
            createdAt = signed.createdAt,
            expiresAt = signed.expiresAt,
            priority = signed.priority,
            body = signed.body,
            decryptedBody = decryptedBody,
            encrypted = signed.encrypted,
            signature = signed.signature,
            hopBudget = ProtocolConstants.DEFAULT_HOP_BUDGET,
            observedHops = 0,
            status = DeliveryState.QUEUED,
            isLocal = true,
            receivedAt = now
        )
        persistence.saveLocalMessageAtomically(entity, now)
        seenCache[signed.id] = ProtocolConstants.DEFAULT_HOP_BUDGET
        if (kind != MessageKind.ACK) {
            updateMetrics { copy(sentCount = sentCount + 1) }
        }

        val targetPeers = peerToEndpoint.keys.toList()
        if (targetPeers.isNotEmpty()) {
            persistence.enqueueForPeersAtomically(signed.id, targetPeers, ProtocolConstants.DEFAULT_HOP_BUDGET)
            for (peerId in targetPeers) {
                flushPeerInternal(peerId, now)
            }
        }
        return SendOutcome.Queued(signed.id)
    }

    private suspend fun handleFlushAll() {
        val now = clock.nowMillis()
        for (peerId in peerToEndpoint.keys.toList()) {
            enqueueEligibleMessagesForPeer(peerId, now)
            flushPeerInternal(peerId, now)
        }
    }

    private suspend fun enqueueEligibleMessagesForPeer(peerId: String, now: Long) {
        val eligible = persistence.messageDao.getEligibleForForwarding(now)
        val myPeerId = identity.getPeerId()
        val candidateIds = eligible.filter { msg ->
            msg.senderId != peerId &&
                msg.hopBudget > 0 &&
                (msg.isLocal || isRelayEnabled()) &&
                msg.recipientId != myPeerId
        }
        for (msg in candidateIds) {
            persistence.enqueueForPeersAtomically(msg.id, listOf(peerId), msg.hopBudget)
        }
    }

    private suspend fun flushPeerInternal(peerId: String, now: Long) {
        val endpointId = peerToEndpoint[peerId] ?: return
        val dueStates = persistence.forwardStateDao.getDueForPeer(peerId, now)
        if (dueStates.isEmpty()) return

        val pendingMap = mutableMapOf<String, MessageEntity>()
        val candidates = mutableListOf<PendingTransmission>()
        for (state in dueStates) {
            val msg = persistence.messageDao.getById(state.messageId) ?: continue
            if (msg.expiresAt <= now || msg.hopBudget <= 0 || msg.senderId == peerId) continue
            if (!msg.isLocal && !isRelayEnabled()) continue
            pendingMap[msg.id] = msg
            candidates += PendingTransmission(
                messageId = msg.id,
                priority = msg.priority,
                createdAt = msg.createdAt,
                expiresAt = msg.expiresAt,
                hopBudget = msg.hopBudget,
                nextRetryAt = state.nextRetryAt,
                attemptCount = state.attemptCount
            )
        }

        val batch = RoutingPolicy.scheduleOutgoingBatch(candidates, batchSize = 10)
        for (tx in batch) {
            val msg = pendingMap[tx.messageId] ?: continue
            val transmitEnvelope = MessageEnvelope(
                version = ProtocolConstants.PROTOCOL_VERSION,
                id = msg.id,
                senderId = msg.senderId,
                senderSigningKey = msg.senderSigningKey,
                recipientId = msg.recipientId,
                kind = msg.kind,
                createdAt = msg.createdAt,
                expiresAt = msg.expiresAt,
                priority = msg.priority,
                body = msg.body,
                encrypted = msg.encrypted,
                signature = msg.signature,
                hopsRemaining = (msg.hopBudget - 1).coerceAtLeast(0)
            )
            val bytes = WireCodec.encodeFrame(WireFrame.Data(transmitEnvelope)).getOrNull() ?: continue
            val sent = transport.sendBytes(endpointId, bytes)
            val backoff = RoutingPolicy.nextRetryDelayMs(
                attempt = tx.attemptCount,
                jitterSeedMs = now xor peerId.hashCode().toLong()
            )
            persistence.forwardStateDao.recordAttempt(
                messageId = msg.id,
                peerId = peerId,
                attemptAt = now,
                nextRetryAt = now + backoff,
                sentHopBudget = msg.hopBudget
            )
            if (sent && msg.status == DeliveryState.QUEUED) {
                persistence.messageDao.updateStatusIfIn(
                    id = msg.id,
                    newStatus = DeliveryState.SENDING,
                    allowedPrevious = listOf(DeliveryState.QUEUED)
                )
            }
        }
    }

    private suspend fun sendSignedCustodyAck(endpointId: String, messageId: String, now: Long) {
        val ack = identity.signCustodyAck(messageId, now)
        WireCodec.encodeFrame(ack).onSuccess { bytes ->
            if (transport.sendBytes(endpointId, bytes)) {
                updateMetrics { copy(custodyAcksSent = custodyAcksSent + 1) }
            }
        }
    }

    private fun refreshLiveConnections() {
        val connected = transport.connectedEndpoints.value
        val result = mutableMapOf<String, LivePeerConnection>()
        for ((epId, name) in connected) {
            val peerId = endpointToPeer[epId]
            result[epId] = LivePeerConnection(
                endpointId = epId,
                peerId = peerId,
                alias = name,
                connectedAt = _liveConnections.value[epId]?.connectedAt ?: clock.nowMillis(),
                handshakeComplete = peerId != null
            )
        }
        _liveConnections.value = result
    }

    private inline fun updateMetrics(block: MeshMetrics.() -> MeshMetrics) {
        _metrics.value = _metrics.value.block()
    }
}
