package org.disasternet.app.transport

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.disasternet.app.domain.model.Clock
import org.disasternet.app.domain.model.DiscoveredEndpoint
import org.disasternet.app.domain.model.DutyCycleMode
import org.disasternet.app.domain.model.PendingPairingRequest
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.domain.model.RadioState
import org.disasternet.app.domain.model.SystemClock
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

class NearbyTransport(
    private val context: Context,
    private val clock: Clock = SystemClock
) : MeshTransport {

    companion object {
        const val SERVICE_ID = "org.disasternet.app"
        private val STRATEGY = Strategy.P2P_CLUSTER
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client: ConnectionsClient by lazy { Nearby.getConnectionsClient(context) }

    private val _radioState = MutableStateFlow(RadioState.STOPPED)
    override val radioState: StateFlow<RadioState> = _radioState.asStateFlow()

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredEndpoint>>(emptyList())
    override val discoveredPeers: StateFlow<List<DiscoveredEndpoint>> = _discoveredPeers.asStateFlow()

    private val _pendingPairings = MutableStateFlow<List<PendingPairingRequest>>(emptyList())
    override val pendingPairings: StateFlow<List<PendingPairingRequest>> = _pendingPairings.asStateFlow()

    private val _connectedEndpoints = MutableStateFlow<Map<String, String>>(emptyMap())
    override val connectedEndpoints: StateFlow<Map<String, String>> = _connectedEndpoints.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 256)
    override val events: SharedFlow<TransportEvent> = _events.asSharedFlow()

    private val pendingEndpointNames = ConcurrentHashMap<String, String>()
    private val inFlightRequests = ConcurrentHashMap.newKeySet<String>()

    private var currentAlias: String = "DisasterNet Node"
    private var currentDutyCycle: DutyCycleMode = DutyCycleMode.BALANCED
    private var dutyCycleJob: Job? = null
    private var isAdvertisingActive = false
    private var isDiscoveryActive = false

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != SERVICE_ID) return
            val existing = _discoveredPeers.value.filterNot { it.endpointId == endpointId }
            _discoveredPeers.value = existing + DiscoveredEndpoint(
                endpointId = endpointId,
                endpointName = info.endpointName,
                discoveredAt = clock.nowMillis()
            )
        }

        override fun onEndpointLost(endpointId: String) {
            _discoveredPeers.value = _discoveredPeers.value.filterNot { it.endpointId == endpointId }
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type != Payload.Type.BYTES) return
            val bytes = payload.asBytes() ?: return
            if (bytes.size > ProtocolConstants.MAX_PACKET_BYTES) {
                emitError("Dropped oversized payload (${bytes.size} bytes) from $endpointId")
                return
            }
            _events.tryEmit(TransportEvent.BytesReceived(endpointId, bytes))
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // Byte payloads are delivered atomically via onPayloadReceived.
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            pendingEndpointNames[endpointId] = connectionInfo.endpointName
            val request = PendingPairingRequest(
                endpointId = endpointId,
                endpointName = connectionInfo.endpointName,
                authenticationDigits = connectionInfo.authenticationDigits,
                isIncomingConnection = connectionInfo.isIncomingConnection
            )
            _pendingPairings.value =
                _pendingPairings.value.filterNot { it.endpointId == endpointId } + request
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            inFlightRequests.remove(endpointId)
            _pendingPairings.value = _pendingPairings.value.filterNot { it.endpointId == endpointId }
            val endpointName = pendingEndpointNames[endpointId] ?: endpointId
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                _connectedEndpoints.value = _connectedEndpoints.value + (endpointId to endpointName)
                _discoveredPeers.value = _discoveredPeers.value.filterNot { it.endpointId == endpointId }
                _events.tryEmit(TransportEvent.EndpointConnected(endpointId, endpointName))
            } else {
                pendingEndpointNames.remove(endpointId)
                val msg = friendlyStatusError("Connection failed", result.status.statusCode)
                emitError(msg)
            }
        }

        override fun onDisconnected(endpointId: String) {
            inFlightRequests.remove(endpointId)
            pendingEndpointNames.remove(endpointId)
            _pendingPairings.value = _pendingPairings.value.filterNot { it.endpointId == endpointId }
            _connectedEndpoints.value = _connectedEndpoints.value - endpointId
            _events.tryEmit(TransportEvent.EndpointDisconnected(endpointId))
        }
    }

    override fun startRadio(alias: String, dutyCycleMode: DutyCycleMode) {
        if (!PermissionHelper.hasAllNearbyPermissions(context)) {
            _radioState.value = RadioState.ERROR
            emitError("Required Nearby Bluetooth/Wi-Fi permissions not granted.")
            return
        }
        currentAlias = alias
        currentDutyCycle = dutyCycleMode
        _lastError.value = null
        restartDutyCycleLoop()
    }

    override fun updateDutyCycle(mode: DutyCycleMode) {
        currentDutyCycle = mode
        if (_radioState.value != RadioState.STOPPED) {
            restartDutyCycleLoop()
        }
    }

    override fun stopRadio() {
        dutyCycleJob?.cancel()
        dutyCycleJob = null
        stopAdvertisingSafe()
        stopDiscoverySafe()
        runCatching { client.stopAllEndpoints() }
        inFlightRequests.clear()
        pendingEndpointNames.clear()
        _discoveredPeers.value = emptyList()
        _pendingPairings.value = emptyList()
        _connectedEndpoints.value = emptyMap()
        _radioState.value = RadioState.STOPPED
    }

    override fun requestConnection(endpointId: String) {
        if (!PermissionHelper.hasAllNearbyPermissions(context)) {
            emitError("Cannot connect: Nearby permissions missing.")
            return
        }
        if (_connectedEndpoints.value.containsKey(endpointId)) return
        if (!inFlightRequests.add(endpointId)) return

        client.requestConnection(currentAlias, endpointId, connectionLifecycleCallback)
            .addOnFailureListener { e ->
                inFlightRequests.remove(endpointId)
                val code = (e as? ApiException)?.statusCode
                if (code != ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) {
                    emitError(friendlyException("Connection request failed", e))
                }
            }
    }

    override fun acceptConnection(endpointId: String) {
        client.acceptConnection(endpointId, payloadCallback)
            .addOnFailureListener { e ->
                _pendingPairings.value = _pendingPairings.value.filterNot { it.endpointId == endpointId }
                emitError(friendlyException("Accept connection failed", e))
            }
    }

    override fun rejectConnection(endpointId: String) {
        _pendingPairings.value = _pendingPairings.value.filterNot { it.endpointId == endpointId }
        inFlightRequests.remove(endpointId)
        client.rejectConnection(endpointId)
            .addOnFailureListener { e ->
                emitError(friendlyException("Reject connection failed", e))
            }
    }

    override fun disconnectEndpoint(endpointId: String) {
        runCatching { client.disconnectFromEndpoint(endpointId) }
        inFlightRequests.remove(endpointId)
        pendingEndpointNames.remove(endpointId)
        _connectedEndpoints.value = _connectedEndpoints.value - endpointId
        _events.tryEmit(TransportEvent.EndpointDisconnected(endpointId))
    }

    override suspend fun sendBytes(endpointId: String, bytes: ByteArray): Boolean {
        if (bytes.size > ProtocolConstants.MAX_PACKET_BYTES) {
            emitError("Refusing to send oversized packet (${bytes.size} bytes)")
            return false
        }
        if (!_connectedEndpoints.value.containsKey(endpointId)) return false
        return suspendCancellableCoroutine { cont ->
            client.sendPayload(endpointId, Payload.fromBytes(bytes))
                .addOnSuccessListener {
                    if (cont.isActive) cont.resume(true)
                }
                .addOnFailureListener { e ->
                    emitError(friendlyException("Send payload failed", e))
                    if (cont.isActive) cont.resume(false)
                }
        }
    }

    override fun clearError() {
        _lastError.value = null
    }

    private fun restartDutyCycleLoop() {
        dutyCycleJob?.cancel()
        dutyCycleJob = scope.launch {
            while (isActive) {
                when (currentDutyCycle) {
                    DutyCycleMode.ACTIVE_DRILL -> {
                        _radioState.value = RadioState.ACTIVE
                        startAdvertisingSafe()
                        startDiscoverySafe()
                        delay(60_000L)
                    }
                    DutyCycleMode.BALANCED -> {
                        _radioState.value = RadioState.ACTIVE
                        startAdvertisingSafe()
                        startDiscoverySafe()
                        delay(30_000L)
                        stopDiscoverySafe()
                        _radioState.value = RadioState.PAUSED_DUTY_CYCLE
                        delay(25_000L)
                    }
                    DutyCycleMode.LOW_POWER -> {
                        _radioState.value = RadioState.ACTIVE
                        startAdvertisingSafe()
                        startDiscoverySafe()
                        delay(15_000L)
                        stopDiscoverySafe()
                        stopAdvertisingSafe()
                        _radioState.value = RadioState.PAUSED_DUTY_CYCLE
                        delay(45_000L)
                    }
                }
            }
        }
    }

    private fun startAdvertisingSafe() {
        if (isAdvertisingActive) return
        _radioState.value = RadioState.STARTING
        val options = AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        client.startAdvertising(currentAlias, SERVICE_ID, connectionLifecycleCallback, options)
            .addOnSuccessListener {
                isAdvertisingActive = true
                _radioState.value = RadioState.ACTIVE
            }
            .addOnFailureListener { e ->
                val code = (e as? ApiException)?.statusCode
                if (code == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING) {
                    isAdvertisingActive = true
                    _radioState.value = RadioState.ACTIVE
                } else {
                    isAdvertisingActive = false
                    _radioState.value = RadioState.ERROR
                    emitError(friendlyException("Advertising failed", e))
                }
            }
    }

    private fun startDiscoverySafe() {
        if (isDiscoveryActive) return
        val options = DiscoveryOptions.Builder().setStrategy(STRATEGY).build()
        client.startDiscovery(SERVICE_ID, endpointDiscoveryCallback, options)
            .addOnSuccessListener {
                isDiscoveryActive = true
                _radioState.value = RadioState.ACTIVE
            }
            .addOnFailureListener { e ->
                val code = (e as? ApiException)?.statusCode
                if (code == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) {
                    isDiscoveryActive = true
                } else {
                    isDiscoveryActive = false
                    _radioState.value = RadioState.ERROR
                    emitError(friendlyException("Discovery failed", e))
                }
            }
    }

    private fun stopAdvertisingSafe() {
        if (isAdvertisingActive) {
            runCatching { client.stopAdvertising() }
            isAdvertisingActive = false
        }
    }

    private fun stopDiscoverySafe() {
        if (isDiscoveryActive) {
            runCatching { client.stopDiscovery() }
            isDiscoveryActive = false
        }
    }

    private fun emitError(message: String) {
        _lastError.value = message
        _events.tryEmit(TransportEvent.Error(message))
    }

    private fun friendlyException(prefix: String, e: Exception): String {
        val code = (e as? ApiException)?.statusCode
        return if (code != null) {
            friendlyStatusError(prefix, code)
        } else {
            "$prefix: ${e.message ?: "Unknown radio error"}"
        }
    }

    private fun friendlyStatusError(prefix: String, statusCode: Int): String {
        val detail = when (statusCode) {
            ConnectionsStatusCodes.STATUS_BLUETOOTH_ERROR -> "Bluetooth radio unavailable or turned off"
            ConnectionsStatusCodes.MISSING_SETTING_LOCATION_MUST_BE_ON -> "Location setting must be enabled for radio discovery"
            ConnectionsStatusCodes.STATUS_OUT_OF_ORDER_API_CALL -> "Nearby API out-of-order call — retrying cleanly"
            ConnectionsStatusCodes.STATUS_RADIO_ERROR -> "Local radio error — toggle Bluetooth/Wi-Fi"
            ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED -> "Peer rejected connection"
            ConnectionsStatusCodes.STATUS_ENDPOINT_IO_ERROR -> "Peer disconnected during transfer"
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_SCAN,
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_CONNECT,
            ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_ADVERTISE,
            ConnectionsStatusCodes.MISSING_PERMISSION_NEARBY_WIFI_DEVICES,
            ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_FINE_LOCATION ->
                "Missing required radio permission"
            else -> ConnectionsStatusCodes.getStatusCodeString(statusCode)
        }
        return "$prefix: $detail"
    }
}
