package org.disasternet.app.ui.viewmodel

import android.app.Application
import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.disasternet.app.AppContainer
import org.disasternet.app.data.local.MessageEntity
import org.disasternet.app.data.local.OfflineMapPackEntity
import org.disasternet.app.data.local.PeerEntity
import org.disasternet.app.data.preferences.UserSettings
import org.disasternet.app.domain.model.DiscoveredEndpoint
import org.disasternet.app.domain.model.DutyCycleMode
import org.disasternet.app.domain.model.LivePeerConnection
import org.disasternet.app.domain.model.LocationPayload
import org.disasternet.app.domain.model.LocationPrecision
import org.disasternet.app.domain.model.MeshMetrics
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.PendingPairingRequest
import org.disasternet.app.domain.model.RadioState
import org.disasternet.app.domain.model.ResourceCategory
import org.disasternet.app.domain.model.SosCategory
import org.disasternet.app.gateway.GatewaySyncSummary
import org.disasternet.app.location.LocationFixState
import org.disasternet.app.mesh.SendOutcome
import org.disasternet.app.service.MeshRelayService
import org.disasternet.app.transport.PermissionHelper
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.nio.charset.StandardCharsets
import java.util.UUID

data class DisasterNetUiState(
    val myPeerId: String = "",
    val myShortCode: String = "",
    val myVerificationUri: String = "",
    val settings: UserSettings = UserSettings(),
    val radioState: RadioState = RadioState.STOPPED,
    val discoveredPeers: List<DiscoveredEndpoint> = emptyList(),
    val pendingPairings: List<PendingPairingRequest> = emptyList(),
    val liveConnections: Map<String, LivePeerConnection> = emptyMap(),
    val transportError: String? = null,
    val allMessages: List<MessageEntity> = emptyList(),
    val allPeers: List<PeerEntity> = emptyList(),
    val trustedContacts: List<PeerEntity> = emptyList(),
    val localQueuedCount: Int = 0,
    val metrics: MeshMetrics = MeshMetrics(),
    val locationFixState: LocationFixState = LocationFixState.Idle,
    val mapPacks: List<OfflineMapPackEntity> = emptyList()
)

