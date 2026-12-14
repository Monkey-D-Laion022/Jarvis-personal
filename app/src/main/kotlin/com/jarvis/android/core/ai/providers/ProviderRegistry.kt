package com.jarvis.android.core.ai.providers

import android.content.Context
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Catálogo de proveedores.
 *
 * - `assets/providers.json` es la base que viaja con la app.
 * - `providers_user.json` (en filesDir vía SharedPreferences) es la copia editable.
 * - Importar un JSON reemplaza por `id` y agrega los proveedores nuevos.
 *
 * El parseo es manual y tolerante: un JSON importado no puede romper la app.
 */
class ProviderRegistry(
    context: Context,
    private val http: OkHttpClient = defaultHttpClient(),
    private val store: KeyValueStore = SharedPrefsKeyValueStore.create(
        context.applicationContext,
        PREFS_NAME,
    ),
) : ProviderCatalog {

    private val appContext = context.applicationContext
    private val lock = Any()
    private var current: List<ProviderDef> = emptyList()

    init {
        reload()
    }

    override fun providers(): List<ProviderDef> = synchronized(lock) { current }

    override fun byId(id: String): ProviderDef? = providers().firstOrNull { it.id == id }

    fun importFromJson(json: String): ProviderImportResult {
        val clean = json.trim()
        if (clean.isBlank()) return ProviderImportResult(false, "El JSON está vacío.")
        if (clean.length > MAX_JSON_CHARS) {
            return ProviderImportResult(false, "El JSON supera el límite de ${MAX_JSON_CHARS / 1024} KB.")
        }
        val parsed = parseProviders(clean)
            .getOrElse { error ->
                return ProviderImportResult(false, "JSON inválido: ${error.message ?: "error de formato"}")
            }
        if (parsed.isEmpty()) {
            return ProviderImportResult(false, "El JSON no contiene proveedores válidos.")
        }

        val merged = merge(providers(), parsed)
        val stored = serialize(merged)
        store.write(KEY_USER_JSON, stored)
        synchronized(lock) { current = merged }
        return ProviderImportResult(
            success = true,
            message = "Importados ${parsed.size} proveedor(es). Total: ${merged.size}.",
            importedProviders = parsed.size,
        )
    }

    suspend fun importFromUrl(url: String): ProviderImportResult = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (!clean.startsWith("https://")) {
            return@withContext ProviderImportResult(false, "La URL debe empezar con https://")
        }
        runCatching {
            val request = Request.Builder().url(clean).get().build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ProviderImportResult(
                        false,
                        "El servidor respondió HTTP ${response.code}.",
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.length > MAX_JSON_CHARS) {
                    return@withContext ProviderImportResult(false, "El JSON remoto es demasiado grande.")
                }
                importFromJson(body)
            }
        }.getOrElse { error ->
            ProviderImportResult(false, "No se pudo descargar: ${error.message ?: "error de red"}")
        }
    }

    fun resetToBundled(): ProviderImportResult {
        store.remove(KEY_USER_JSON)
        reload()
        return ProviderImportResult(
            success = true,
            message = "Catálogo restaurado (${providers().size} proveedores).",
            importedProviders = providers().size,
        )
    }

    fun exportJson(): String = store.read(KEY_USER_JSON) ?: bundledJson()

    private fun reload() {
        val userJson = store.read(KEY_USER_JSON)
        val text = userJson ?: bundledJson()
        val parsed = parseProviders(text)
        val fallback = if (userJson != null) {
            parseProviders(bundledJson()).getOrDefault(emptyList())
        } else {
            emptyList()
        }
        synchronized(lock) {
            current = parsed.getOrElse { fallback }
        }
    }

    private fun bundledJson(): String = runCatching {
        appContext.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrDefault("""{"version":1,"providers":[]}""")

    private fun parseProviders(text: String): Result<List<ProviderDef>> = runCatching {
        val root = JsonParser.parseString(text)
        val array = when {
            root.isJsonArray -> root.asJsonArray
            root.isJsonObject && root.asJsonObject.has("providers") ->
                root.asJsonObject.getAsJsonArray("providers")
            else -> error("se esperaba un objeto con \"providers\" o un array")
        }

        val result = mutableListOf<ProviderDef>()
        val ids = mutableSetOf<String>()
        array.forEach { element ->
            val provider = parseProvider(element)
            if (!ids.add(provider.id)) {
                error("proveedor duplicado: ${provider.id}")
            }
            result += provider
        }
        require(result.size <= MAX_PROVIDERS) { "máximo $MAX_PROVIDERS proveedores" }
        result
    }

    private fun parseProvider(element: JsonElement): ProviderDef {
        require(element.isJsonObject) { "cada proveedor debe ser un objeto" }
        val obj = element.asJsonObject
        val id = obj.string("id").lowercase()
        require(id.matches(ID_REGEX)) { "id de proveedor inválido: \"$id\"" }
        val displayName = obj.string("displayName").ifBlank { id }
        val baseUrl = obj.string("baseUrl").trim().trimEnd('/')
        require(baseUrl.startsWith("https://")) { "$id: baseUrl debe empezar con https://" }

        val chatPath = obj.string("chatPath").ifBlank { "/chat/completions" }
        val modelsPath = obj.string("modelsPath").ifBlank { "/models" }
        val supportsDiscovery = obj.boolean("supportsModelDiscovery", true)
        val models = parseModels(obj.get("models"))
        require(supportsDiscovery || models.isNotEmpty()) {
            "$id: si no hay autodescubrimiento, hay que declarar al menos un modelo"
        }

        return ProviderDef(
            id = id,
            displayName = displayName.take(80),
            baseUrl = baseUrl,
            chatPath = normalizePath(chatPath),
            modelsPath = normalizePath(modelsPath),
            supportsModelDiscovery = supportsDiscovery,
            apiKeyUrl = obj.string("apiKeyUrl").take(300),
            docsUrl = obj.string("docsUrl").take(300),
            dataPolicy = parseDataPolicy(obj.string("dataPolicy")),
            extraHeaders = parseHeaders(
                runCatching { obj.getAsJsonObject("extraHeaders") }.getOrNull(),
            ),
            notes = obj.string("notes").take(500).ifBlank { null },
            models = models,
        )
    }

    private fun parseModels(element: JsonElement?): List<ModelDef> {
        if (element == null || element.isJsonNull || !element.isJsonArray) return emptyList()
        val result = mutableListOf<ModelDef>()
        val seen = mutableSetOf<String>()
        element.asJsonArray.forEach { modelElement ->
            val model = when {
                modelElement.isJsonPrimitive -> ModelDef(modelElement.asString)
                modelElement.isJsonObject -> parseModel(modelElement.asJsonObject)
                else -> null
            }
            if (model != null && seen.add(model.id)) result += model
        }
        return result.take(MAX_MODELS_PER_PROVIDER)
    }

    private fun parseModel(obj: JsonObject): ModelDef? {
        val id = obj.string("id").trim()
        if (id.isBlank()) return null
        val capabilitiesElement = obj.get("capabilities")
        val capabilities = if (capabilitiesElement != null && capabilitiesElement.isJsonArray) {
            capabilitiesElement.asJsonArray
                .mapNotNull { capabilityOrNull(it.asString) }
                .takeIf { it.isNotEmpty() }
                ?: listOf(ProviderCapability.CHAT)
        } else {
            listOf(ProviderCapability.CHAT)
        }
        return ModelDef(
            id = id.take(200),
            displayName = obj.string("displayName").ifBlank { id }.take(120),
            capabilities = capabilities.distinct(),
            contextTokens = obj.intOrNull("contextTokens"),
            notes = obj.string("notes").take(300).ifBlank { null },
        )
    }

    private fun parseHeaders(obj: JsonObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val result = linkedMapOf<String, String>()
        obj.entrySet().take(20).forEach { (key, value) ->
            if (key.isNotBlank() && value.isJsonPrimitive) {
                result[key.take(80)] = value.asString.take(300)
            }
        }
        return result
    }

    private fun parseDataPolicy(raw: String): DataPolicy = when (raw.trim().uppercase()) {
        "NO_TRAINING", "NO_TRAIN", "NO-ENTRENA", "NO_ENTRENA" -> DataPolicy.NO_TRAINING
        "TRAINS_ON_DATA", "TRAINS", "ENTRENA", "SI_ENTRENA" -> DataPolicy.TRAINS_ON_DATA
        else -> DataPolicy.UNKNOWN
    }

    private fun capabilityOrNull(raw: String): ProviderCapability? = runCatching {
        ProviderCapability.valueOf(raw.trim().uppercase())
    }.getOrNull()

    private fun merge(existing: List<ProviderDef>, imported: List<ProviderDef>): List<ProviderDef> {
        val importedById = imported.associateBy { it.id }
        val merged = mutableListOf<ProviderDef>()
        existing.forEach { old ->
            merged += importedById[old.id] ?: old
        }
        imported.forEach { new ->
            if (merged.none { it.id == new.id }) merged += new
        }
        return merged
    }

    private fun serialize(providers: List<ProviderDef>): String {
        val root = JsonObject()
        root.addProperty("version", 2)
        root.addProperty("updatedAt", System.currentTimeMillis())
        val array = com.google.gson.JsonArray()
        providers.forEach { provider ->
            val obj = JsonObject()
            obj.addProperty("id", provider.id)
            obj.addProperty("displayName", provider.displayName)
            obj.addProperty("baseUrl", provider.baseUrl)
            obj.addProperty("chatPath", provider.chatPath)
            obj.addProperty("modelsPath", provider.modelsPath)
            obj.addProperty("supportsModelDiscovery", provider.supportsModelDiscovery)
            obj.addProperty("apiKeyUrl", provider.apiKeyUrl)
            obj.addProperty("docsUrl", provider.docsUrl)
            obj.addProperty("dataPolicy", provider.dataPolicy.name)
            provider.notes?.let { obj.addProperty("notes", it) }
            if (provider.extraHeaders.isNotEmpty()) {
                val headers = JsonObject()
                provider.extraHeaders.forEach { (key, value) -> headers.addProperty(key, value) }
                obj.add("extraHeaders", headers)
            }
            val models = com.google.gson.JsonArray()
            provider.models.forEach { model ->
                val modelObj = JsonObject()
                modelObj.addProperty("id", model.id)
                modelObj.addProperty("displayName", model.displayName)
                val caps = com.google.gson.JsonArray()
                model.capabilities.forEach { caps.add(it.name) }
                modelObj.add("capabilities", caps)
                model.contextTokens?.let { modelObj.addProperty("contextTokens", it) }
                model.notes?.let { modelObj.addProperty("notes", it) }
                models.add(modelObj)
            }
            obj.add("models", models)
            array.add(obj)
        }
        root.add("providers", array)
        return root.toString()
    }

    private fun JsonObject.string(name: String): String = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    }.getOrDefault("")

    private fun JsonObject.boolean(name: String, default: Boolean): Boolean = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: default
    }.getOrDefault(default)

    private fun JsonObject.intOrNull(name: String): Int? = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asInt
    }.getOrNull()

    private fun normalizePath(path: String): String {
        val clean = path.trim()
        return if (clean.startsWith('/')) clean else "/$clean"
    }

    companion object {
        private const val ASSET_NAME = "providers.json"
        private const val PREFS_NAME = "jarvis_provider_registry"
        private const val KEY_USER_JSON = "providers_user_json"
        private const val MAX_JSON_CHARS = 512 * 1024
        private const val MAX_PROVIDERS = 100
        private const val MAX_MODELS_PER_PROVIDER = 200
        private val ID_REGEX = Regex("^[a-z0-9][a-z0-9._-]{0,40}$")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
