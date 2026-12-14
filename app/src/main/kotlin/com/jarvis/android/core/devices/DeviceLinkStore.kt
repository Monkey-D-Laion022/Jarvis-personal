package com.jarvis.android.core.devices

import android.content.Context
import android.os.Build
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.android.core.ai.providers.KeystoreSecretCipher
import com.jarvis.android.core.ai.providers.SecretCipher
import java.util.UUID

/**
 * Persistencia local de dispositivos emparejados.
 *
 * Los nombres/hosts/puertos se guardan en preferencias privadas. Los secretos
 * de sesión se guardan cifrados con una clave AES del Android Keystore.
 */
class DeviceLinkStore(
    context: Context,
    private val cipher: SecretCipher = KeystoreSecretCipher(CIPHER_ALIAS),
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val localId: String
        get() {
            val current = prefs.getString(KEY_LOCAL_ID, null)
            if (!current.isNullOrBlank()) return current
            val generated = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_LOCAL_ID, generated).apply()
            return generated
        }

    var localName: String
        get() = prefs.getString(KEY_LOCAL_NAME, null).orEmpty().ifBlank { defaultName() }
        set(value) {
            val clean = value.trim().take(40)
            prefs.edit()
                .putString(KEY_LOCAL_NAME, clean.ifBlank { defaultName() })
                .apply()
        }

    fun pairedDevices(): List<PairedDevice> {
        val raw = prefs.getString(KEY_DEVICES, null) ?: return emptyList()
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() ?: return emptyList()
        if (!root.isJsonArray) return emptyList()
        return root.asJsonArray.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val obj = element.asJsonObject
            val id = obj.string("id")
            val host = obj.string("host")
            if (id.isBlank() || host.isBlank()) return@mapNotNull null
            PairedDevice(
                id = id,
                name = obj.string("name").ifBlank { id },
                host = host,
                port = obj.int("port", DEFAULT_PORT).coerceIn(1, 65535),
                pairedAt = obj.long("pairedAt", 0L),
                lastSeenAt = obj.long("lastSeenAt", 0L),
            )
        }.sortedByDescending { it.lastSeenAt }
    }

    fun upsert(device: PairedDevice) {
        val current = pairedDevices().filterNot { it.id == device.id } + device
        val array = JsonArray()
        current.forEach { item ->
            array.add(JsonObject().apply {
                addProperty("id", item.id)
                addProperty("name", item.name)
                addProperty("host", item.host)
                addProperty("port", item.port)
                addProperty("pairedAt", item.pairedAt)
                addProperty("lastSeenAt", item.lastSeenAt)
            })
        }
        prefs.edit().putString(KEY_DEVICES, array.toString()).apply()
    }

    fun touch(id: String) {
        val device = pairedDevices().firstOrNull { it.id == id } ?: return
        upsert(device.copy(lastSeenAt = System.currentTimeMillis()))
    }

    fun remove(id: String) {
        val remaining = pairedDevices().filterNot { it.id == id }
        val array = JsonArray()
        remaining.forEach { item ->
            array.add(JsonObject().apply {
                addProperty("id", item.id)
                addProperty("name", item.name)
                addProperty("host", item.host)
                addProperty("port", item.port)
                addProperty("pairedAt", item.pairedAt)
                addProperty("lastSeenAt", item.lastSeenAt)
            })
        }
        prefs.edit()
            .putString(KEY_DEVICES, array.toString())
            .remove(secretKey(id))
            .apply()
    }

    fun secretFor(id: String): String? {
        val blob = prefs.getString(secretKey(id), null) ?: return null
        val plain = cipher.decrypt(blob)
        if (plain.isNullOrBlank()) {
            prefs.edit().remove(secretKey(id)).apply()
            return null
        }
        return plain
    }

    fun setSecret(id: String, secret: String): Boolean = runCatching {
        prefs.edit().putString(secretKey(id), cipher.encrypt(secret)).apply()
        true
    }.getOrDefault(false)

    private fun secretKey(id: String): String =
        "secret_" + id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }

    private fun defaultName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return listOf(manufacturer, model)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Jarvis Android" }
            .take(40)
    }

    private fun JsonObject.string(name: String): String = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    }.getOrDefault("")

    private fun JsonObject.int(name: String, default: Int): Int = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asInt ?: default
    }.getOrDefault(default)

    private fun JsonObject.long(name: String, default: Long): Long = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asLong ?: default
    }.getOrDefault(default)

    companion object {
        private const val PREFS_NAME = "jarvis_device_link"
        private const val KEY_LOCAL_ID = "local_id"
        private const val KEY_LOCAL_NAME = "local_name"
        private const val KEY_DEVICES = "paired_devices"
        private const val CIPHER_ALIAS = "jarvis_device_link_v1"
        const val DEFAULT_PORT = 47831
    }
}
