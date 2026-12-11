package com.jarvis.android.core.ai

import com.google.gson.annotations.SerializedName
import com.jarvis.android.core.settings.CloudKey
import com.jarvis.android.core.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.HeaderMap
import retrofit2.http.POST
import retrofit2.http.Url
import java.util.concurrent.TimeUnit

/**
 * Proveedor OpenAI-compatible. Todos usan el mismo contrato HTTP:
 * `POST /chat/completions` con `Authorization: Bearer <key>`.
 */
data class CloudProvider(
    val id: String,
    val displayName: String,
    val endpoint: String,
    val model: String,
    val apiKey: String,
    val extraHeaders: Map<String, String> = emptyMap(),
)

sealed interface CloudAiResult {
    data class Success(val text: String, val provider: String) : CloudAiResult
    data class Failure(val message: String) : CloudAiResult
    data class NotConfigured(val message: String) : CloudAiResult
}

private data class OpenAiMessage(
    val role: String,
    val content: String,
)

private data class OpenAiChatRequest(
    val model: String,
    val messages: List<OpenAiMessage>,
    val temperature: Double,
    @SerializedName("max_tokens") val maxTokens: Int,
)

private data class OpenAiChoice(
    val message: OpenAiMessage?,
)

private data class OpenAiChatResponse(
    val choices: List<OpenAiChoice>?,
)

private interface OpenAiCompatibleApi {
    @POST
    suspend fun chatCompletion(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @HeaderMap extraHeaders: Map<String, String>,
        @Body body: OpenAiChatRequest,
    ): Response<OpenAiChatResponse>
}

/**
 * Motor de nube con cadena de fallback gratuita.
 *
 * Orden:
 *  1. OpenRouter (modelos `:free`)
 *  2. Groq
 *  3. Hugging Face (Inference Providers, API OpenAI-compatible)
 *  4. Kimi / Moonshot
 *  5. GLM / Zhipu
 *
 * Ante HTTP 429 (rate limit), 402 (sin saldo), 401/403 (key inválida), 5xx,
 * timeout, respuesta vacía o error de red, se salta automáticamente al siguiente.
 *
 * Seguridad: las claves viven en SharedPreferences privadas de la app. Para una
 * build de producción conviene moverlas a EncryptedSharedPreferences / Keystore.
 */
