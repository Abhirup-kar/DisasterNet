package org.disasternet.app

import org.disasternet.app.domain.model.MessageEnvelope
import org.disasternet.app.domain.model.MessageKind
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.security.IdentityManager
import org.disasternet.app.security.InMemoryIdentityKeyStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class SecurityCryptoTest {

    @Test
    fun signedEnvelopeSurvivesHopDecrementButRejectsTamperingAndImpersonation() {
        val alice = IdentityManager(InMemoryIdentityKeyStore())
        val bob = IdentityManager(InMemoryIdentityKeyStore())

        val now = 1_795_755_600_000L
        val unsigned = MessageEnvelope(
            id = "msg-1",
            senderId = alice.getPeerId(),
            senderSigningKey = alice.getSigningPublicKeyBase64(),
            recipientId = bob.getPeerId(),
            kind = MessageKind.CHAT,
            createdAt = now,
            expiresAt = now + 3_600_000L,
            priority = 10,
            body = "ciphertext",
            encrypted = true,
            hopsRemaining = 5
        )
        val signed = alice.signEnvelope(unsigned)
        assertTrue(IdentityManager.verifyEnvelope(signed))

        // Routing field hopsRemaining can be decremented without invalidating the signature.
        val relayed = signed.copy(hopsRemaining = 3)
        assertTrue(IdentityManager.verifyEnvelope(relayed))

        // Immutable field tampering must fail verification.
        assertFalse(IdentityManager.verifyEnvelope(signed.copy(body = "tampered")))
        assertFalse(IdentityManager.verifyEnvelope(signed.copy(recipientId = "other")))
        assertFalse(IdentityManager.verifyEnvelope(signed.copy(expiresAt = now + 999_999_999L)))

        // Impersonation: mismatched senderId vs senderSigningKey must fail.
        assertFalse(IdentityManager.verifyEnvelope(signed.copy(senderId = bob.getPeerId())))
    }

    @Test
    fun hpkeEncryptionBlocksIntermediateRelaysAndContextTransplantation() {
        val alice = IdentityManager(InMemoryIdentityKeyStore())
        val relay = IdentityManager(InMemoryIdentityKeyStore())
        val carol = IdentityManager(InMemoryIdentityKeyStore())

        val msgId = "secret-msg-42"
        val context = IdentityManager.associatedContext(alice.getPeerId(), carol.getPeerId(), msgId)
        val plaintext = "Meet at Main Building shelter".toByteArray(StandardCharsets.UTF_8)

        val ciphertext = alice.encryptForPeer(
            recipientEncryptionKeyBase64 = carol.getEncryptionPublicKeyBase64(),
            plaintext = plaintext,
            associatedContext = context
        )

        // Relay cannot decrypt ciphertext.
        assertNull(relay.decryptFromPeer(ciphertext, context))

        // Carol decrypts with matching context.
        val decrypted = carol.decryptFromPeer(ciphertext, context)
        assertArrayEquals(plaintext, decrypted)

        // Ciphertext bound to wrong messageId/recipient context must fail decryption.
        val wrongContext = IdentityManager.associatedContext(alice.getPeerId(), carol.getPeerId(), "other-id")
        assertNull(carol.decryptFromPeer(ciphertext, wrongContext))
    }

    @Test
    fun handshakeAndCustodyAckSignaturesVerifyAndRejectTamper() {
        val alice = IdentityManager(InMemoryIdentityKeyStore())
        val handshake = alice.signHandshake(ProtocolConstants.PROTOCOL_VERSION, "AlicePhone", 1_795_755_600_000L)
        assertTrue(IdentityManager.verifyHandshake(handshake))
        assertFalse(IdentityManager.verifyHandshake(handshake.copy(alias = "EvePhone")))

        val custody = alice.signCustodyAck("msg-9", 1_795_755_601_000L)
        assertTrue(IdentityManager.verifyCustodyAck(custody))
        assertFalse(IdentityManager.verifyCustodyAck(custody.copy(messageId = "msg-10")))
        assertEquals(14, alice.getShortVerificationCode().length)
    }
}
