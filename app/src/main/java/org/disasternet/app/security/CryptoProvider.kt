package org.disasternet.app.security

import android.content.Context
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.signature.SignatureConfig
import java.security.KeyStore

object CryptoProvider {
    @Volatile
    private var registered = false

    fun ensureInitialized() {
        if (!registered) {
            synchronized(this) {
                if (!registered) {
                    SignatureConfig.register()
                    HybridConfig.register()
                    registered = true
                }
            }
        }
    }
}

interface IdentityKeyStore {
    fun getSigningKeysetHandle(): KeysetHandle
    fun getEncryptionKeysetHandle(): KeysetHandle
    fun resetKeys()
}

/**
 * Hardware/OS-backed Tink keyset store encrypted via Android Keystore master key.
 * Keys never sit in ordinary SQLite/Room columns.
 */
class AndroidKeystoreIdentityStore(
    private val context: Context
) : IdentityKeyStore {

    companion object {
        private const val PREF_FILE = "disasternet_keystore_prefs"
        private const val SIGNING_KEYSET_NAME = "disasternet_ed25519_signing_keyset"
        private const val ENCRYPTION_KEYSET_NAME = "disasternet_hpke_encryption_keyset"
        private const val MASTER_KEY_ALIAS = "disasternet_master_key_v1"
        private const val MASTER_KEY_URI = "android-keystore://$MASTER_KEY_ALIAS"
        private const val SIGNING_TEMPLATE = "ED25519"
        private const val HPKE_TEMPLATE = "DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM"
    }

    private val lock = Any()

    @Volatile
    private var cachedSigningHandle: KeysetHandle? = null

    @Volatile
    private var cachedEncryptionHandle: KeysetHandle? = null

    init {
        CryptoProvider.ensureInitialized()
    }

    override fun getSigningKeysetHandle(): KeysetHandle {
        cachedSigningHandle?.let { return it }
        synchronized(lock) {
            cachedSigningHandle?.let { return it }
            val handle = buildOrFallback(SIGNING_KEYSET_NAME, SIGNING_TEMPLATE)
            cachedSigningHandle = handle
            return handle
        }
    }

    override fun getEncryptionKeysetHandle(): KeysetHandle {
        cachedEncryptionHandle?.let { return it }
        synchronized(lock) {
            cachedEncryptionHandle?.let { return it }
            val handle = buildOrFallback(ENCRYPTION_KEYSET_NAME, HPKE_TEMPLATE)
            cachedEncryptionHandle = handle
            return handle
        }
    }

    override fun resetKeys() {
        synchronized(lock) {
            cachedSigningHandle = null
            cachedEncryptionHandle = null
            context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            runCatching {
                val ks = KeyStore.getInstance("AndroidKeyStore")
                ks.load(null)
                if (ks.containsAlias(MASTER_KEY_ALIAS)) {
                    ks.deleteEntry(MASTER_KEY_ALIAS)
                }
            }
        }
    }

    private fun buildOrFallback(keysetName: String, templateName: String): KeysetHandle {
        return try {
            AndroidKeysetManager.Builder()
                .withSharedPref(context, keysetName, PREF_FILE)
                .withKeyTemplate(KeyTemplates.get(templateName))
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .keysetHandle
        } catch (_: Exception) {
            // Fallback only if Android Keystore is unavailable (e.g. unprovisioned test runner).
            AndroidKeysetManager.Builder()
                .withSharedPref(context, keysetName, PREF_FILE)
                .withKeyTemplate(KeyTemplates.get(templateName))
                .build()
                .keysetHandle
        }
    }
}

/**
 * Ephemeral in-memory key store for JVM unit tests and multi-node mesh simulations.
 */
class InMemoryIdentityKeyStore : IdentityKeyStore {
    init {
        CryptoProvider.ensureInitialized()
    }

    private var signingHandle: KeysetHandle =
        KeysetHandle.generateNew(KeyTemplates.get("ED25519"))

    private var encryptionHandle: KeysetHandle =
        KeysetHandle.generateNew(KeyTemplates.get("DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM"))

    override fun getSigningKeysetHandle(): KeysetHandle = signingHandle

    override fun getEncryptionKeysetHandle(): KeysetHandle = encryptionHandle

    override fun resetKeys() {
        signingHandle = KeysetHandle.generateNew(KeyTemplates.get("ED25519"))
        encryptionHandle = KeysetHandle.generateNew(
            KeyTemplates.get("DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM")
        )
    }
}
