package com.jarvis.android.core.ai.providers

import com.jarvis.android.core.ai.ChatTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Resultado del router: qué proveedor y qué modelo respondieron. */
sealed interface RouterOutcome {
    data class Success(
        val text: String,
        val providerId: String,
        val providerName: String,
        val modelId: String,
    ) : RouterOutcome

    data class AllFailed(val message: String) : RouterOutcome

    data class NotConfigured(val message: String) : RouterOutcome
}

/**
 * Elige proveedor y modelo, salta los que están en enfriamiento o muertos y
 * devuelve el primero que responda.
 *
 * Reglas de rotación:
 * - 401/403: la clave es inválida para todo el proveedor; se salta entero.
 * - 429/402: el límite es del proveedor; se enfría el proveedor y se sigue.
 * - 404/400: puede ser un modelo retirado; se marca ese modelo y se prueba otro.
 * - 5xx o red: falla del proveedor; se enfría un rato y se sigue.
 *
 * Nunca se rota entre cuentas: solo entre proveedores y modelos del catálogo.
 */
class ProviderRouter(
    private val catalog: ProviderCatalog,
    private val keys: ProviderKeys,
    private val states: ProviderStateStore,
    private val api: ChatApi,
    private val config: RouterConfig,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    fun orderedProviders(): List<ProviderDef> =
        orderProviders(catalog, states.providerOrder())

    fun configuredProviders(): List<ProviderDef> = orderedProviders().filter { provider ->
        keys.apiKeyFor(provider.id).isNotBlank() && states.providerState(provider.id).enabled
    }

    fun configuredProviderNames(): List<String> = configuredProviders().map { it.displayName }

    suspend fun generate(
        prompt: String,
        history: List<ChatTurn>,
        systemPromptOverride: String? = null,
    ): RouterOutcome {
        val providers = configuredProviders()
        if (providers.isEmpty()) {
            return RouterOutcome.NotConfigured(
                "Modo Nube activo, pero no hay API Keys configuradas en Ajustes.",
            )
        }

        val errors = mutableListOf<String>()
        val messages = buildMessages(prompt, history, systemPromptOverride)

        for (provider in providers) {
            val providerState = states.providerState(provider.id)
            val currentTime = now()
            if (providerState.cooldownUntil > currentTime) {
                errors += "${provider.displayName}: en espera por límite o error reciente."
                continue
            }
            if (providerState.invalidKey) {
                errors += "${provider.displayName}: la API Key figura como inválida."
                continue
            }

            val apiKey = keys.apiKeyFor(provider.id)
            var candidates = candidateModels(provider, currentTime)
            if (candidates.isEmpty()) {
                candidates = discoverIfPossible(provider, apiKey)
            }

            if (candidates.isEmpty()) {
                errors += "${provider.displayName}: no hay modelos utilizables."
                continue
            }

            var providerWideFailure = false
            for (model in candidates.take(MAX_MODELS_PER_ATTEMPT)) {
                if (providerWideFailure) break
                val call = ChatCall(
                    provider = provider,
                    modelId = model.id,
                    apiKey = apiKey,
                    messages = messages,
                    temperature = config.temperature.toDouble().coerceIn(0.0, 2.0),
                    maxTokens = config.maxTokens.coerceIn(64, 4096),
                )

                val outcome = try {
                    withTimeoutOrNull(PROVIDER_CALL_TIMEOUT_MS) { api.chat(call) }
                        ?: ChatOutcome.NetworkError(
                            "timeout de ${PROVIDER_CALL_TIMEOUT_MS / 1000}s",
                        )
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    ChatOutcome.NetworkError(t.message ?: t::class.java.simpleName)
                }

                when (outcome) {
                    is ChatOutcome.Success -> {
                        states.recordSuccess(
                            providerId = provider.id,
                            modelId = model.id,
                            latencyMs = outcome.latencyMs,
                            promptTokens = outcome.promptTokens,
                            completionTokens = outcome.completionTokens,
                        )
                        return RouterOutcome.Success(
                            text = outcome.text,
                            providerId = provider.id,
                            providerName = provider.displayName,
                            modelId = model.id,
                        )
                    }

                    is ChatOutcome.HttpError -> {
                        val detail = outcome.message.ifBlank { "HTTP ${outcome.code}" }
                        states.recordFailure(provider.id, model.id, detail)
                        errors += "${provider.displayName} · ${model.id}: HTTP ${outcome.code}"

                        when (outcome.code) {
                            401, 403 -> {
                                states.recordInvalidKey(provider.id, detail)
                                providerWideFailure = true
                            }
                            402 -> {
                                states.recordProviderCooldown(
                                    provider.id,
                                    now() + PAYMENT_COOLDOWN_MS,
                                    detail,
                                )
                                providerWideFailure = true
                            }
                            429 -> {
                                states.recordProviderCooldown(
                                    provider.id,
                                    now() + (outcome.retryAfterMs ?: RATE_LIMIT_COOLDOWN_MS),
                                    detail,
                                )
                                providerWideFailure = true
                            }
                            404 -> {
                                states.recordDeadModel(provider.id, model.id, detail)
                            }
                            in 500..599 -> {
                                states.recordProviderCooldown(
                                    provider.id,
                                    now() + SERVER_COOLDOWN_MS,
                                    detail,
                                )
                                providerWideFailure = true
                            }
                            else -> Unit
                        }
                    }

                    is ChatOutcome.NetworkError -> {
                        states.recordFailure(provider.id, model.id, outcome.message)
                        states.recordProviderCooldown(
                            provider.id,
                            now() + NETWORK_COOLDOWN_MS,
                            outcome.message,
                        )
                        errors += "${provider.displayName}: ${outcome.message}"
                        providerWideFailure = true
                    }

                    is ChatOutcome.InvalidResponse -> {
                        states.recordFailure(provider.id, model.id, outcome.message)
                        errors += "${provider.displayName} · ${model.id}: ${outcome.message}"
                    }
                }
            }
        }

        return RouterOutcome.AllFailed(
            "Todos los proveedores de la nube fallaron. " +
                errors.joinToString(" | ").take(700),
        )
    }

    private suspend fun discoverIfPossible(
        provider: ProviderDef,
        apiKey: String,
    ): List<ModelDef> {
        if (!provider.supportsModelDiscovery) return emptyList()
        return when (val result = api.listModels(provider, apiKey)) {
            is ModelsOutcome.Success -> {
                states.setDiscoveredModels(provider.id, result.ids)
                result.ids.map { id ->
                    provider.models.firstOrNull { it.id == id } ?: ModelDef(id)
                }
            }
            is ModelsOutcome.Failure -> emptyList()
        }
    }

    private fun candidateModels(provider: ProviderDef, currentTime: Long): List<ModelDef> {
        val discovered = states.discoveredModels(provider.id)
        val base = if (discovered.isNotEmpty()) {
            discovered.map { id -> provider.models.firstOrNull { it.id == id } ?: ModelDef(id) }
        } else {
            provider.chatModels()
        }
        return base.filter { model ->
            val modelState = states.modelState(provider.id, model.id)
            modelState.enabled && !modelState.dead && modelState.cooldownUntil <= currentTime
        }
    }

    private fun buildMessages(
        prompt: String,
        history: List<ChatTurn>,
        systemPromptOverride: String?,
    ): List<ChatMessageDto> {
        val addressBlock = config.addressAs
            .takeIf { it.isNotBlank() }
            ?.let { "\nEl usuario prefiere que lo llames «$it» cuando sea natural." }
            .orEmpty()

        val systemPrompt = systemPromptOverride?.takeIf { it.isNotBlank() }
            ?: config.cloudSystemPrompt
        val messages = mutableListOf(
            ChatMessageDto("system", systemPrompt + addressBlock),
        )

        if (!config.privateMode) {
            val turns = if (
                history.lastOrNull()?.fromUser == true &&
                history.last().text.trim() == prompt.trim()
            ) {
                history.dropLast(1)
            } else {
                history
            }
            turns.takeLast(MAX_HISTORY_TURNS).forEach { turn ->
                messages += ChatMessageDto(
                    role = if (turn.fromUser) "user" else "assistant",
                    content = turn.text,
                )
            }
        }

        messages += ChatMessageDto("user", prompt.trim())
        return messages
    }

    internal companion object {
        const val MAX_HISTORY_TURNS = 12
        const val MAX_MODELS_PER_ATTEMPT = 5
        const val PROVIDER_CALL_TIMEOUT_MS = 25_000L
        const val RATE_LIMIT_COOLDOWN_MS = 60_000L
        const val PAYMENT_COOLDOWN_MS = 6L * 60L * 60L * 1_000L
        const val SERVER_COOLDOWN_MS = 30_000L
        const val NETWORK_COOLDOWN_MS = 30_000L
    }
}
