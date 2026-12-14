package com.jarvis.android.core.ai.providers

/** Qué sabe hacer un modelo, para poder filtrar por necesidad. */
enum class ProviderCapability {
    CHAT,
    FAST,
    REASONING,
    TOOL_CALLING,
    VISION,
    AUDIO,
}

/**
 * Política de datos declarada por el proveedor.
 *
 * Fase 1 no afirma nada que no se haya verificado: por defecto queda UNKNOWN.
 * El usuario puede editarla en el JSON de proveedores.
 */
enum class DataPolicy {
    NO_TRAINING,
    TRAINS_ON_DATA,
    UNKNOWN,
}

data class ModelDef(
    val id: String,
    val displayName: String = id,
    val capabilities: List<ProviderCapability> = listOf(ProviderCapability.CHAT),
    val contextTokens: Int? = null,
    val notes: String? = null,
) {
    fun supports(capability: ProviderCapability): Boolean = capabilities.contains(capability)
}

/**
 * Un proveedor OpenAI-compatible.
 *
 * `baseUrl` nunca lleva barra final. `chatUrl()` y `modelsUrl()` se construyen
 * con las rutas relativas, para que importar un JSON no pueda duplicar barras.
 */
data class ProviderDef(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val chatPath: String = "/chat/completions",
    val modelsPath: String = "/models",
    val supportsModelDiscovery: Boolean = true,
    val apiKeyUrl: String = "",
    val docsUrl: String = "",
    val dataPolicy: DataPolicy = DataPolicy.UNKNOWN,
    val extraHeaders: Map<String, String> = emptyMap(),
    val notes: String? = null,
    val models: List<ModelDef> = emptyList(),
) {
    fun chatUrl(): String = joinUrl(baseUrl, chatPath)

    fun modelsUrl(): String = joinUrl(baseUrl, modelsPath)

    fun chatModels(): List<ModelDef> = models.filter { it.supports(ProviderCapability.CHAT) }

    private fun joinUrl(base: String, path: String): String {
        val cleanBase = base.trim().trimEnd('/')
        val cleanPath = path.trim().let { if (it.startsWith('/')) it else "/$it" }
        return cleanBase + cleanPath
    }
}

data class ProviderImportResult(
    val success: Boolean,
    val message: String,
    val importedProviders: Int = 0,
)

data class RouterConfigSnapshot(
    val temperature: Float,
    val maxTokens: Int,
    val cloudSystemPrompt: String,
    val addressAs: String,
    val privateMode: Boolean,
)

/**
 * Catálogo de proveedores. La implementación real es [ProviderRegistry].
 * La interfaz permite probar el router sin Android.
 */
interface ProviderCatalog {
    fun providers(): List<ProviderDef>
    fun byId(id: String): ProviderDef?
}

/** Fuente de claves. La implementación real es [SecureApiKeyStore] vía SettingsStore. */
interface ProviderKeys {
    fun apiKeyFor(providerId: String): String
}

/** Configuración que necesita el router para armar el pedido. */
interface RouterConfig {
    val temperature: Float
    val maxTokens: Int
    val cloudSystemPrompt: String
    val addressAs: String
    val privateMode: Boolean
}

/** Orden estable de proveedores: primero el orden guardado, después el del catálogo. */
fun orderProviders(catalog: ProviderCatalog, savedOrder: List<String>): List<ProviderDef> {
    val all = catalog.providers()
    val byId = all.associateBy { it.id }
    val ordered = LinkedHashSet<String>()
    savedOrder.forEach { id ->
        if (byId.containsKey(id)) ordered += id
    }
    all.forEach { ordered += it.id }
    return ordered.mapNotNull { byId[it] }
}
