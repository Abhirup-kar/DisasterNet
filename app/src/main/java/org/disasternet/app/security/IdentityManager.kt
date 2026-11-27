package org.disasternet.app.security

import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.PublicKeySign
import com.google.crypto.tink.PublicKeyVerify
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkProtoKeysetFormat
import org.disasternet.app.domain.model.MessageEnvelope
import org.disasternet.app.domain.model.WireFrame
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

class IdentityManager(
    private val keyStore: IdentityKeyStore
) {
    init {
        CryptoProvider.ensureInitialized()
    }

    fun getPeerId(): String = derivePeerId(getSigningPublicKeyBytes())

    fun getSigningPublicKeyBase64(): String =
        Base64.getEncoder().encodeToString(getSigningPublicKeyBytes())

    fun getEncryptionPublicKeyBase64(): String =
        Base64.getEncoder().encodeToString(getEncryptionPublicKeyBytes())

    fun getShortVerificationCode(): String =
        deriveShortCode(getSigningPublicKeyBase64(), getEncryptionPublicKeyBase64())

    fun buildVerificationUri(alias: String): String {
        val encodedAlias = URLEncoder.encode(alias, StandardCharsets.UTF_8.name())
        val sigKey = URLEncoder.encode(getSigningPublicKeyBase64(), StandardCharsets.UTF_8.name())
        val encKey = URLEncoder.encode(getEncryptionPublicKeyBase64(), StandardCharsets.UTF_8.name())
        return "disasternet://peer/v1?p=${getPeerId()}&a=$encodedAlias&s=$sigKey&e=$encKey"
    }

    fun resetIdentity() {
        keyStore.resetKeys()
    }

    fun signBytes(data: ByteArray): String {
        val signer = keyStore.getSigningKeysetHandle()
            .getPrimitive(RegistryConfiguration.get(), PublicKeySign::class.java)
        val sig = signer.sign(data)
        return Base64.getEncoder().encodeToString(sig)
    }

    fun signEnvelope(unsigned: MessageEnvelope): MessageEnvelope {
        val signature = signBytes(unsigned.canonicalImmutableBytes())
        return unsigned.copy(signature = signature)
    }

    fun signHandshake(
        protocolVersion: Int,
        alias: String,
        timestamp: Long
    ): WireFrame.Handshake {
        val peerId = getPeerId()
        val sigKey = getSigningPublicKeyBase64()
        val encKey = getEncryptionPublicKeyBase64()
        val payloadBytes = canonicalHandshakeBytes(
            protocolVersion = protocolVersion,
            peerId = peerId,
            alias = alias,
            signingPublicKey = sigKey,
            encryptionPublicKey = encKey,
            timestamp = timestamp
        )
        val sig = signBytes(payloadBytes)
        return WireFrame.Handshake(
            protocolVersion = protocolVersion,
            peerId = peerId,
            alias = alias,
            signingPublicKey = sigKey,
            encryptionPublicKey = encKey,
            timestamp = timestamp,
            signature = sig
        )
    }

    fun signCustodyAck(messageId: String, timestamp: Long): WireFrame.CustodyAck {
        val peerId = getPeerId()
        val sigKey = getSigningPublicKeyBase64()
        val payload = canonicalCustodyAckBytes(messageId, peerId, sigKey, timestamp)
        return WireFrame.CustodyAck(
            messageId = messageId,
            custodianPeerId = peerId,
            custodianSigningKey = sigKey,
            timestamp = timestamp,
            signature = signBytes(payload)
        )
    }

    fun encryptForPeer(
        recipientEncryptionKeyBase64: String,
        plaintext: ByteArray,
        associatedContext: ByteArray
    ): String {
        val pubBytes = Base64.getDecoder().decode(recipientEncryptionKeyBase64)
        val pubHandle = TinkProtoKeysetFormat.parseKeysetWithoutSecret(pubBytes)
        val hybridEncrypt = pubHandle.getPrimitive(RegistryConfiguration.get(), HybridEncrypt::class.java)
        val ciphertext = hybridEncrypt.encrypt(plaintext, associatedContext)
        return Base64.getEncoder().encodeToString(ciphertext)
    }

    fun decryptFromPeer(
        ciphertextBase64: String,
        associatedContext: ByteArray
    ): ByteArray? = runCatching {
        val ciphertext = Base64.getDecoder().decode(ciphertextBase64)
        val hybridDecrypt = keyStore.getEncryptionKeysetHandle()
            .getPrimitive(RegistryConfiguration.get(), HybridDecrypt::class.java)
        hybridDecrypt.decrypt(ciphertext, associatedContext)
    }.getOrNull()

    private fun getSigningPublicKeyBytes(): ByteArray {
        val pubHandle = keyStore.getSigningKeysetHandle().publicKeysetHandle
        return TinkProtoKeysetFormat.serializeKeysetWithoutSecret(pubHandle)
    }

    private fun getEncryptionPublicKeyBytes(): ByteArray {
        val pubHandle = keyStore.getEncryptionKeysetHandle().publicKeysetHandle
        return TinkProtoKeysetFormat.serializeKeysetWithoutSecret(pubHandle)
    }

    companion object {
        fun derivePeerId(signingPublicKeyBytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(signingPublicKeyBytes)
            return digest.take(16).joinToString("") { "%02x".format(it) }
        }

        fun deriveShortCode(signingKeyBase64: String, encryptionKeyBase64: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(signingKeyBase64.toByteArray(StandardCharsets.UTF_8))
            md.update(byteArrayOf(0x00))
            md.update(encryptionKeyBase64.toByteArray(StandardCharsets.UTF_8))
            val digest = md.digest()
            val hex = digest.take(6).joinToString("") { "%02X".format(it) }
            return "${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}"
        }

        fun associatedContext(senderId: String, recipientId: String, messageId: String): ByteArray =
            "disasternet:v1:$senderId:$recipientId:$messageId".toByteArray(StandardCharsets.UTF_8)

        fun verifyBytes(
            signingPublicKeyBase64: String,
            expectedPeerId: String,
            data: ByteArray,
            signatureBase64: String
        ): Boolean = runCatching {
            CryptoProvider.ensureInitialized()
            val keyBytes = Base64.getDecoder().decode(signingPublicKeyBase64)
            if (derivePeerId(keyBytes) != expectedPeerId) return false
            val pubHandle = TinkProtoKeysetFormat.parseKeysetWithoutSecret(keyBytes)
            val verifier = pubHandle.getPrimitive(RegistryConfiguration.get(), PublicKeyVerify::class.java)
            val sigBytes = Base64.getDecoder().decode(signatureBase64)
            verifier.verify(sigBytes, data)
            true
        }.getOrDefault(false)

        fun verifyEnvelope(envelope: MessageEnvelope): Boolean {
            return verifyBytes(
                signingPublicKeyBase64 = envelope.senderSigningKey,
                expectedPeerId = envelope.senderId,
                data = envelope.canonicalImmutableBytes(),
                signatureBase64 = envelope.signature
            )
        }

        fun verifyHandshake(handshake: WireFrame.Handshake): Boolean {
            val bytes = canonicalHandshakeBytes(
                protocolVersion = handshake.protocolVersion,
                peerId = handshake.peerId,
                alias = handshake.alias,
                signingPublicKey = handshake.signingPublicKey,
                encryptionPublicKey = handshake.encryptionPublicKey,
                timestamp = handshake.timestamp
            )
            return verifyBytes(
                signingPublicKeyBase64 = handshake.signingPublicKey,
                expectedPeerId = handshake.peerId,
                data = bytes,
                signatureBase64 = handshake.signature
            )
        }

        fun verifyCustodyAck(ack: WireFrame.CustodyAck): Boolean {
            val bytes = canonicalCustodyAckBytes(
                messageId = ack.messageId,
                custodianPeerId = ack.custodianPeerId,
                custodianSigningKey = ack.custodianSigningKey,
                timestamp = ack.timestamp
            )
            return verifyBytes(
                signingPublicKeyBase64 = ack.custodianSigningKey,
                expectedPeerId = ack.custodianPeerId,
                data = bytes,
                signatureBase64 = ack.signature
            )
        }

        private fun canonicalHandshakeBytes(
            protocolVersion: Int,
            peerId: String,
            alias: String,
            signingPublicKey: String,
            encryptionPublicKey: String,
            timestamp: Long
        ): ByteArray {
            val baos = ByteArrayOutputStream()
            val out = DataOutputStream(baos)
            out.writeInt(protocolVersion)
            writeString(out, peerId)
            writeString(out, alias)
            writeString(out, signingPublicKey)
            writeString(out, encryptionPublicKey)
            out.writeLong(timestamp)
            out.flush()
            return baos.toByteArray()
        }

        private fun canonicalCustodyAckBytes(
            messageId: String,
            custodianPeerId: String,
            custodianSigningKey: String,
            timestamp: Long
        ): ByteArray {
            val baos = ByteArrayOutputStream()
            val out = DataOutputStream(baos)
            writeString(out, "CUSTODY_ACK")
            writeString(out, messageId)
            writeString(out, custodianPeerId)
            writeString(out, custodianSigningKey)
            out.writeLong(timestamp)
            out.flush()
            return baos.toByteArray()
        }

        private fun writeString(out: DataOutputStream, value: String) {
            val bytes = value.toByteArray(StandardCharsets.UTF_8)
            out.writeInt(bytes.size)
            out.write(bytes)
        }
    }
}
