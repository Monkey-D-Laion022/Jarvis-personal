package com.jarvis.android.core.ai.providers

import android.content.Context
import android.content.SharedPreferences

/**
 * Almacenamiento mínimo de strings. Permite probar estado y claves sin Android.
 */
interface KeyValueStore {
    fun read(key: String): String?
    fun write(key: String, value: String)
    fun remove(key: String)
}

class SharedPrefsKeyValueStore(
    private val prefs: SharedPreferences,
) : KeyValueStore {
    override fun read(key: String): String? = prefs.getString(key, null)

    override fun write(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    companion object {
        fun create(context: Context, prefsName: String): SharedPrefsKeyValueStore =
            SharedPrefsKeyValueStore(
                context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
            )
    }
}

/** Implementación en memoria para pruebas unitarias. */
class InMemoryKeyValueStore : KeyValueStore {
    private val values = mutableMapOf<String, String>()

    override fun read(key: String): String? = values[key]

    override fun write(key: String, value: String) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }
}
