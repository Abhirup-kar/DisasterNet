package org.disasternet.app.domain.model

fun interface Clock {
    fun nowMillis(): Long
}

object SystemClock : Clock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}

data class DiscoveredEndpoint(
    val endpointId: String,
    val endpointName: String,
    val discoveredAt: Long
)

data class PendingPairingRequest(
    val endpointId: String,
    val endpointName: String,
    val authenticationDigits: String,
    val isIncomingConnection: Boolean
)

data class LivePeerConnection(
    val endpointId: String,
    val peerId: String?,
    val alias: String,
    val connectedAt: Long,
    val handshakeComplete: Boolean = false
)

enum class RadioState {
    STOPPED,
    STARTING,
    ACTIVE,
    PAUSED_DUTY_CYCLE,
    ERROR
}

data class ObservedLink(
    val fromPeerId: String,
    val toPeerId: String,
    val lastSeenAt: Long,
    val observedHops: Int
)

data class MeshMetrics(
    val sentCount: Int = 0,
    val deliveredCount: Int = 0,
    val relayedCount: Int = 0,
    val expiredCount: Int = 0,
    val duplicateSuppressedCount: Int = 0,
    val droppedInvalidCount: Int = 0,
    val rateLimitedCount: Int = 0,
    val custodyAcksSent: Int = 0,
    val deliveryLatenciesMs: List<Long> = emptyList()
) {
    val deliveryRatio: Double
        get() = if (sentCount <= 0) 0.0 else deliveredCount.toDouble() / sentCount.toDouble()

    val medianLatencyMs: Long?
        get() = percentileLatency(0.50)

    val p95LatencyMs: Long?
        get() = percentileLatency(0.95)

    private fun percentileLatency(percentile: Double): Long? {
        if (deliveryLatenciesMs.isEmpty()) return null
        val sorted = deliveryLatenciesMs.sorted()
        val index = kotlin.math.ceil(percentile * sorted.size).toInt().coerceIn(1, sorted.size) - 1
        return sorted[index]
    }
}

data class OfficialHelpline(
    val title: String,
    val number: String,
    val regionNote: String,
    val verifiedAuthority: Boolean = true
)

object CachedOfficialHelplines {
    val defaults = listOf(
        OfficialHelpline(
            title = "National Emergency Response",
            number = "112",
            regionNote = "Requires cellular coverage"
        ),
        OfficialHelpline(
            title = "Ambulance & Medical Emergency",
            number = "108",
            regionNote = "Requires cellular coverage"
        ),
        OfficialHelpline(
            title = "Disaster Management Helpline",
            number = "1078",
            regionNote = "NDMA / Requires cellular coverage"
        )
    )
}