class DisasterNetViewModel(
    private val app: Application,
    private val container: AppContainer
) : ViewModel() {

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _gatewaySyncSummary = MutableStateFlow<GatewaySyncSummary?>(null)
    val gatewaySyncSummary: StateFlow<GatewaySyncSummary?> = _gatewaySyncSummary.asStateFlow()

    private val _hasNearbyPermissions = MutableStateFlow(PermissionHelper.hasAllNearbyPermissions(app))
    val hasNearbyPermissions: StateFlow<Boolean> = _hasNearbyPermissions.asStateFlow()

    private val baseFlow = combine(
        container.settingsStore.settings,
        container.transport.radioState,
        container.transport.discoveredPeers,
        container.transport.pendingPairings,
        container.meshEngine.liveConnections
    ) { settings, radio, discovered, pairings, live ->
        Five(settings, radio, discovered, pairings, live)
    }

    private val dataFlow = combine(
        container.persistence.messageDao.observeAll(),
        container.persistence.peerDao.observeAll(),
        container.persistence.peerDao.observeTrustedContacts(),
        container.persistence.messageDao.observeLocalPendingCount(),
        container.meshEngine.metrics
    ) { messages, peers, trusted, queuedCount, metrics ->
        Five(messages, peers, trusted, queuedCount, metrics)
    }

    val uiState: StateFlow<DisasterNetUiState> = combine(
        baseFlow,
        dataFlow,
        container.transport.lastError,
        container.locationProvider.state,
        container.persistence.offlineMapPackDao.observeAll()
    ) { base, data, err, locState, packs ->
        DisasterNetUiState(
            myPeerId = container.identityManager.getPeerId(),
            myShortCode = container.identityManager.getShortVerificationCode(),
            myVerificationUri = container.identityManager.buildVerificationUri(base.a.alias),
            settings = base.a,
            radioState = base.b,
            discoveredPeers = base.c,
            pendingPairings = base.d,
            liveConnections = base.e,
            transportError = err,
            allMessages = data.a,
            allPeers = data.b,
            trustedContacts = data.c,
            localQueuedCount = data.d,
            metrics = data.e,
            locationFixState = locState,
            mapPacks = packs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DisasterNetUiState(
            myPeerId = container.identityManager.getPeerId(),
            myShortCode = container.identityManager.getShortVerificationCode(),
            myVerificationUri = container.identityManager.buildVerificationUri(
                container.settingsStore.settings.value.alias
            ),
            settings = container.settingsStore.settings.value
        )
    )

    fun refreshPermissions(context: Context = app) {
        _hasNearbyPermissions.value = PermissionHelper.hasAllNearbyPermissions(context)
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
        container.transport.clearError()
    }

    fun setRelayEnabled(enabled: Boolean) {
        container.settingsStore.setRelayEnabled(enabled)
        if (enabled) {
            if (!PermissionHelper.hasAllNearbyPermissions(app)) {
                _feedbackMessage.value = "Grant Nearby Bluetooth/Wi-Fi permissions first."
                container.settingsStore.setRelayEnabled(false)
                return
            }
            val startRes = MeshRelayService.start(app)
            if (startRes.isFailure) {
                // Fallback to foreground-UI transport start if background service start is restricted.
                val s = container.settingsStore.settings.value
                container.transport.startRadio(s.alias, s.dutyCycleMode)
            }
        } else {
            MeshRelayService.stop(app)
            container.transport.stopRadio()
        }
    }

    fun requestConnection(endpointId: String) = container.transport.requestConnection(endpointId)
    fun acceptPairing(endpointId: String) = container.transport.acceptConnection(endpointId)
    fun rejectPairing(endpointId: String) = container.transport.rejectConnection(endpointId)
    fun disconnectEndpoint(endpointId: String) = container.transport.disconnectEndpoint(endpointId)

    fun sendBroadcastChat(text: String) {
        viewModelScope.launch {
            when (val res = container.meshEngine.sendBroadcastChat(text)) {
                is SendOutcome.Rejected -> _feedbackMessage.value = res.reason
                is SendOutcome.Queued -> container.meshEngine.requestFlush()
            }
        }
    }

    fun sendPrivateChat(peerId: String, text: String) {
        viewModelScope.launch {
            when (val res = container.meshEngine.sendPrivateChat(peerId, text)) {
                is SendOutcome.Rejected -> _feedbackMessage.value = res.reason
                is SendOutcome.Queued -> container.meshEngine.requestFlush()
            }
        }
    }

    fun sendSos(
        category: SosCategory,
        note: String,
        precision: LocationPrecision,
        ttlHours: Int
    ) {
        viewModelScope.launch {
            val locationPayload = extractFormattedLocation(precision)
            val ttlMs = ttlHours.toLong() * 3_600_000L
            when (val res = container.meshEngine.sendSos(category, note, locationPayload, ttlMs)) {
                is SendOutcome.Queued -> _feedbackMessage.value = "SOS queued for nearby participating devices."
                is SendOutcome.Rejected -> _feedbackMessage.value = res.reason
            }
        }
    }

    fun cancelSos(alertId: String) {
        viewModelScope.launch {
            when (val res = container.meshEngine.cancelSos(alertId)) {
                is SendOutcome.Queued -> _feedbackMessage.value = "Signed SOS cancellation queued."
                is SendOutcome.Rejected -> _feedbackMessage.value = res.reason
            }
        }
    }

    fun sendSafeCheckIn(note: String, includeLocation: Boolean) {
        viewModelScope.launch {
            val trustedIds = uiState.value.trustedContacts.map { it.peerId }
            val loc = if (includeLocation) {
                extractFormattedLocation(uiState.value.settings.defaultLocationPrecision)
            } else {
                null
            }
            val outcomes = container.meshEngine.sendSafeCheckIn(note, loc, trustedIds)
            val queued = outcomes.count { it is SendOutcome.Queued }
            _feedbackMessage.value = if (queued > 0) {
                "Encrypted safe check-in queued for $queued verified contact(s)."
            } else {
                (outcomes.firstOrNull() as? SendOutcome.Rejected)?.reason
                    ?: "No verified trusted contacts available."
            }
        }
    }

    fun postResource(
        category: ResourceCategory,
        title: String,
        details: String,
        capacity: String,
        precision: LocationPrecision,
        updateId: String? = null
    ) {
        viewModelScope.launch {
            val loc = extractFormattedLocation(precision)
            when (val res = container.meshEngine.postResource(category, title, details, capacity, loc, updateId)) {
                is SendOutcome.Queued -> _feedbackMessage.value = "Resource report queued."
                is SendOutcome.Rejected -> _feedbackMessage.value = res.reason
            }
        }
    }

    fun verifyPeer(peerId: String) {
        viewModelScope.launch {
            container.meshEngine.verifyPeer(peerId)
            _feedbackMessage.value = "Peer marked verified."
        }
    }

    fun toggleTrustedContact(peerId: String, trusted: Boolean) {
        viewModelScope.launch {
            container.meshEngine.toggleTrustedContact(peerId, trusted)
        }
    }

    fun setPeerBlocked(peerId: String, blocked: Boolean) {
        viewModelScope.launch {
            container.meshEngine.setPeerBlocked(peerId, blocked)
            _feedbackMessage.value = if (blocked) "Peer blocked & muted." else "Peer unblocked."
        }
    }

    fun importPeerUri(uri: String) {
        viewModelScope.launch {
            container.meshEngine.importPeerVerificationUri(uri)
                .onSuccess { _feedbackMessage.value = "Imported & verified ${it.alias}" }
                .onFailure { _feedbackMessage.value = it.message ?: "Invalid QR/URI" }
        }
    }

    fun requestLocationFix(precision: LocationPrecision) {
        container.locationProvider.requestSingleFix(precision)
    }

    fun clearLocationFix() {
        container.locationProvider.clearFix()
    }

    fun setAlias(alias: String) {
        container.settingsStore.setAlias(alias)
        _feedbackMessage.value = "Alias updated."
    }

    fun setLanguage(tag: String) {
        container.settingsStore.setLanguageTag(tag)
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
    }

    fun setDutyCycle(mode: DutyCycleMode) {
        container.settingsStore.setDutyCycleMode(mode)
        container.transport.updateDutyCycle(mode)
    }

    fun setEmergencyMode(enabled: Boolean) {
        container.settingsStore.setEmergencyMode(enabled)
    }

    fun setDefaultLocationPrecision(precision: LocationPrecision) {
        container.settingsStore.setDefaultLocationPrecision(precision)
    }

    fun saveGatewayConfig(enabled: Boolean, url: String, token: String) {
        container.settingsStore.setGatewayConfig(enabled, url, token)
        _feedbackMessage.value = if (enabled) "Gateway enabled (opt-in)." else "Gateway disabled."
    }

    fun syncGatewayNow() {
        viewModelScope.launch {
            val summary = container.gatewaySyncClient.syncOnce()
            _gatewaySyncSummary.value = summary
            _feedbackMessage.value = summary.error
                ?: "Synced: ↑${summary.uploadedMessages} msgs, ↑${summary.uploadedReceipts} receipts, ↓${summary.downloadedMessages + summary.downloadedResources} items"
        }
    }

    fun downloadOfflineMapRegion(
        regionName: String,
        latMin: Double,
        lonMin: Double,
        latMax: Double,
        lonMax: Double
    ) {
        viewModelScope.launch {
            try {
                MapLibre.getInstance(app)
                val styleUri = "https://demotiles.maplibre.org/style.json"
                val bounds = LatLngBounds.Builder()
                    .include(LatLng(latMax, lonMax))
                    .include(LatLng(latMin, lonMin))
                    .build()
                val definition = OfflineTilePyramidRegionDefinition(
                    styleUri,
                    bounds,
                    8.0,
                    13.0,
                    app.resources.displayMetrics.density
                )
                val metadata = "{\"name\":\"$regionName\"}".toByteArray(StandardCharsets.UTF_8)
                OfflineManager.getInstance(app).createOfflineRegion(
                    definition,
                    metadata,
                    object : OfflineManager.CreateOfflineRegionCallback {
                        override fun onCreate(offlineRegion: OfflineRegion) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                            viewModelScope.launch {
                                container.persistence.offlineMapPackDao.upsert(
                                    OfflineMapPackEntity(
                                        packId = UUID.randomUUID().toString(),
                                        regionName = regionName,
                                        styleUri = styleUri,
                                        boundsJson = "$latMin,$lonMin,$latMax,$lonMax",
                                        attribution = "MapLibre / OpenStreetMap contributors",
                                        downloadedAt = System.currentTimeMillis(),
                                        sizeBytes = 0L,
                                        status = "Downloading / Cached"
                                    )
                                )
                                _feedbackMessage.value = "Offline region '$regionName' queued in MapLibre."
                            }
                        }

                        override fun onError(error: String) {
                            _feedbackMessage.value = "Map pack download unavailable: $error"
                        }
                    }
                )
            } catch (e: Exception) {
                _feedbackMessage.value =
                    "MapLibre offline download failed (likely offline): ${e.message}"
            }
        }
    }

    fun pruneExpiredData() {
        viewModelScope.launch {
            container.meshEngine.pruneExpiredData()
            _feedbackMessage.value = "Expired messages & tombstones pruned."
        }
    }

    fun wipeMessagesAndQueue() {
        viewModelScope.launch {
            container.meshEngine.wipeMessagesAndQueue()
            _feedbackMessage.value = "All local messages and queue cleared."
        }
    }

    fun resetCryptographicIdentity() {
        viewModelScope.launch {
            setRelayEnabled(false)
            container.meshEngine.wipeMessagesAndQueue()
            container.persistence.peerDao.deleteAll()
            container.identityManager.resetIdentity()
            Toast.makeText(app, "Cryptographic identity rotated.", Toast.LENGTH_SHORT).show()
            _feedbackMessage.value = "New cryptographic identity generated."
        }
    }

    private fun extractFormattedLocation(precision: LocationPrecision): LocationPayload? {
        if (precision == LocationPrecision.OFF) return null
        val ready = container.locationProvider.state.value as? LocationFixState.Ready ?: return null
        return container.locationProvider.formatWithPrecision(ready.payload, precision)
    }

    private data class Five<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    class Factory(
        private val app: Application,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DisasterNetViewModel(app, container) as T
        }
    }
}
