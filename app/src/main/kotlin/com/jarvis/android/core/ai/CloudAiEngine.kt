package com.jarvis.android.core.ai

import com.jarvis.android.core.ai.providers.ChatApi
import com.jarvis.android.core.ai.providers.OkHttpChatApi
import com.jarvis.android.core.ai.providers.ProviderCatalog
import com.jarvis.android.core.ai.providers.ProviderKeys
import com.jarvis.android.core.ai.providers.ProviderRouter
import com.jarvis.android.core.ai.providers.ProviderStateStore
import com.jarvis.android.core.ai.providers.RouterConfig
import com.jarvis.android.core.ai.providers.RouterOutcome
import com.jarvis.android.core.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Proveedor ya configurado, con la forma que consumía el código anterior.
 * `apiKey` queda vacío a propósito: la clave vive cifrada y no se expone en la UI.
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
    data class Success(
        val text: String,
        val provider: String,
        val model: String? = null,
    ) : CloudAiResult

    data class Failure(val message: String) : CloudAiResult
    data class NotConfigured(val message: String) : CloudAiResult
}

/**
 * Motor de nube. La selección real de proveedor/modelo la hace [ProviderRouter];
 * esta clase conserva la API pública que ya usaba el resto de la app.
 */
class CloudAiEngine(
    private val settings: SettingsStore,
    catalog: ProviderCatalog,
    keys: ProviderKeys,
    states: ProviderStateStore,
    api: ChatApi = OkHttpChatApi(),
) : AiEngine {

    override val id: String = "cloud"

    private val router = ProviderRouter(
        catalog = catalog,
        keys = keys,
        states = states,
        api = api,
        config = SettingsRouterConfig(settings),
    )

    fun configuredProviders(): List<CloudProvider> = router.configuredProviders().map { provider ->
        CloudProvider(
            id = provider.id,
            displayName = provider.displayName,
            endpoint = provider.chatUrl(),
            model = provider.chatModels().firstOrNull()?.id.orEmpty(),
            apiKey = "",
            extraHeaders = provider.extraHeaders,
        )
    }

    fun configuredProviderNames(): List<String> = router.configuredProviderNames()

    suspend fun generateWithProvider(
        prompt: String,
        history: List<ChatTurn>,
        systemPromptOverride: String? = null,
    ): CloudAiResult = withContext(Dispatchers.IO) {
        when (val outcome = router.generate(prompt, history, systemPromptOverride)) {
            is RouterOutcome.Success -> CloudAiResult.Success(
                text = outcome.text,
                provider = outcome.providerName,
                model = outcome.modelId,
            )
            is RouterOutcome.AllFailed -> CloudAiResult.Failure(outcome.message)
            is RouterOutcome.NotConfigured -> CloudAiResult.NotConfigured(outcome.message)
        }
    }

    override suspend fun generate(prompt: String, history: List<ChatTurn>): AiResult =
        when (val result = generateWithProvider(prompt, history)) {
            is CloudAiResult.Success -> AiResult.Success(result.text)
            is CloudAiResult.Failure -> AiResult.Failure(result.message)
            is CloudAiResult.NotConfigured -> AiResult.Unavailable(result.message)
        }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpChatApi.defaultClient()
    }
}

private class SettingsRouterConfig(
    private val settings: SettingsStore,
) : RouterConfig {
    override val temperature: Float get() = settings.temperature
    override val maxTokens: Int get() = settings.maxTokens
    override val cloudSystemPrompt: String get() = settings.cloudSystemPrompt
    override val addressAs: String get() = settings.addressAs
    override val privateMode: Boolean get() = settings.cloudPrivateMode
}
