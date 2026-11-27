package org.disasternet.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

object ProtocolConstants {
    const val PROTOCOL_VERSION: Int = 1
    const val MAX_PACKET_BYTES: Int = 8192
    const val DEFAULT_HOP_BUDGET: Int = 5
    const val MAX_HOP_BUDGET: Int = 7
    const val BROADCAST_RECIPIENT: String = "BROADCAST"
    const val MAX_CLOCK_SKEW_MS: Long = 10 * 60 * 1000L
    const val MAX_TTL_MS: Long = 7L * 24L * 60L * 60L * 1000L
    const val MAX_INVENTORY_IDS: Int = 256
    const val MAX_STORED_MESSAGES: Int = 500
    const val MAX_TEXT_LENGTH: Int = 4000
    const val MAX_ALIAS_LENGTH: Int = 48
    const val STALE_LOCATION_AGE_MS: Long = 15 * 60 * 1000L
}

@Serializable
enum class MessageKind {
    CHAT,
    SOS,
    CHECKIN,
    RESOURCE,
    ACK
}

@Serializable
enum class DeliveryState {
    QUEUED,
    SENDING,
    RELAYED,
    DELIVERED,
    EXPIRED,
    FAILED
}

@Serializable
enum class TrustState {
    DISCOVERED,
    PAIRED_UNVERIFIED,
    VERIFIED,
    BLOCKED
}

@Serializable
enum class SosCategory {
    MEDICAL,
    EVACUATION,
    FOOD_WATER,
    OTHER
}

@Serializable
enum class ResourceCategory {
    FOOD,
    WATER,
    SHELTER,
    MEDICAL_SUPPLIES,
    POWER,
    OTHER
}

@Serializable
enum class LocationPrecision {
    OFF,
    COARSE_1KM,
    EXACT
}

@Serializable
enum class DutyCycleMode {
    LOW_POWER,
    BALANCED,
    ACTIVE_DRILL
}

@Serializable
data class LocationPayload(
    val lat: Double,
    val lon: Double,
    val accuracyMeters: Float,
    val capturedAt: Long,
    val rounded: Boolean,
    val stale: Boolean
)

/**
 * Versioned message envelope. Routing field [hopsRemaining] and [signature] are excluded from
 * [canonicalImmutableBytes] so intermediate relays can decrement hop budgets without breaking
 * the sender's cryptographic signature.
 */
@Serializable
data class MessageEnvelope(
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val id: String,
    val senderId: String,
    val senderSigningKey: String,
    val recipientId: String,
    val kind: MessageKind,
    val createdAt: Long,
    val expiresAt: Long,
    val priority: Int,
    val body: String,
    val encrypted: Boolean = false,
    val signature: String = "",
    val hopsRemaining: Int = ProtocolConstants.DEFAULT_HOP_BUDGET
) {
    fun canonicalImmutableBytes(): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeInt(version)
        writeLengthPrefixedUtf8(out, id)
        writeLengthPrefixedUtf8(out, senderId)
        writeLengthPrefixedUtf8(out, senderSigningKey)
        writeLengthPrefixedUtf8(out, recipientId)
        writeLengthPrefixedUtf8(out, kind.name)
        out.writeLong(createdAt)
        out.writeLong(expiresAt)
        out.writeInt(priority)
        writeLengthPrefixedUtf8(out, body)
        out.writeBoolean(encrypted)
        out.flush()
        return baos.toByteArray()
    }

    private fun writeLengthPrefixedUtf8(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }
}

@Serializable
data class ChatBody(
    val text: String
)

@Serializable
data class SosBody(
    val category: SosCategory,
    val note: String = "",
    val location: LocationPayload? = null,
    val cancelled: Boolean = false,
    val targetAlertId: String? = null,
    val unverifiedNotice: Boolean = true
)

@Serializable
data class CheckInBody(
    val safe: Boolean = true,
    val note: String = "",
    val location: LocationPayload? = null
)

@Serializable
data class ResourceBody(
    val category: ResourceCategory,
    val title: String,
    val details: String = "",
    val capacity: String = "",
    val location: LocationPayload? = null,
    val updateId: String? = null,
    val authorityVerified: Boolean = false
)

@Serializable
data class AckBody(
    val receiptId: String,
    val targetMessageId: String,
    val recipientId: String,
    val receivedAt: Long
)

@Serializable
sealed class WireFrame {
    @Serializable
    @SerialName("HANDSHAKE")
    data class Handshake(
        val protocolVersion: Int = ProtocolConstants.PROTOCOL_VERSION,
        val peerId: String,
        val alias: String,
        val signingPublicKey: String,
        val encryptionPublicKey: String,
        val timestamp: Long,
        val signature: String
    ) : WireFrame()

    @Serializable
    @SerialName("DATA")
    data class Data(
        val envelope: MessageEnvelope
    ) : WireFrame()

