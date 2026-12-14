package com.jarvis.android.core.settings

import android.content.Context
import com.jarvis.android.core.voice.ElevenLabsVoices
import java.time.YearMonth

/**
 * Proveedores de nube gratuitos soportados.
 * Todos hablan el mismo contrato OpenAI-compatible (`/chat/completions`).
 */
enum class CloudKey(
    val label: String,
    internal val prefKey: String,
) {
    OPENROUTER("OpenRouter (modelos :free)", "api_key_openrouter"),
    GROQ("Groq", "api_key_groq"),
    HUGGINGFACE("Hugging Face", "api_key_huggingface"),
    KIMI("Kimi / Moonshot", "api_key_kimi"),
    GLM("GLM / Zhipu", "api_key_glm"),
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_settings", Context.MODE_PRIVATE)

    var selectedModelId: String?
        get() = prefs.getString(KEY_MODEL, null)
        set(value) { prefs.edit().putString(KEY_MODEL, value).apply() }

    var systemPrompt: String
        get() = prefs.getString(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT) ?: DEFAULT_SYSTEM_PROMPT
        set(value) { prefs.edit().putString(KEY_SYSTEM_PROMPT, value).apply() }

    /** Prompt usado solo cuando la respuesta se genera en la nube. */
    var cloudSystemPrompt: String
        get() = prefs.getString(KEY_CLOUD_SYSTEM_PROMPT, DEFAULT_CLOUD_SYSTEM_PROMPT)
            ?: DEFAULT_CLOUD_SYSTEM_PROMPT
        set(value) { prefs.edit().putString(KEY_CLOUD_SYSTEM_PROMPT, value).apply() }

    var temperature: Float
        get() = prefs.getFloat(KEY_TEMP, 0.7f)
        set(value) { prefs.edit().putFloat(KEY_TEMP, value).apply() }

    var maxTokens: Int
        get() = prefs.getInt(KEY_MAX_TOKENS, 384)
        set(value) { prefs.edit().putInt(KEY_MAX_TOKENS, value).apply() }

    var voiceEnabled: Boolean
        get() = prefs.getBoolean(KEY_VOICE, true)
        set(value) { prefs.edit().putBoolean(KEY_VOICE, value).apply() }

    var useLlmForChat: Boolean
        get() = prefs.getBoolean(KEY_USE_LLM, true)
        set(value) { prefs.edit().putBoolean(KEY_USE_LLM, value).apply() }

    var useCloudMode: Boolean
        get() = prefs.getBoolean(KEY_USE_CLOUD, false)
        set(value) { prefs.edit().putBoolean(KEY_USE_CLOUD, value).apply() }

    /** F6: usar el bucle de agente con herramientas sobre el proveedor de nube. */
    var agentEnabled: Boolean
        get() = prefs.getBoolean(KEY_AGENT_ENABLED, false)
        set(value) { prefs.edit().putBoolean(KEY_AGENT_ENABLED, value).apply() }

    /** F5: URL base de Home Assistant, por ejemplo http://192.168.0.10:8123 */
    var homeAssistantUrl: String
        get() = prefs.getString(KEY_HOME_URL, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_HOME_URL, value.trim().trimEnd('/').take(300)).apply()
        }

    /**
     * Modo privado: no se envía el historial al proveedor, solo el prompt actual.
     * No evita que el proveedor reciba el texto actual ni cambia sus políticas.
     */
    var cloudPrivateMode: Boolean
        get() = prefs.getBoolean(KEY_CLOUD_PRIVATE, false)
        set(value) { prefs.edit().putBoolean(KEY_CLOUD_PRIVATE, value).apply() }

    var useCloudVoice: Boolean
        get() = prefs.getBoolean(KEY_USE_CLOUD_VOICE, false)
        set(value) { prefs.edit().putBoolean(KEY_USE_CLOUD_VOICE, value).apply() }

    var cloudVoiceProvider: String
        get() = prefs.getString(KEY_CLOUD_VOICE_PROVIDER, "ElevenLabs") ?: "ElevenLabs"
        set(value) { prefs.edit().putString(KEY_CLOUD_VOICE_PROVIDER, value).apply() }

    var elevenLabsApiKey: String
        get() = prefs.getString(KEY_ELEVENLABS_KEY, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_ELEVENLABS_KEY, value.trim()).apply() }

    var elevenLabsVoiceId: String
        get() = prefs.getString(KEY_ELEVENLABS_VOICE, ElevenLabsVoices.DEFAULT_VOICE_ID)
            ?: ElevenLabsVoices.DEFAULT_VOICE_ID
        set(value) {
            prefs.edit()
                .putString(KEY_ELEVENLABS_VOICE, value.trim().ifBlank { ElevenLabsVoices.DEFAULT_VOICE_ID })
                .apply()
        }

    var elevenLabsUsageMonth: String
        get() = prefs.getString(KEY_ELEVENLABS_MONTH, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_ELEVENLABS_MONTH, value).apply() }

    var elevenLabsCharsUsed: Int
        get() = prefs.getInt(KEY_ELEVENLABS_USED, 0)
        set(value) { prefs.edit().putInt(KEY_ELEVENLABS_USED, value.coerceAtLeast(0)).apply() }

    var localTimeoutMs: Long
        get() = prefs.getLong(KEY_LOCAL_TIMEOUT_MS, 25_000L)
        set(value) { prefs.edit().putLong(KEY_LOCAL_TIMEOUT_MS, value.coerceIn(5_000L, 120_000L)).apply() }

    var localModelLoadTimeoutMs: Long
        get() = prefs.getLong(KEY_LOCAL_LOAD_TIMEOUT_MS, 90_000L)
        set(value) { prefs.edit().putLong(KEY_LOCAL_LOAD_TIMEOUT_MS, value.coerceIn(10_000L, 300_000L)).apply() }

    var cloudTimeoutMs: Long
        get() = prefs.getLong(KEY_CLOUD_TIMEOUT_MS, 110_000L)
        set(value) { prefs.edit().putLong(KEY_CLOUD_TIMEOUT_MS, value.coerceIn(10_000L, 180_000L)).apply() }

    var addressAs: String
        get() = prefs.getString(KEY_ADDRESS_AS, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_ADDRESS_AS, value.trim().take(30)).apply() }

    fun apiKeyFor(key: CloudKey): String = prefs.getString(key.prefKey, "").orEmpty()

    fun setApiKey(key: CloudKey, value: String) {
        prefs.edit().putString(key.prefKey, value.trim()).apply()
    }

    fun configuredCloudKeys(): List<CloudKey> =
        CloudKey.entries.filter { apiKeyFor(it).isNotBlank() }

    fun elevenLabsRemaining(now: YearMonth = YearMonth.now()): Int {
        resetElevenLabsUsageIfNeeded(now)
        return (ELEVENLABS_FREE_QUOTA - elevenLabsCharsUsed).coerceAtLeast(0)
    }

    fun registerElevenLabsUsage(chars: Int, now: YearMonth = YearMonth.now()) {
        if (chars <= 0) return
        resetElevenLabsUsageIfNeeded(now)
        elevenLabsCharsUsed = elevenLabsCharsUsed + chars
    }

    private fun resetElevenLabsUsageIfNeeded(now: YearMonth) {
        val current = now.toString()
        if (elevenLabsUsageMonth != current) {
            elevenLabsUsageMonth = current
            elevenLabsCharsUsed = 0
        }
    }

    companion object {
        const val ELEVENLABS_FREE_QUOTA = 10_000

        private const val KEY_MODEL = "selected_model_id"
        private const val KEY_ADDRESS_AS = "address_as"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_CLOUD_SYSTEM_PROMPT = "cloud_system_prompt"
        private const val KEY_TEMP = "temperature"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_VOICE = "voice_enabled"
        private const val KEY_USE_LLM = "use_llm_for_chat"
        private const val KEY_USE_CLOUD = "use_cloud_mode"
        private const val KEY_AGENT_ENABLED = "agent_enabled"
        private const val KEY_HOME_URL = "home_assistant_url"
        private const val KEY_CLOUD_PRIVATE = "cloud_private_mode"
        private const val KEY_USE_CLOUD_VOICE = "use_cloud_voice"
        private const val KEY_CLOUD_VOICE_PROVIDER = "cloud_voice_provider"
        private const val KEY_ELEVENLABS_KEY = "elevenlabs_api_key"
        private const val KEY_ELEVENLABS_VOICE = "elevenlabs_voice_id"
        private const val KEY_ELEVENLABS_MONTH = "elevenlabs_usage_month"
        private const val KEY_ELEVENLABS_USED = "elevenlabs_chars_used"
        private const val KEY_LOCAL_TIMEOUT_MS = "local_timeout_ms"
        private const val KEY_LOCAL_LOAD_TIMEOUT_MS = "local_model_load_timeout_ms"
        private const val KEY_CLOUD_TIMEOUT_MS = "cloud_timeout_ms"

        const val DEFAULT_SYSTEM_PROMPT = """Eres Jarvis, un asistente personal que corre 100% en el teléfono del usuario.
Responde en español de forma clara, breve y honesta.
No inventes capacidades ni acciones que no hayas realizado.
Si necesitas usar una herramienta local, responde SOLO con una llamada en este formato exacto:
[[tool:nombre_herramienta|{"arg":"valor"}]]
Si no necesitas herramienta, responde normalmente.
Herramientas disponibles: get_time, get_date, get_device_info, get_battery, calculator(expression), memory_save(text), memory_search(query), note_save(text), notes_list()."""

        const val DEFAULT_CLOUD_SYSTEM_PROMPT = """Eres Jarvis, un asistente personal híbrido. Esta respuesta se está generando en la nube porque el usuario activó el Modo Nube o porque la consulta es compleja.
Respondé en español claro, breve y honesto.
No inventes acciones. En el chat normal no podés controlar luces, televisores, apps, llamadas, alarmas ni el teléfono. Si el usuario activó el Modo Agente y hay herramientas disponibles, el sistema te lo indicará con instrucciones específicas.
No digas que buscaste en Internet si no tenés una herramienta para hacerlo. Si no sabés algo o podés estar desactualizado, aclaralo.
No reveles claves ni datos internos de configuración."""
    }
}