class CloudAiEngine(
    private val settings: SettingsStore,
    private val client: OkHttpClient = defaultClient(),
) : AiEngine {

    override val id: String = "cloud"

    private val api: OpenAiCompatibleApi = Retrofit.Builder()
        .baseUrl("https://example.invalid/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(OpenAiCompatibleApi::class.java)

    /** Proveedores que tienen una API Key configurada, en orden de prioridad. */
    fun configuredProviders(): List<CloudProvider> = providerCatalog().filter { it.apiKey.isNotBlank() }

    /** Nombres legibles de los proveedores listos para usar. */
    fun configuredProviderNames(): List<String> = configuredProviders().map { it.displayName }

    /**
     * Devuelve también qué proveedor respondió, para mostrar "Nube · OpenRouter"
     * en la burbuja del chat.
     */
    suspend fun generateWithProvider(
        prompt: String,
        history: List<ChatTurn>,
    ): CloudAiResult = withContext(Dispatchers.IO) {
        val providers = configuredProviders()
        if (providers.isEmpty()) {
            return@withContext CloudAiResult.NotConfigured(
                "Modo Nube activo, pero no hay API Keys configuradas en Ajustes.",
            )
        }

        val errors = mutableListOf<String>()
        for (provider in providers) {
            when (val result = callProvider(provider, prompt, history)) {
                is CloudAiResult.Success -> return@withContext result
                is CloudAiResult.Failure -> errors += "${provider.displayName}: ${result.message}"
                is CloudAiResult.NotConfigured -> errors += "${provider.displayName}: ${result.message}"
            }
        }

        CloudAiResult.Failure(
            "Todos los proveedores de la nube fallaron. " +
                errors.joinToString(" | ").take(700),
        )
    }

    override suspend fun generate(prompt: String, history: List<ChatTurn>): AiResult =
        when (val result = generateWithProvider(prompt, history)) {
            is CloudAiResult.Success -> AiResult.Success(result.text)
            is CloudAiResult.Failure -> AiResult.Failure(result.message)
            is CloudAiResult.NotConfigured -> AiResult.Unavailable(result.message)
        }

    private suspend fun callProvider(
        provider: CloudProvider,
        prompt: String,
        history: List<ChatTurn>,
    ): CloudAiResult {
        return try {
            val request = OpenAiChatRequest(
                model = provider.model,
                messages = buildMessages(prompt, history),
                temperature = settings.temperature.toDouble(),
                maxTokens = settings.maxTokens.coerceIn(64, 2048),
            )

            val response = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                api.chatCompletion(
                    url = provider.endpoint,
                    authorization = "Bearer ${provider.apiKey}",
                    extraHeaders = provider.extraHeaders,
                    body = request,
                )
            } ?: return CloudAiResult.Failure("timeout de ${PROVIDER_TIMEOUT_MS / 1000}s")

            if (!response.isSuccessful) {
                val detail = runCatching { response.errorBody()?.string() }.getOrNull()
                    ?.take(240)
                    .orEmpty()
                val suffix = if (detail.isBlank()) "" else ": $detail"
                return CloudAiResult.Failure("HTTP ${response.code()}$suffix")
            }

            val text = response.body()
                ?.choices
                ?.firstOrNull()
                ?.message
                ?.content
                ?.trim()
                .orEmpty()

            if (text.isBlank()) {
                CloudAiResult.Failure("respuesta vacía")
            } else {
                CloudAiResult.Success(text, provider.displayName)
            }
        } catch (c: kotlinx.coroutines.CancellationException) {
            // No convertir una cancelación del usuario/timeout total en un fallback.
            throw c
        } catch (t: Throwable) {
            CloudAiResult.Failure(t.message ?: t::class.java.simpleName)
        }
    }

    private fun buildMessages(prompt: String, history: List<ChatTurn>): List<OpenAiMessage> {
        val addressBlock = settings.addressAs
            .takeIf { it.isNotBlank() }
            ?.let { "\nEl usuario prefiere que lo llames «$it» cuando sea natural." }
            .orEmpty()
        val messages = mutableListOf(
            OpenAiMessage("system", settings.cloudSystemPrompt + addressBlock),
        )

        // Evita duplicar el mensaje actual si el historial ya lo incluye.
        val turns = if (
            history.lastOrNull()?.fromUser == true &&
            history.last().text.trim() == prompt.trim()
        ) {
            history.dropLast(1)
        } else {
            history
        }

        turns.takeLast(12).forEach { turn ->
            messages += OpenAiMessage(
                role = if (turn.fromUser) "user" else "assistant",
                content = turn.text,
            )
        }
        messages += OpenAiMessage("user", prompt.trim())
        return messages
    }

    private fun providerCatalog(): List<CloudProvider> = listOf(
        CloudProvider(
            id = CloudKey.OPENROUTER.name.lowercase(),
            displayName = "OpenRouter",
            endpoint = "https://openrouter.ai/api/v1/chat/completions",
            model = "meta-llama/llama-3.3-70b-instruct:free",
            apiKey = settings.apiKeyFor(CloudKey.OPENROUTER),
            extraHeaders = mapOf(
                "HTTP-Referer" to "https://github.com/Monkey-D-Laion022/Jarvis-personal",
                "X-Title" to "Jarvis Local",
            ),
        ),
        CloudProvider(
            id = CloudKey.GROQ.name.lowercase(),
            displayName = "Groq",
            endpoint = "https://api.groq.com/openai/v1/chat/completions",
            model = "llama-3.1-8b-instant",
            apiKey = settings.apiKeyFor(CloudKey.GROQ),
        ),
        CloudProvider(
            id = CloudKey.HUGGINGFACE.name.lowercase(),
            displayName = "Hugging Face",
            endpoint = "https://router.huggingface.co/v1/chat/completions",
            model = "meta-llama/Llama-3.1-8B-Instruct",
            apiKey = settings.apiKeyFor(CloudKey.HUGGINGFACE),
        ),
        CloudProvider(
            id = CloudKey.KIMI.name.lowercase(),
            displayName = "Kimi (Moonshot)",
            endpoint = "https://api.moonshot.ai/v1/chat/completions",
            model = "moonshot-v1-8k",
            apiKey = settings.apiKeyFor(CloudKey.KIMI),
        ),
        CloudProvider(
            id = CloudKey.GLM.name.lowercase(),
            displayName = "GLM (Zhipu)",
            endpoint = "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            model = "glm-4-flash",
            apiKey = settings.apiKeyFor(CloudKey.GLM),
        ),
    )

    companion object {
        // 5 proveedores × 20 s = 100 s, dentro del timeout total de la nube
        // (110 s por defecto). Si un proveedor no contesta, se pasa al siguiente.
        private const val PROVIDER_TIMEOUT_MS = 20_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(75, TimeUnit.SECONDS)
            .build()
    }
}