    @Serializable
    @SerialName("CUSTODY_ACK")
    data class CustodyAck(
        val messageId: String,
        val custodianPeerId: String,
        val custodianSigningKey: String,
        val timestamp: Long,
        val signature: String
    ) : WireFrame()

    @Serializable
    @SerialName("INVENTORY")
    data class Inventory(
        val peerId: String,
        val knownMessageIds: List<String>
    ) : WireFrame()
}

object WireCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "frameType"
    }

    fun encodeFrame(frame: WireFrame): Result<ByteArray> = runCatching {
        val raw = json.encodeToString(WireFrame.serializer(), frame)
        val bytes = raw.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= ProtocolConstants.MAX_PACKET_BYTES) {
            "Packet exceeds ${ProtocolConstants.MAX_PACKET_BYTES} byte limit (${bytes.size} bytes)"
        }
        bytes
    }

    fun decodeFrame(bytes: ByteArray): Result<WireFrame> = runCatching {
        require(bytes.isNotEmpty()) { "Empty packet" }
        require(bytes.size <= ProtocolConstants.MAX_PACKET_BYTES) {
            "Packet exceeds ${ProtocolConstants.MAX_PACKET_BYTES} byte limit (${bytes.size} bytes)"
        }
        val text = String(bytes, StandardCharsets.UTF_8)
        val frame = json.decodeFromString(WireFrame.serializer(), text)
        validateFrameStructure(frame)
        frame
    }

    fun validateEnvelopeStructure(env: MessageEnvelope, nowMs: Long): Result<Unit> = runCatching {
        require(env.version == ProtocolConstants.PROTOCOL_VERSION) {
            "Unsupported protocol version: ${env.version}"
        }
        require(env.id.isNotBlank() && env.id.length <= 128) { "Invalid message id" }
        require(env.senderId.isNotBlank() && env.senderId.length <= 128) { "Invalid sender id" }
        require(env.senderSigningKey.isNotBlank() && env.senderSigningKey.length <= 512) {
            "Invalid sender signing key"
        }
        require(env.recipientId.isNotBlank() && env.recipientId.length <= 128) {
            "Invalid recipient id"
        }
        require(env.hopsRemaining in 0..ProtocolConstants.MAX_HOP_BUDGET) {
            "Hop budget out of bounds: ${env.hopsRemaining}"
        }
        require(env.createdAt > 0L) { "Invalid createdAt timestamp" }
        require(env.createdAt <= nowMs + ProtocolConstants.MAX_CLOCK_SKEW_MS) {
            "Packet createdAt exceeds clock skew limit"
        }
        require(env.expiresAt > nowMs) { "Packet expired" }
        require(env.expiresAt - env.createdAt <= ProtocolConstants.MAX_TTL_MS) {
            "Packet TTL exceeds maximum allowed window"
        }
        require(env.body.length <= ProtocolConstants.MAX_PACKET_BYTES) { "Body too large" }
        require(env.signature.isNotBlank() && env.signature.length <= 512) { "Missing signature" }
    }

    private fun validateFrameStructure(frame: WireFrame) {
        when (frame) {
            is WireFrame.Handshake -> {
                require(frame.protocolVersion == ProtocolConstants.PROTOCOL_VERSION) {
                    "Unsupported handshake version: ${frame.protocolVersion}"
                }
                require(frame.peerId.isNotBlank() && frame.peerId.length <= 128) { "Invalid peerId" }
                require(frame.alias.isNotBlank() && frame.alias.length <= ProtocolConstants.MAX_ALIAS_LENGTH) {
                    "Invalid alias"
                }
                require(frame.signingPublicKey.isNotBlank() && frame.encryptionPublicKey.isNotBlank()) {
                    "Missing public keys"
                }
                require(frame.signature.isNotBlank()) { "Missing handshake signature" }
            }
            is WireFrame.Data -> {
                require(frame.envelope.version == ProtocolConstants.PROTOCOL_VERSION) {
                    "Unsupported envelope version: ${frame.envelope.version}"
                }
                require(frame.envelope.hopsRemaining in 0..ProtocolConstants.MAX_HOP_BUDGET) {
                    "Hop count out of bounds"
                }
            }
            is WireFrame.CustodyAck -> {
                require(frame.messageId.isNotBlank() && frame.custodianPeerId.isNotBlank()) {
                    "Invalid custody ACK"
                }
                require(frame.signature.isNotBlank()) { "Missing custody ACK signature" }
            }
            is WireFrame.Inventory -> {
                require(frame.peerId.isNotBlank()) { "Invalid inventory peerId" }
                require(frame.knownMessageIds.size <= ProtocolConstants.MAX_INVENTORY_IDS) {
                    "Inventory exceeds max size"
                }
            }
        }
    }
}
