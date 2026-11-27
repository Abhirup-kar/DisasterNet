package org.disasternet.app

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.disasternet.app.domain.model.Clock
import org.disasternet.app.domain.model.DiscoveredEndpoint
import org.disasternet.app.domain.model.DutyCycleMode
import org.disasternet.app.domain.model.PendingPairingRequest
import org.disasternet.app.domain.model.RadioState
import org.disasternet.app.transport.MeshTransport
import org.disasternet.app.transport.TransportEvent
import java.util.concurrent.CopyOnWriteArrayList

class MutableClock(private var nowMs: Long = 1_795_755_600_000L) : Clock {
    override fun nowMillis(): Long = nowMs
    fun advanceBy(deltaMs: Long) {
        nowMs += deltaMs
    }
    fun set(timeMs: Long) {
        nowMs = timeMs
    }
}

class SimulatedMeshNetwork {
    private val transports = mutableMapOf<String, SimulatedTransport>()
    private val links = mutableSetOf<Pair<String, String>>()
    val transmittedFrames = CopyOnWriteArrayList<Triple<String, String, ByteArray>>()

    fun createTransport(nodeName: String): SimulatedTransport {
        return SimulatedTransport(nodeName, this).also { transports[nodeName] = it }
    }

    fun connectBidirectional(nodeA: String, nodeB: String) {
        val tA = transports.getValue(nodeA)
        val tB = transports.getValue(nodeB)
        links += nodeA to nodeB
        links += nodeB to nodeA
        tA.notifyConnected("ep_$nodeB", nodeB)
        tB.notifyConnected("ep_$nodeA", nodeA)
    }

    fun disconnectBidirectional(nodeA: String, nodeB: String) {
        links -= nodeA to nodeB
        links -= nodeB to nodeA
        transports[nodeA]?.notifyDisconnected("ep_$nodeB")
        transports[nodeB]?.notifyDisconnected("ep_$nodeA")
    }

    internal fun routeBytes(fromNode: String, toEndpointId: String, bytes: ByteArray): Boolean {
        val toNode = toEndpointId.removePrefix("ep_")
        if ((fromNode to toNode) !in links) return false
        val target = transports[toNode] ?: return false
        transmittedFrames += Triple(fromNode, toNode, bytes.copyOf())
        target.deliverBytes("ep_$fromNode", bytes.copyOf())
        return true
    }

    internal fun disconnectLink(fromNode: String, toEndpointId: String) {
        val toNode = toEndpointId.removePrefix("ep_")
        disconnectBidirectional(fromNode, toNode)
    }
}

class SimulatedTransport(
    private val nodeName: String,
    private val network: SimulatedMeshNetwork
) : MeshTransport {
    private val _radioState = MutableStateFlow(RadioState.ACTIVE)
    override val radioState: StateFlow<RadioState> = _radioState.asStateFlow()

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredEndpoint>>(emptyList())
    override val discoveredPeers: StateFlow<List<DiscoveredEndpoint>> = _discoveredPeers.asStateFlow()

    private val _pendingPairings = MutableStateFlow<List<PendingPairingRequest>>(emptyList())
    override val pendingPairings: StateFlow<List<PendingPairingRequest>> = _pendingPairings.asStateFlow()

    private val _connectedEndpoints = MutableStateFlow<Map<String, String>>(emptyMap())
    override val connectedEndpoints: StateFlow<Map<String, String>> = _connectedEndpoints.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 512)
    override val events: SharedFlow<TransportEvent> = _events.asSharedFlow()

    override fun startRadio(alias: String, dutyCycleMode: DutyCycleMode) {
        _radioState.value = RadioState.ACTIVE
    }

    override fun stopRadio() {
        _radioState.value = RadioState.STOPPED
    }

    override fun updateDutyCycle(mode: DutyCycleMode) {}
    override fun requestConnection(endpointId: String) {}
    override fun acceptConnection(endpointId: String) {}
    override fun rejectConnection(endpointId: String) {}

    override fun disconnectEndpoint(endpointId: String) {
        network.disconnectLink(nodeName, endpointId)
    }

    override suspend fun sendBytes(endpointId: String, bytes: ByteArray): Boolean {
        return network.routeBytes(nodeName, endpointId, bytes)
    }

    override fun clearError() {
        _lastError.value = null
    }

    internal fun notifyConnected(endpointId: String, endpointName: String) {
        _connectedEndpoints.value = _connectedEndpoints.value + (endpointId to endpointName)
        _events.tryEmit(TransportEvent.EndpointConnected(endpointId, endpointName))
    }

    internal fun notifyDisconnected(endpointId: String) {
        _connectedEndpoints.value = _connectedEndpoints.value - endpointId
        _events.tryEmit(TransportEvent.EndpointDisconnected(endpointId))
    }

    internal fun deliverBytes(fromEndpointId: String, bytes: ByteArray) {
        _events.tryEmit(TransportEvent.BytesReceived(fromEndpointId, bytes))
    }
}
