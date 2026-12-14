package com.jarvis.android.core.devices

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cifra los mensajes entre dispositivos emparejados con AES-256-GCM.
 * La clave se deriva con SHA-256 del secreto aleatorio que se intercambia una
 * sola vez durante el emparejamiento.
 */
internal object DeviceCrypto {

    fun encrypt(secret: String, plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyFor(secret))
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(secret: String, payload: String): String? = runCatching {
        val combined = Base64.decode(payload, Base64.NO_WRAP)
        require(combined.size > 2) { "payload vacío" }
        val ivSize = combined[0].toInt()
        require(ivSize in 12..16 && combined.size > 1 + ivSize) { "IV inválido" }
        val iv = combined.copyOfRange(1, 1 + ivSize)
        val encrypted = combined.copyOfRange(1 + ivSize, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyFor(secret), GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    fun randomSecret(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun keyFor(secret: String): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
}
