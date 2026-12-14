package com.jarvis.android.core.ai.providers

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class ChatMessageDto(
    val role: String,
    val content: String,
)

data class ChatCall(
    val provider: ProviderDef,
    val modelId: String,
    val apiKey: String,
    val messages: List<ChatMessageDto>,
    val temperature: Double,
    val maxTokens: Int,
)

sealed interface ChatOutcome {
    data class Success(
        val text: String,
        val promptTokens: Int,
        val completionTokens: Int,
        val latencyMs: Long,
    ) : ChatOutcome

    data class HttpError(
        val code: Int,
        val message: String,
        val retryAfterMs: Long?,
    ) : ChatOutcome

    data class NetworkError(val message: String) : ChatOutcome

    data class InvalidResponse(val message: String) : ChatOutcome
}

sealed interface ModelsOutcome {
    data class Success(val ids: List<String>) : ModelsOutcome
    data class Failure(val message: String) : ModelsOutcome
}

/** Cliente abstracto para poder probar el router sin red. */
interface ChatApi {
    suspend fun chat(call: ChatCall): ChatOutcome

    suspend fun listModels(provider: ProviderDef, apiKey: String): ModelsOutcome
}

/**
 * Cliente HTTP mínimo para cualquier proveedor OpenAI-compatible.
 *
 * No usa Retrofit con endpoints fijos: la URL y el modelo vienen del registro,
 * así el usuario puede importar un proveedor nuevo sin recompilar.
 */
class OkHttpChatApi(
    private val client: OkHttpClient = defaultClient(),
    private val gson: Gson = Gson(),
) : ChatApi {

    override suspend fun chat(call: ChatCall): ChatOutcome = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val body = RequestBody(
            model = call.modelId,
            messages = call.messages.map { MessageBody(it.role, it.content) },
            temperature = call.temperature,
            maxTokens = call.maxTokens.coerceIn(64, 4096),
        )

        val request = Request.Builder()
            .url(call.provider.chatUrl())
            .header("Accept", "application/json")
            .header("Content-Type", JSON_MEDIA_TYPE.toString())
            .apply {
                if (call.apiKey.isNotBlank()) header("Authorization", "Bearer ${call.apiKey}")
                call.provider.extraHeaders.forEach { (key, value) -> header(key, value) }
            }
            .post(gson.toJson(body).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use ChatOutcome.HttpError(
                        code = response.code,
                        message = OpenAiJson.parseError(raw).ifBlank { "HTTP ${response.code}" },
                        retryAfterMs = retryAfterMillis(response),
                    )
                }
                val parsed = OpenAiJson.parseChat(raw)
                    ?: return@use ChatOutcome.InvalidResponse("respuesta sin contenido")
                ChatOutcome.Success(
                    text = parsed.text,
                    promptTokens = parsed.promptTokens,
                    completionTokens = parsed.completionTokens,
                    latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0),
                )
            }
        }.getOrElse { error ->
            ChatOutcome.NetworkError(error.message ?: error::class.java.simpleName)
        }
    }

    override suspend fun listModels(
        provider: ProviderDef,
        apiKey: String,
    ): ModelsOutcome = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(provider.modelsUrl())
            .header("Accept", "application/json")
            .apply {
                if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey")
                provider.extraHeaders.forEach { (key, value) -> header(key, value) }
            }
            .get()
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use ModelsOutcome.Failure(
                        "HTTP ${response.code}: ${OpenAiJson.parseError(raw).take(200)}",
                    )
                }
                val ids = OpenAiJson.parseModels(raw)
                if (ids.isEmpty()) {
                    ModelsOutcome.Failure("la lista de modelos vino vacía")
                } else {
                    ModelsOutcome.Success(ids)
                }
            }
        }.getOrElse { error ->
            ModelsOutcome.Failure(error.message ?: error::class.java.simpleName)
        }
    }

    private fun retryAfterMillis(response: Response): Long? {
        val raw = response.header("Retry-After")?.trim().orEmpty()
        if (raw.isBlank()) return null
        raw.toLongOrNull()?.let { seconds ->
            return (seconds * 1_000L).coerceIn(0L, MAX_COOLDOWN_MS)
        }
        return runCatching {
            val date = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
            (date.toInstant().toEpochMilli() - System.currentTimeMillis())
                .coerceIn(0L, MAX_COOLDOWN_MS)
        }.getOrNull()
    }

    private data class RequestBody(
        val model: String,
        val messages: List<MessageBody>,
        val temperature: Double,
        @SerializedName("max_tokens") val maxTokens: Int,
        val stream: Boolean = false,
    )

    private data class MessageBody(
        val role: String,
        val content: String,
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_COOLDOWN_MS = 24L * 60L * 60L * 1_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(75, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }
}

internal data class ParsedChat(
    val text: String,
    val promptTokens: Int,
    val completionTokens: Int,
)

/** Parseo tolerante de las respuestas OpenAI-compatible. Se prueba sin red. */
internal object OpenAiJson {

    fun parseChat(raw: String): ParsedChat? = runCatching {
        val root = JsonParser.parseString(raw).asJsonObject
        val choices = root.get("choices")
        if (choices == null || !choices.isJsonArray) return null
        val first = choices.asJsonArray.firstOrNull() ?: return null
        if (!first.isJsonObject) return null
        val message = first.asJsonObject.get("message")
        if (message == null || !message.isJsonObject) return null
        val contentElement = message.asJsonObject.get("content")
        val content = contentElement
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
            ?.trim()
            .orEmpty()
        if (content.isBlank()) return null

        val usage = root.get("usage")
        val promptTokens = usage
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?.get("prompt_tokens")
            ?.takeIf { it.isJsonPrimitive }
            ?.asInt
            ?: 0
        val completionTokens = usage
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?.get("completion_tokens")
            ?.takeIf { it.isJsonPrimitive }
            ?.asInt
            ?: 0

        ParsedChat(content, promptTokens.coerceAtLeast(0), completionTokens.coerceAtLeast(0))
    }.getOrNull()

    fun parseModels(raw: String): List<String> = runCatching {
        val root = JsonParser.parseString(raw)
        val array: JsonArray = when {
            root.isJsonArray -> root.asJsonArray
            root.isJsonObject -> {
                val obj = root.asJsonObject
                when {
                    obj.get("data")?.isJsonArray == true -> obj.getAsJsonArray("data")
                    obj.get("models")?.isJsonArray == true -> obj.getAsJsonArray("models")
                    else -> JsonArray()
                }
            }
            else -> JsonArray()
        }

        array.mapNotNull { element ->
            when {
                element.isJsonPrimitive -> element.asString
                element.isJsonObject -> {
                    val obj = element.asJsonObject
                    obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString
                        ?: obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString
                }
                else -> null
            }
        }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(200)
    }.getOrDefault(emptyList())

    fun parseError(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return ""
        val parsed = runCatching {
            val root = JsonParser.parseString(text)
            if (!root.isJsonObject) return@runCatching null
            val obj = root.asJsonObject
            val error = obj.get("error")
            val nested = if (error != null && error.isJsonObject) {
                error.asJsonObject.get("message")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
            } else {
                null
            }
            nested
                ?: obj.get("message")?.takeIf { it.isJsonPrimitive }?.asString
                ?: obj.get("detail")?.takeIf { it.isJsonPrimitive }?.asString
        }.getOrNull()
        return (parsed ?: text).take(300)
    }

    fun isJsonObject(element: JsonElement?): Boolean = element?.isJsonObject == true
}
