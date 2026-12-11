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
    /** Prompt usado solo cuando la respuesta se genera en la nube. */
    var cloudSystemPrompt: String
        get() = prefs.getString(KEY_CLOUD_SYSTEM_PROMPT, DEFAULT_CLOUD_SYSTEM_PROMPT)
            ?: DEFAULT_CLOUD_SYSTEM_PROMPT
        set(value) { prefs.edit().putString(KEY_CLOUD_SYSTEM_PROMPT, value).apply() }

    /**
     * Si está activo, todo lo que no sea un comando determinista se manda primero
     * a la nube. Si está apagado, Jarvis intenta el modelo local primero.
     */
    var useCloudMode: Boolean
        get() = prefs.getBoolean(KEY_USE_CLOUD, false)
        set(value) { prefs.edit().putBoolean(KEY_USE_CLOUD, value).apply() }

    /** Voz en la nube (ElevenLabs). Si falla, se usa el TTS nativo de Android. */
    var useCloudVoice: Boolean
        get() = prefs.getBoolean(KEY_USE_CLOUD_VOICE, false)
        set(value) { prefs.edit().putBoolean(KEY_USE_CLOUD_VOICE, value).apply() }

    /** Hoy solo "ElevenLabs"; queda abierto para otros proveedores TTS. */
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

    /**
     * Cuota gratuita de ElevenLabs: 10.000 créditos/caracteres por mes.
     * Llevamos un contador local aproximado para avisar antes de pasarse.
     * (No es una verdad absoluta: ElevenLabs también cuenta desde su lado.)
     */
    var elevenLabsUsageMonth: String
        get() = prefs.getString(KEY_ELEVENLABS_MONTH, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_ELEVENLABS_MONTH, value).apply() }

    var elevenLabsCharsUsed: Int
        get() = prefs.getInt(KEY_ELEVENLABS_USED, 0)
        set(value) { prefs.edit().putInt(KEY_ELEVENLABS_USED, value.coerceAtLeast(0)).apply() }

    /** Tiempo máximo que esperamos la generación del modelo local antes de probar la nube. */
    var localTimeoutMs: Long
        get() = prefs.getLong(KEY_LOCAL_TIMEOUT_MS, 25_000L)
        set(value) { prefs.edit().putLong(KEY_LOCAL_TIMEOUT_MS, value.coerceIn(5_000L, 120_000L)).apply() }

    /**
     * Cargar un GGUF en memoria puede tardar bastante más que generar.
     * Le damos su propio presupuesto para no abortar la primera consulta local.
     */
    var localModelLoadTimeoutMs: Long
        get() = prefs.getLong(KEY_LOCAL_LOAD_TIMEOUT_MS, 90_000L)
        set(value) { prefs.edit().putLong(KEY_LOCAL_LOAD_TIMEOUT_MS, value.coerceIn(10_000L, 300_000L)).apply() }

    /** Tiempo máximo total para toda la cadena de proveedores de nube. */
    var cloudTimeoutMs: Long
        get() = prefs.getLong(KEY_CLOUD_TIMEOUT_MS, 110_000L)
        set(value) { prefs.edit().putLong(KEY_CLOUD_TIMEOUT_MS, value.coerceIn(10_000L, 180_000L)).apply() }

        set(value) { prefs.edit().putString(KEY_ADDRESS_AS, value.trim().take(30)).apply() }

    fun apiKeyFor(key: CloudKey): String = prefs.getString(key.prefKey, "").orEmpty()

    fun setApiKey(key: CloudKey, value: String) {
        prefs.edit().putString(key.prefKey, value.trim()).apply()
    }

    fun configuredCloudKeys(): List<CloudKey> =
        CloudKey.entries.filter { apiKeyFor(it).isNotBlank() }

    /**
     * Devuelve los caracteres que quedan este mes. Si cambió el mes, reinicia
     * el contador local automáticamente.
     */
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
        const val ELEVENLABS_FREE_QUOTA = 10_000

        private const val KEY_CLOUD_SYSTEM_PROMPT = "cloud_system_prompt"
        private const val KEY_USE_CLOUD = "use_cloud_mode"
        private const val KEY_USE_CLOUD_VOICE = "use_cloud_voice"
        private const val KEY_CLOUD_VOICE_PROVIDER = "cloud_voice_provider"
        private const val KEY_ELEVENLABS_KEY = "elevenlabs_api_key"
        private const val KEY_ELEVENLABS_VOICE = "elevenlabs_voice_id"
        private const val KEY_ELEVENLABS_MONTH = "elevenlabs_usage_month"
        private const val KEY_ELEVENLABS_USED = "elevenlabs_chars_used"
        private const val KEY_LOCAL_TIMEOUT_MS = "local_timeout_ms"
        private const val KEY_LOCAL_LOAD_TIMEOUT_MS = "local_model_load_timeout_ms"
        private const val KEY_CLOUD_TIMEOUT_MS = "cloud_timeout_ms"

Herramientas disponibles: get_time, get_date, get_device_info, get_battery, calculator(expression), memory_save(text), memory_search(query), note_save(text), notes_list()."""

        const val DEFAULT_CLOUD_SYSTEM_PROMPT = """Eres Jarvis, un asistente personal híbrido. Esta respuesta se está generando en la nube porque el usuario activó el Modo Nube o porque la consulta es compleja.
Respondé en español claro, breve y honesto.
No inventes acciones: no podés controlar luces, televisores, apps, llamadas, alarmas ni el teléfono. Si te lo piden, decilo.
No digas que buscaste en Internet si no tenés una herramienta para hacerlo. Si no sabés algo o podés estar desactualizado, aclaralo.
No reveles claves ni datos internos de configuración."""
