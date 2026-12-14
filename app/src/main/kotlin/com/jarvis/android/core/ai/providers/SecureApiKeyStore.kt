package com.jarvis.android.core.ai.providers

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra textos cortos (API Keys) con una clave AES-256-GCM del Android Keystore.
 * El Keystore no exporta la clave: solo esta app puede descifrar sus propios blobs.
 */
interface SecretCipher {
    fun encrypt(plain: String): String
    fun decrypt(blob: String): String?
}

class KeystoreSecretCipher(
    private val alias: String = DEFAULT_ALIAS,
) : SecretCipher {

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun decrypt(blob: String): String? = runCatching {
        val combined = Base64.decode(blob, Base64.NO_WRAP)
        require(combined.size > 2) { "blob inválido" }
        val ivSize = combined[0].toInt()
        require(ivSize in 12..16 && combined.size > 1 + ivSize) { "IV inválido" }
        val iv = combined.copyOfRange(1, 1 + ivSize)
        val encrypted = combined.copyOfRange(1 + ivSize, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val DEFAULT_ALIAS = "jarvis_api_keys_v1"
    }
}

/**
 * Guarda las claves cifradas en preferencias privadas. Nunca escribe texto plano.
 * Si el Keystore no está disponible, [put] devuelve false y la UI lo informa.
 */
class SecureApiKeyStore(
    private val store: KeyValueStore,
    private val cipher: SecretCipher,
) : ProviderKeys {

    override fun apiKeyFor(providerId: String): String {
        val blob = store.read(prefKey(providerId)) ?: return ""
        val plain = cipher.decrypt(blob)
        if (plain == null) {
            // Blob corrupto o clave del Keystore invalidada: no dejar basura.
            store.remove(prefKey(providerId))
            return ""
        }
        return plain
    }

    fun put(providerId: String, value: String): Boolean {
        val clean = value.trim()
        if (clean.isBlank()) {
            remove(providerId)
            return true
        }
        return runCatching {
            store.write(prefKey(providerId), cipher.encrypt(clean))
            true
        }.getOrDefault(false)
    }

    fun remove(providerId: String) {
        store.remove(prefKey(providerId))
    }

    fun has(providerId: String): Boolean = store.read(prefKey(providerId)) != null

    private fun prefKey(providerId: String): String = "api_key_$providerId"

    companion object {
        fun create(context: Context): SecureApiKeyStore = SecureApiKeyStore(
            SharedPrefsKeyValueStore.create(context, PREFS_NAME),
            KeystoreSecretCipher(),
        )

        private const val PREFS_NAME = "jarvis_secure_keys"
    }
}
