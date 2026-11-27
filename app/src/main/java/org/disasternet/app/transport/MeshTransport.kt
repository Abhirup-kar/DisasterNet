package org.disasternet.app.transport

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import org.disasternet.app.domain.model.DiscoveredEndpoint
import org.disasternet.app.domain.model.DutyCycleMode
import org.disasternet.app.domain.model.PendingPairingRequest
import org.disasternet.app.domain.model.RadioState

sealed class TransportEvent {
    data class EndpointConnected(val endpointId: String, val endpointName: String) : TransportEvent()
    data class EndpointDisconnected(val endpointId: String) : TransportEvent()
    data class BytesReceived(val endpointId: String, val bytes: ByteArray) : TransportEvent() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is BytesReceived) return false
            return endpointId == other.endpointId && bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = 31 * endpointId.hashCode() + bytes.contentHashCode()
    }
    data class Error(val message: String) : TransportEvent()
}

interface MeshTransport {
    val radioState: StateFlow<RadioState>
    val discoveredPeers: StateFlow<List<DiscoveredEndpoint>>
    val pendingPairings: StateFlow<List<PendingPairingRequest>>
    val connectedEndpoints: StateFlow<Map<String, String>>
    val lastError: StateFlow<String?>
    val events: SharedFlow<TransportEvent>

    fun startRadio(alias: String, dutyCycleMode: DutyCycleMode)
    fun stopRadio()
    fun updateDutyCycle(mode: DutyCycleMode)
    fun requestConnection(endpointId: String)
    fun acceptConnection(endpointId: String)
    fun rejectConnection(endpointId: String)
    fun disconnectEndpoint(endpointId: String)
    suspend fun sendBytes(endpointId: String, bytes: ByteArray): Boolean
    fun clearError()
}
