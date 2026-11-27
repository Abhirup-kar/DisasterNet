package org.disasternet.app.gateway

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.disasternet.app.data.local.MeshPersistenceStore
import org.disasternet.app.data.preferences.UserSettingsStore
import org.disasternet.app.domain.model.Clock
import org.disasternet.app.domain.model.MessageEnvelope
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.domain.model.SystemClock
import org.disasternet.app.domain.model.WireCodec
import org.disasternet.app.mesh.MeshEngine
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

@Serializable
data class GatewayInboxResponse(
    val messages: List<MessageEnvelope> = emptyList(),
    val nextCursor: String = ""
)

@Serializable
data class GatewayReceiptDto(
    val receiptId: String,
    val targetMessageId: String,
    val recipientId: String,
    val signature: String,
    val timestamp: Long
)

@Serializable
data class GatewayResourcesResponse(
    val resources: List<MessageEnvelope> = emptyList()
)

data class GatewaySyncSummary(
    val uploadedMessages: Int,
    val uploadedReceipts: Int,
    val downloadedMessages: Int,
    val downloadedResources: Int,
    val error: String? = null
)

/**
 * Optional, opt-in internet gateway sync client matching Blueprint Section 12.
 * Never uploads unencrypted private messages and stays completely idle when disabled.
 */
class GatewaySyncClient(
    private val settingsStore: UserSettingsStore,
    private val persistence: MeshPersistenceStore,
    private val meshEngine: MeshEngine,
    private val clock: Clock = SystemClock
) {
    suspend fun syncOnce(): GatewaySyncSummary = withContext(Dispatchers.IO) {
        val settings = settingsStore.settings.value
        if (!settings.gatewayEnabled) {
            return@withContext GatewaySyncSummary(0, 0, 0, 0, "Gateway sync is disabled.")
        }
        val baseUrl = settings.gatewayBaseUrl.trim().trimEnd('/')
        if (!baseUrl.startsWith("https://") && !baseUrl.startsWith("http://")) {
            return@withContext GatewaySyncSummary(0, 0, 0, 0, "Invalid gateway URL.")
        }

        val now = clock.nowMillis()
        var uploadedMessages = 0
        var uploadedReceipts = 0
        var downloadedMessages = 0
        var downloadedResources = 0

        return@withContext try {
            // 1. Upload eligible public broadcasts or opaque E2EE envelopes ONLY.
            val uploadCandidates = persistence.messageDao.getGatewayUploadCandidates(now)
                .filter { msg ->
                    msg.kind == MessageKind.SOS ||
                        msg.kind == MessageKind.RESOURCE ||
                        msg.encrypted ||
                        msg.kind == MessageKind.ACK
                }
            for (msg in uploadCandidates) {
                val envelope = MessageEnvelope(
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
                    hopsRemaining = msg.hopBudget
                )
                val payload = WireCodec.json.encodeToString(MessageEnvelope.serializer(), envelope)
                if (postJson("$baseUrl/v1/messages", payload, settings.gatewayToken)) {
                    uploadedMessages++
                }
            }

            // 2. Upload verified receipts idempotently.
            val receipts = persistence.receiptDao.getVerifiedReceiptsOnce()
            for (r in receipts) {
                val dto = GatewayReceiptDto(
                    receiptId = r.receiptId,
                    targetMessageId = r.targetMessageId,
                    recipientId = r.recipientId,
                    signature = r.signature,
                    timestamp = r.timestamp
                )
                val payload = WireCodec.json.encodeToString(GatewayReceiptDto.serializer(), dto)
                if (postJson("$baseUrl/v1/receipts", payload, settings.gatewayToken)) {
                    uploadedReceipts++
                }
            }

            // 3. Fetch inbox items since cursor and verify through MeshEngine.
            val inboxUrl = "$baseUrl/v1/inbox?cursor=${settings.lastGatewayCursor}"
            val inboxRaw = getJson(inboxUrl, settings.gatewayToken)
            if (inboxRaw != null) {
                val inbox = WireCodec.json.decodeFromString(GatewayInboxResponse.serializer(), inboxRaw)
                for (env in inbox.messages) {
                    if (meshEngine.ingestExternalEnvelope(env)) {
                        downloadedMessages++
                    }
                }
                if (inbox.nextCursor.isNotBlank()) {
                    settingsStore.setLastGatewayCursor(inbox.nextCursor)
                }
            }

            // 4. Fetch dated, attributed resource records.
            val resourcesRaw = getJson("$baseUrl/v1/resources", settings.gatewayToken)
            if (resourcesRaw != null) {
                val resources = WireCodec.json.decodeFromString(GatewayResourcesResponse.serializer(), resourcesRaw)
                for (env in resources.resources) {
                    if (meshEngine.ingestExternalEnvelope(env)) {
                        downloadedResources++
                    }
                }
            }

            GatewaySyncSummary(
                uploadedMessages = uploadedMessages,
                uploadedReceipts = uploadedReceipts,
                downloadedMessages = downloadedMessages,
                downloadedResources = downloadedResources
            )
        } catch (e: Exception) {
            GatewaySyncSummary(
                uploadedMessages = uploadedMessages,
                uploadedReceipts = uploadedReceipts,
                downloadedMessages = downloadedMessages,
                downloadedResources = downloadedResources,
                error = e.message ?: "Gateway sync failed"
            )
        }
    }

    private fun postJson(urlStr: String, body: String, token: String): Boolean {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8000
            readTimeout = 8000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(body) }
            conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
    }

    private fun getJson(urlStr: String, token: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
