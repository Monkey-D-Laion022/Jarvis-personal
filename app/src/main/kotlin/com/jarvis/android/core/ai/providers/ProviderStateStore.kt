package com.jarvis.android.core.ai.providers

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

data class ProviderRuntimeState(
    val providerId: String,
    val enabled: Boolean = true,
    val cooldownUntil: Long = 0L,
    val invalidKey: Boolean = false,
    val lastError: String? = null,
    val lastUsedAt: Long = 0L,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val promptTokens: Long = 0L,
    val completionTokens: Long = 0L,
)

data class ModelRuntimeState(
    val providerId: String,
    val modelId: String,
    val enabled: Boolean = true,
    val dead: Boolean = false,
    val deadSince: Long = 0L,
    val cooldownUntil: Long = 0L,
    val lastError: String? = null,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val promptTokens: Long = 0L,
    val completionTokens: Long = 0L,
    val lastLatencyMs: Long = 0L,
)

/**
 * Estado persistido por proveedor y por modelo: habilitado, enfriamiento,
 * clave inválida, modelo muerto, contadores de uso y último error.
 *
 * No guarda cuotas: los límites reales los decide cada proveedor. Acá solo se
 * recuerda cuándo conviene reintentar y qué pasó.
 */
class ProviderStateStore(
    private val store: KeyValueStore,
) {
    private val lock = Any()
    private val providers = mutableMapOf<String, ProviderRuntimeState>()
    private val models = mutableMapOf<String, ModelRuntimeState>()
    private val discovered = mutableMapOf<String, MutableList<String>>()
    private var order: MutableList<String> = mutableListOf()

    init {
        load()
    }

    fun providerState(providerId: String): ProviderRuntimeState = synchronized(lock) {
        providers[providerId] ?: ProviderRuntimeState(providerId)
    }

    fun modelState(providerId: String, modelId: String): ModelRuntimeState = synchronized(lock) {
        models[modelKey(providerId, modelId)] ?: ModelRuntimeState(providerId, modelId)
    }

    fun providerStates(): Map<String, ProviderRuntimeState> = synchronized(lock) {
        providers.toMap()
    }

    fun modelStates(providerId: String): Map<String, ModelRuntimeState> = synchronized(lock) {
        models.values
            .filter { it.providerId == providerId }
            .associateBy { it.modelId }
    }

    fun providerOrder(): List<String> = synchronized(lock) { order.toList() }

    fun setProviderOrder(ids: List<String>) {
        synchronized(lock) {
            order = ids.distinct().toMutableList()
            persistLocked()
        }
    }

    fun moveProvider(providerId: String, delta: Int, knownIds: List<String>) {
        synchronized(lock) {
            val base = (order.filter { it in knownIds } + knownIds.filter { it !in order })
                .distinct()
                .toMutableList()
            val index = base.indexOf(providerId)
            if (index < 0) return
            val target = (index + delta).coerceIn(0, base.lastIndex)
            if (target == index) return
            val previous = base[index]
            base[index] = base[target]
            base[target] = previous
            order = base
            persistLocked()
        }
    }

    fun setProviderEnabled(providerId: String, enabled: Boolean) {
        synchronized(lock) {
            val old = providers[providerId] ?: ProviderRuntimeState(providerId)
            providers[providerId] = old.copy(
                enabled = enabled,
                invalidKey = if (enabled) false else old.invalidKey,
                cooldownUntil = if (enabled) 0L else old.cooldownUntil,
                lastError = if (enabled) null else old.lastError,
            )
            persistLocked()
        }
    }

    fun setModelEnabled(providerId: String, modelId: String, enabled: Boolean) {
        synchronized(lock) {
            val key = modelKey(providerId, modelId)
            val old = models[key] ?: ModelRuntimeState(providerId, modelId)
            models[key] = old.copy(
                enabled = enabled,
                dead = if (enabled) false else old.dead,
                cooldownUntil = if (enabled) 0L else old.cooldownUntil,
                lastError = if (enabled) null else old.lastError,
            )
            persistLocked()
        }
    }

    fun recordSuccess(
        providerId: String,
        modelId: String,
        latencyMs: Long,
        promptTokens: Int,
        completionTokens: Int,
    ) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val provider = providers[providerId] ?: ProviderRuntimeState(providerId)
            providers[providerId] = provider.copy(
                lastUsedAt = now,
                successCount = provider.successCount + 1,
                failureCount = 0,
                cooldownUntil = 0L,
                invalidKey = false,
                lastError = null,
                promptTokens = provider.promptTokens + promptTokens.coerceAtLeast(0),
                completionTokens = provider.completionTokens + completionTokens.coerceAtLeast(0),
            )

            val key = modelKey(providerId, modelId)
            val model = models[key] ?: ModelRuntimeState(providerId, modelId)
            models[key] = model.copy(
                dead = false,
                cooldownUntil = 0L,
                lastError = null,
                successCount = model.successCount + 1,
                failureCount = 0,
                lastLatencyMs = latencyMs.coerceAtLeast(0),
                promptTokens = model.promptTokens + promptTokens.coerceAtLeast(0),
                completionTokens = model.completionTokens + completionTokens.coerceAtLeast(0),
            )
            persistLocked()
        }
    }

    fun recordFailure(providerId: String, modelId: String, message: String) {
        synchronized(lock) {
            val provider = providers[providerId] ?: ProviderRuntimeState(providerId)
            providers[providerId] = provider.copy(
                lastUsedAt = System.currentTimeMillis(),
                failureCount = provider.failureCount + 1,
                lastError = message.take(300),
            )
            val key = modelKey(providerId, modelId)
            val model = models[key] ?: ModelRuntimeState(providerId, modelId)
            models[key] = model.copy(
                failureCount = model.failureCount + 1,
                lastError = message.take(300),
            )
            persistLocked()
        }
    }

    fun recordCooldown(
        providerId: String,
        modelId: String,
        until: Long,
        message: String,
    ) {
        synchronized(lock) {
            val key = modelKey(providerId, modelId)
            val model = models[key] ?: ModelRuntimeState(providerId, modelId)
            models[key] = model.copy(
                cooldownUntil = until.coerceAtLeast(System.currentTimeMillis()),
                failureCount = model.failureCount + 1,
                lastError = message.take(300),
            )
            val provider = providers[providerId] ?: ProviderRuntimeState(providerId)
            providers[providerId] = provider.copy(lastError = message.take(300))
            persistLocked()
        }
    }

    fun recordProviderCooldown(providerId: String, until: Long, message: String) {
        synchronized(lock) {
            val provider = providers[providerId] ?: ProviderRuntimeState(providerId)
            providers[providerId] = provider.copy(
                cooldownUntil = until.coerceAtLeast(System.currentTimeMillis()),
                lastError = message.take(300),
            )
            persistLocked()
        }
    }

    fun recordInvalidKey(providerId: String, message: String) {
        synchronized(lock) {
            val provider = providers[providerId] ?: ProviderRuntimeState(providerId)
            providers[providerId] = provider.copy(
                invalidKey = true,
                lastError = message.take(300),
            )
            persistLocked()
        }
    }

    fun recordDeadModel(providerId: String, modelId: String, message: String) {
        synchronized(lock) {
            val key = modelKey(providerId, modelId)
            val model = models[key] ?: ModelRuntimeState(providerId, modelId)
            models[key] = model.copy(
                dead = true,
                deadSince = System.currentTimeMillis(),
                lastError = message.take(300),
            )
            persistLocked()
        }
    }

    fun clearErrors(providerId: String) {
        synchronized(lock) {
            val provider = providers[providerId] ?: ProviderRuntimeState(providerId)
            providers[providerId] = provider.copy(
                invalidKey = false,
                cooldownUntil = 0L,
                lastError = null,
            )
            models.values
                .filter { it.providerId == providerId }
                .forEach { model ->
                    models[modelKey(providerId, model.modelId)] = model.copy(
                        dead = false,
                        deadSince = 0L,
                        cooldownUntil = 0L,
                        lastError = null,
                    )
                }
            persistLocked()
        }
    }

    fun resetCounters(providerId: String) {
        synchronized(lock) {
            val provider = providers[providerId] ?: ProviderRuntimeState(providerId)
            providers[providerId] = provider.copy(
                successCount = 0,
                failureCount = 0,
                promptTokens = 0L,
                completionTokens = 0L,
            )
            models.values
                .filter { it.providerId == providerId }
                .forEach { model ->
                    models[modelKey(providerId, model.modelId)] = model.copy(
                        successCount = 0,
                        failureCount = 0,
                        promptTokens = 0L,
                        completionTokens = 0L,
                        lastLatencyMs = 0L,
                    )
                }
            persistLocked()
        }
    }

    fun discoveredModels(providerId: String): List<String> = synchronized(lock) {
        discovered[providerId]?.toList().orEmpty()
    }

    fun setDiscoveredModels(providerId: String, ids: List<String>) {
        synchronized(lock) {
            discovered[providerId] = ids.map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .take(200)
                .toMutableList()
            persistLocked()
        }
    }

    private fun load() {
        val raw = store.read(KEY_STATE) ?: return
        runCatching {
            val root = JsonParser.parseString(raw).asJsonObject
            root.getAsJsonObject("providers")?.entrySet()?.forEach { (id, value) ->
                if (value.isJsonObject) {
                    providers[id] = readProvider(id, value.asJsonObject)
                }
            }
            root.getAsJsonObject("models")?.entrySet()?.forEach { (key, value) ->
                if (value.isJsonObject) {
                    models[key] = readModel(key, value.asJsonObject)
                }
            }
            root.getAsJsonArray("order")?.forEach { element ->
                if (element.isJsonPrimitive) order += element.asString
            }
            root.getAsJsonObject("discovered")?.entrySet()?.forEach { (id, value) ->
                if (value.isJsonArray) {
                    discovered[id] = value.asJsonArray
                        .mapNotNull { if (it.isJsonPrimitive) it.asString else null }
                        .toMutableList()
                }
            }
        }
    }

    private fun persistLocked() {
        val root = JsonObject()
        val providerObj = JsonObject()
        providers.forEach { (id, state) ->
            providerObj.add(id, writeProvider(state))
        }
        root.add("providers", providerObj)

        val modelObj = JsonObject()
        models.forEach { (key, state) -> modelObj.add(key, writeModel(state)) }
        root.add("models", modelObj)

        val orderArray = JsonArray()
        order.forEach { orderArray.add(it) }
        root.add("order", orderArray)

        val discoveredObj = JsonObject()
        discovered.forEach { (id, ids) ->
            val array = JsonArray()
            ids.forEach { array.add(it) }
            discoveredObj.add(id, array)
        }
        root.add("discovered", discoveredObj)

        store.write(KEY_STATE, root.toString())
    }

    private fun writeProvider(state: ProviderRuntimeState): JsonObject = JsonObject().apply {
        addProperty("enabled", state.enabled)
        addProperty("cooldownUntil", state.cooldownUntil)
        addProperty("invalidKey", state.invalidKey)
        state.lastError?.let { addProperty("lastError", it) }
        addProperty("lastUsedAt", state.lastUsedAt)
        addProperty("successCount", state.successCount)
        addProperty("failureCount", state.failureCount)
        addProperty("promptTokens", state.promptTokens)
        addProperty("completionTokens", state.completionTokens)
    }

    private fun writeModel(state: ModelRuntimeState): JsonObject = JsonObject().apply {
        addProperty("providerId", state.providerId)
        addProperty("modelId", state.modelId)
        addProperty("enabled", state.enabled)
        addProperty("dead", state.dead)
        addProperty("deadSince", state.deadSince)
        addProperty("cooldownUntil", state.cooldownUntil)
        state.lastError?.let { addProperty("lastError", it) }
        addProperty("successCount", state.successCount)
        addProperty("failureCount", state.failureCount)
        addProperty("promptTokens", state.promptTokens)
        addProperty("completionTokens", state.completionTokens)
        addProperty("lastLatencyMs", state.lastLatencyMs)
    }

    private fun readProvider(id: String, obj: JsonObject): ProviderRuntimeState = ProviderRuntimeState(
        providerId = id,
        enabled = obj.bool("enabled", true),
        cooldownUntil = obj.long("cooldownUntil"),
        invalidKey = obj.bool("invalidKey", false),
        lastError = obj.stringOrNull("lastError"),
        lastUsedAt = obj.long("lastUsedAt"),
        successCount = obj.int("successCount"),
        failureCount = obj.int("failureCount"),
        promptTokens = obj.long("promptTokens"),
        completionTokens = obj.long("completionTokens"),
    )

    private fun readModel(key: String, obj: JsonObject): ModelRuntimeState {
        val providerId = obj.stringOrNull("providerId") ?: key.substringBefore('|')
        val modelId = obj.stringOrNull("modelId") ?: key.substringAfter('|')
        return ModelRuntimeState(
            providerId = providerId,
            modelId = modelId,
            enabled = obj.bool("enabled", true),
            dead = obj.bool("dead", false),
            deadSince = obj.long("deadSince"),
            cooldownUntil = obj.long("cooldownUntil"),
            lastError = obj.stringOrNull("lastError"),
            successCount = obj.int("successCount"),
            failureCount = obj.int("failureCount"),
            promptTokens = obj.long("promptTokens"),
            completionTokens = obj.long("completionTokens"),
            lastLatencyMs = obj.long("lastLatencyMs"),
        )
    }

    private fun JsonObject.stringOrNull(name: String): String? = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asString
    }.getOrNull()

    private fun JsonObject.bool(name: String, default: Boolean): Boolean = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: default
    }.getOrDefault(default)

    private fun JsonObject.long(name: String): Long = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
    }.getOrDefault(0L)

    private fun JsonObject.int(name: String): Int = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
    }.getOrDefault(0)

    private fun modelKey(providerId: String, modelId: String): String = "$providerId|$modelId"

    companion object {
        private const val KEY_STATE = "provider_state_v1"

        fun create(context: Context): ProviderStateStore = ProviderStateStore(
            SharedPrefsKeyValueStore.create(context, PREFS_NAME),
        )

        private const val PREFS_NAME = "jarvis_provider_state"
    }
}
