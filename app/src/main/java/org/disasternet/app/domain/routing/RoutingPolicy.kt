package org.disasternet.app.domain.routing

import org.disasternet.app.domain.model.Clock
import org.disasternet.app.domain.model.MessageKind
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.round

data class PendingTransmission(
    val messageId: String,
    val priority: Int,
    val createdAt: Long,
    val expiresAt: Long,
    val hopBudget: Int,
    val nextRetryAt: Long,
    val attemptCount: Int
)

object RoutingPolicy {
    const val PRIORITY_SOS: Int = 100
    const val PRIORITY_ACK: Int = 70
    const val PRIORITY_CHECKIN: Int = 50
    const val PRIORITY_RESOURCE: Int = 30
    const val PRIORITY_CHAT: Int = 10

    const val INITIAL_RETRY_MS: Long = 2_000L
    const val MAX_RETRY_MS: Long = 60_000L
    const val MAX_JITTER_MS: Long = 500L

    fun priorityFor(kind: MessageKind): Int = when (kind) {
        MessageKind.SOS -> PRIORITY_SOS
        MessageKind.ACK -> PRIORITY_ACK
        MessageKind.CHECKIN -> PRIORITY_CHECKIN
        MessageKind.RESOURCE -> PRIORITY_RESOURCE
        MessageKind.CHAT -> PRIORITY_CHAT
    }

    /**
     * Exponential backoff starting at 2s, capped at 60s, plus up to 500ms jitter.
     */
    fun nextRetryDelayMs(attempt: Int, jitterSeedMs: Long): Long {
        val safeAttempt = attempt.coerceIn(0, 10)
        val multiplier = 1L shl safeAttempt
        val base = min(INITIAL_RETRY_MS * multiplier, MAX_RETRY_MS)
        val jitter = abs(jitterSeedMs) % (MAX_JITTER_MS + 1L)
        return base + jitter
    }

    /**
     * Schedules urgent packets (SOS, ACK, CHECKIN) first while reserving at least 1 slot per 5
     * transmissions for ordinary CHAT/RESOURCE packets so normal traffic does not starve.
     */
    fun scheduleOutgoingBatch(
        candidates: List<PendingTransmission>,
        batchSize: Int = 10
    ): List<PendingTransmission> {
        if (candidates.isEmpty() || batchSize <= 0) return emptyList()
        val comparator = compareByDescending<PendingTransmission> { it.priority }
            .thenBy { it.createdAt }
        val urgent = candidates.filter { it.priority >= PRIORITY_CHECKIN }.sortedWith(comparator).toMutableList()
        val ordinary = candidates.filter { it.priority < PRIORITY_CHECKIN }.sortedWith(comparator).toMutableList()

        val result = ArrayList<PendingTransmission>(min(batchSize, candidates.size))
        var urgentRun = 0
        while (result.size < batchSize && (urgent.isNotEmpty() || ordinary.isNotEmpty())) {
            val pickOrdinary = ordinary.isNotEmpty() && (urgent.isEmpty() || urgentRun >= 4)
            if (pickOrdinary) {
                result.add(ordinary.removeAt(0))
                urgentRun = 0
            } else {
                result.add(urgent.removeAt(0))
                urgentRun++
            }
        }
        return result
    }

    fun roundCoordinateCoarse(value: Double): Double = round(value * 100.0) / 100.0
}

/**
 * Per-origin sliding-window rate limiter to limit spam and fake SOS flooding.
 */
class OriginRateLimiter(
    private val clock: Clock,
    private val maxPacketsPerMinute: Int = 30,
    private val maxSosPerTenMinutes: Int = 5
) {
    private val generalTimestamps = mutableMapOf<String, ArrayDeque<Long>>()
    private val sosTimestamps = mutableMapOf<String, ArrayDeque<Long>>()

    fun allow(originPeerId: String, kind: MessageKind): Boolean {
        val now = clock.nowMillis()
        val oneMinuteAgo = now - 60_000L
        val generalQueue = generalTimestamps.getOrPut(originPeerId) { ArrayDeque() }
        while (generalQueue.isNotEmpty() && generalQueue.first() < oneMinuteAgo) {
            generalQueue.removeFirst()
        }
        if (generalQueue.size >= maxPacketsPerMinute) {
            return false
        }

        if (kind == MessageKind.SOS) {
            val tenMinutesAgo = now - 600_000L
            val sosQueue = sosTimestamps.getOrPut(originPeerId) { ArrayDeque() }
            while (sosQueue.isNotEmpty() && sosQueue.first() < tenMinutesAgo) {
                sosQueue.removeFirst()
            }
            if (sosQueue.size >= maxSosPerTenMinutes) {
                return false
            }
            sosQueue.addLast(now)
        }

        generalQueue.addLast(now)
        return true
    }

    fun clear() {
        generalTimestamps.clear()
        sosTimestamps.clear()
    }
}
