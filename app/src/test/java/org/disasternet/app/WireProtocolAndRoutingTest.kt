package org.disasternet.app

import org.disasternet.app.domain.model.MessageEnvelope
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.domain.model.WireCodec
import org.disasternet.app.domain.model.WireFrame
import org.disasternet.app.domain.routing.OriginRateLimiter
import org.disasternet.app.domain.routing.PendingTransmission
import org.disasternet.app.domain.routing.RoutingPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class WireProtocolAndRoutingTest {

    @Test
    fun wireCodecEnforces8KiBCapAndRejectsMalformedOrExpiredPackets() {
        val now = 1_795_755_600_000L
        val valid = MessageEnvelope(
            id = "m1",
            senderId = "peerA",
            senderSigningKey = "sigKey",
            recipientId = ProtocolConstants.BROADCAST_RECIPIENT,
            kind = MessageKind.SOS,
            createdAt = now - 1000L,
            expiresAt = now + 60_000L,
            priority = 100,
            body = "help",
            signature = "sig",
            hopsRemaining = 5
        )
        val encoded = WireCodec.encodeFrame(WireFrame.Data(valid))
        assertTrue(encoded.isSuccess)
        assertTrue(WireCodec.decodeFrame(encoded.getOrThrow()).isSuccess)
        assertTrue(WireCodec.validateEnvelopeStructure(valid, now).isSuccess)

        // Oversized > 8 KiB
        val oversized = valid.copy(body = "X".repeat(ProtocolConstants.MAX_PACKET_BYTES + 100))
        assertTrue(WireCodec.encodeFrame(WireFrame.Data(oversized)).isFailure)
        assertTrue(WireCodec.decodeFrame(ByteArray(ProtocolConstants.MAX_PACKET_BYTES + 1)).isFailure)

        // Malformed UTF-8 JSON
        assertTrue(WireCodec.decodeFrame("{not-json".toByteArray(StandardCharsets.UTF_8)).isFailure)

        // Unsupported version, hop bounds, expiry, future clock skew
        assertTrue(WireCodec.validateEnvelopeStructure(valid.copy(version = 99), now).isFailure)
        assertTrue(WireCodec.validateEnvelopeStructure(valid.copy(hopsRemaining = 12), now).isFailure)
        assertTrue(WireCodec.validateEnvelopeStructure(valid.copy(expiresAt = now - 1), now).isFailure)
        assertTrue(
            WireCodec.validateEnvelopeStructure(
                valid.copy(createdAt = now + ProtocolConstants.MAX_CLOCK_SKEW_MS + 10_000L),
                now
            ).isFailure
        )
    }

    @Test
    fun routingSchedulerPrioritizesSosAndPreventsChatStarvation() {
        val candidates = (1..6).map { idx ->
            PendingTransmission(
                messageId = "sos-$idx",
                priority = RoutingPolicy.PRIORITY_SOS,
                createdAt = idx.toLong(),
                expiresAt = 999_999L,
                hopBudget = 5,
                nextRetryAt = 0L,
                attemptCount = 0
            )
        } + listOf(
            PendingTransmission(
                messageId = "chat-1",
                priority = RoutingPolicy.PRIORITY_CHAT,
                createdAt = 1L,
                expiresAt = 999_999L,
                hopBudget = 5,
                nextRetryAt = 0L,
                attemptCount = 0
            )
        )

        val scheduled = RoutingPolicy.scheduleOutgoingBatch(candidates, batchSize = 6)
        assertEquals(6, scheduled.size)
        assertEquals("sos-1", scheduled[0].messageId)
        assertTrue("Expected chat-1 reserved inside batch", scheduled.any { it.messageId == "chat-1" })
        assertEquals("chat-1", scheduled[4].messageId)
    }

    @Test
    fun exponentialBackoffCapsAt60SecondsWithBoundedJitter() {
        val d0 = RoutingPolicy.nextRetryDelayMs(0, 100L)
        val d1 = RoutingPolicy.nextRetryDelayMs(1, 0L)
        val d5 = RoutingPolicy.nextRetryDelayMs(5, 250L)
        val d10 = RoutingPolicy.nextRetryDelayMs(10, 500L)

        assertEquals(2_100L, d0)
        assertEquals(4_000L, d1)
        assertEquals(60_250L, d5)
        assertEquals(60_500L, d10)
    }

    @Test
    fun originRateLimiterThrottlesFloodAndExcessiveSos() {
        val clock = MutableClock()
        val limiter = OriginRateLimiter(clock, maxPacketsPerMinute = 5, maxSosPerTenMinutes = 2)

        assertTrue(limiter.allow("p1", MessageKind.SOS))
        assertTrue(limiter.allow("p1", MessageKind.SOS))
        assertFalse(limiter.allow("p1", MessageKind.SOS))

        assertTrue(limiter.allow("p1", MessageKind.CHAT))
        assertTrue(limiter.allow("p1", MessageKind.CHAT))
        assertTrue(limiter.allow("p1", MessageKind.CHAT))
        // 6th packet in same minute hits general cap
        assertFalse(limiter.allow("p1", MessageKind.CHAT))

        clock.advanceBy(61_000L)
        assertTrue(limiter.allow("p1", MessageKind.CHAT))
        // Still within 10 minute SOS window
        assertFalse(limiter.allow("p1", MessageKind.SOS))
    }

    @Test
    fun coarseLocationRoundingMatchesOneKilometerGrid() {
        assertEquals(22.57, RoutingPolicy.roundCoordinateCoarse(22.5726), 0.0001)
        assertEquals(88.36, RoutingPolicy.roundCoordinateCoarse(88.3639), 0.0001)
    }
}
