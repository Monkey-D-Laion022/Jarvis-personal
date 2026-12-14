package com.jarvis.android.core.home

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.android.core.ai.providers.ProviderKeys
import com.jarvis.android.core.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Cliente real de Home Assistant por su API REST.
 *
 * El usuario configura la URL base y un token de larga duración. El token se
 * guarda cifrado en el mismo almacén del Android Keystore que las API Keys.
 *
 * No hay descubrimiento automático ni nube: la app habla directo con la
 * instancia de Home Assistant que el usuario indique (normalmente en su LAN).
 */
class HomeAssistantClient(
    private val settings: SettingsStore,
    private val keys: ProviderKeys,
    private val http: OkHttpClient = defaultClient(),
) {

    fun isConfigured(): Boolean =
        settings.homeAssistantUrl.isNotBlank() && keys.apiKeyFor(TOKEN_KEY).isNotBlank()

    fun tokenSaved(): Boolean = keys.apiKeyFor(TOKEN_KEY).isNotBlank()

    suspend fun fetchEntities(): HomeListOutcome = withContext(Dispatchers.IO) {
        val base = configuredBaseUrl()
            ?: return@withContext HomeListOutcome.Failure("Hogar no configurado: faltan la URL o el token.")
        val request = Request.Builder()
            .url(base.newBuilder().addPathSegments("api/states").build())
            .header("Authorization", "Bearer ${keys.apiKeyFor(TOKEN_KEY)}")
            .header("Accept", "application/json")
            .get()
            .build()

        runCatching {
            http.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use HomeListOutcome.Failure(
                        "Home Assistant respondió HTTP ${response.code}: ${errorMessage(raw).take(240)}",
                    )
                }
                val entities = parseEntities(raw)
                if (entities.isEmpty()) {
                    HomeListOutcome.Failure("Home Assistant no devolvió entidades.")
                } else {
                    HomeListOutcome.Success(entities)
                }
            }
        }.getOrElse { error ->
            HomeListOutcome.Failure(
                "No pude conectar con Home Assistant: ${error.message ?: error::class.java.simpleName}",
            )
        }
    }

    /**
     * Controla una entidad o grupo por nombre o `entity_id`.
     * Acciones aceptadas: on/off/toggle/activate. Para escenas y scripts usa `activate`.
     */
    suspend fun control(
        query: String,
        action: String,
        brightnessPercent: Int? = null,
    ): HomeActionResult = withContext(Dispatchers.IO) {
        val base = configuredBaseUrl()
            ?: return@withContext HomeActionResult.Failure(
                "Hogar no configurado: faltan la URL o el token.",
            )
        val states = when (val result = fetchEntities()) {
            is HomeListOutcome.Success -> result.entities
            is HomeListOutcome.Failure -> return@withContext HomeActionResult.Failure(result.message)
        }

        val cleanQuery = query.trim()
            .removePrefix("la ")
            .removePrefix("el ")
            .removePrefix("las ")
            .removePrefix("los ")
            .removePrefix("escena ")
            .removePrefix("scene ")
            .trim()
        val normalizedAction = action.trim().lowercase()
        val wantsScene = normalizedAction in setOf("scene", "escena", "activate", "activar", "on", "encender") &&
            (query.lowercase().contains("escena") || query.lowercase().contains("scene"))

        val candidates = states.filter { it.canToggle || it.canActivate }
        val targets = when {
            cleanQuery.isBlank() || cleanQuery.equals("todo", true) || cleanQuery.equals("todas", true) ->
                candidates
            cleanQuery.equals("luces", true) || cleanQuery.equals("todas las luces", true) ->
                candidates.filter { it.domain == "light" }
            else -> {
                val exact = candidates.filter {
                    it.entityId.equals(cleanQuery, true) || it.name.equals(cleanQuery, true)
                }
                exact.ifEmpty {
                    candidates.filter {
                        it.entityId.contains(cleanQuery, true) || it.name.contains(cleanQuery, true)
                    }
                }
            }
        }

        if (targets.isEmpty()) {
            return@withContext HomeActionResult.Failure(
                "No encontré una luz o dispositivo que coincida con «$query» en Home Assistant.",
            )
        }

        val scenes = if (wantsScene) targets.filter { it.domain in HomeEntity.ACTIVATE_DOMAINS } else emptyList()
        val groups: Map<String, List<HomeEntity>> = if (scenes.isNotEmpty()) {
            mapOf("scene" to scenes)
        } else {
            targets.groupBy { it.domain }
        }

        val done = mutableListOf<String>()
        groups.forEach { (domain, entities) ->
            val service = when {
                domain in HomeEntity.ACTIVATE_DOMAINS -> "turn_on"
                normalizedAction in setOf("on", "encender", "prender", "activar", "activate") -> "turn_on"
                normalizedAction in setOf("off", "apagar", "desactivar") -> "turn_off"
                normalizedAction == "toggle" -> "toggle"
                normalizedAction in setOf("open", "abrir") -> "open_cover"
                normalizedAction in setOf("close", "cerrar") -> "close_cover"
                else -> return@withContext HomeActionResult.Failure(
                    "Acción no soportada: «$action». Usá on, off o toggle.",
                )
            }
            val result = callService(
                base = base,
                domain = domain,
                service = service,
                entityIds = entities.map { it.entityId },
                brightnessPercent = if (domain == "light") brightnessPercent else null,
            )
            when (result) {
                is HomeActionResult.Success -> done += entities.map { it.name }
                is HomeActionResult.Failure -> return@withContext result
            }
        }

        HomeActionResult.Success(
            "Listo: ${done.distinct().joinToString(", ").take(300)}.",
        )
    }

    private suspend fun callService(
        base: okhttp3.HttpUrl,
        domain: String,
        service: String,
        entityIds: List<String>,
        brightnessPercent: Int?,
    ): HomeActionResult = withContext(Dispatchers.IO) {
        if (!DOMAIN_REGEX.matches(domain) || !SERVICE_REGEX.matches(service)) {
            return@withContext HomeActionResult.Failure("Servicio inválido para Home Assistant.")
        }
        val body = JsonObject().apply {
            addProperty("entity_id", entityIds.joinToString(","))
            brightnessPercent?.let { addProperty("brightness_pct", it.coerceIn(1, 100)) }
        }
        val request = Request.Builder()
            .url(
                base.newBuilder()
                    .addPathSegments("api/services")
                    .addPathSegment(domain)
                    .addPathSegment(service)
                    .build(),
            )
            .header("Authorization", "Bearer ${keys.apiKeyFor(TOKEN_KEY)}")
            .header("Content-Type", JSON.toString())
            .post(body.toString().toRequestBody(JSON))
            .build()

        runCatching {
            http.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    HomeActionResult.Failure(
                        "Home Assistant respondió HTTP ${response.code}: ${errorMessage(raw).take(240)}",
                    )
                } else {
                    HomeActionResult.Success("Home Assistant aceptó la acción.")
                }
            }
        }.getOrElse { error ->
            HomeActionResult.Failure(
                "No pude enviar la acción: ${error.message ?: error::class.java.simpleName}",
            )
        }
    }

    private fun configuredBaseUrl(): okhttp3.HttpUrl? {
        val raw = settings.homeAssistantUrl.trim().trimEnd('/')
        if (raw.isBlank()) return null
        val url = raw.toHttpUrlOrNull() ?: return null
        return if (url.scheme == "http" || url.scheme == "https") url else null
    }

    private fun parseEntities(raw: String): List<HomeEntity> {
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() ?: return emptyList()
        if (!root.isJsonArray) return emptyList()
        return root.asJsonArray.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val obj = element.asJsonObject
            val entityId = obj.string("entity_id")
            if (entityId.isBlank()) return@mapNotNull null
            val attributes = runCatching { obj.getAsJsonObject("attributes") }.getOrNull()
            val domain = entityId.substringBefore('.', "")
            HomeEntity(
                entityId = entityId,
                name = attributes?.string("friendly_name").orEmpty().ifBlank { entityId },
                domain = domain,
                state = obj.string("state"),
                unit = attributes?.string("unit_of_measurement")?.ifBlank { null },
            )
        }.sortedWith(compareBy({ it.domain }, { it.name.lowercase() }))
    }

    private fun errorMessage(raw: String): String {
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull()
        if (root != null && root.isJsonObject) {
            val message = root.asJsonObject.string("message")
            if (message.isNotBlank()) return message
        }
        return raw.ifBlank { "sin detalle" }
    }

    private fun JsonObject.string(name: String): String = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    }.getOrDefault("")

    companion object {
        const val TOKEN_KEY = "home_assistant"

        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val DOMAIN_REGEX = Regex("^[a-z0-9_]{1,40}$")
        private val SERVICE_REGEX = Regex("^[a-z0-9_]{1,40}$")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}
