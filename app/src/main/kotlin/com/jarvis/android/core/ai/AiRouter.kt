package com.jarvis.android.core.ai

import com.jarvis.android.core.agent.AgentLoop
import com.jarvis.android.core.agent.AgentRouter
import com.jarvis.android.core.command.CommandProcessor
import com.jarvis.android.core.command.Effect
import com.jarvis.android.core.command.PendingAction
import com.jarvis.android.core.command.ReplyKind
import com.jarvis.android.core.data.Author
import com.jarvis.android.core.data.ChatMessage
import com.jarvis.android.core.persona.Persona
import com.jarvis.android.core.settings.SettingsStore
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** De dónde salió la respuesta, para mostrarlo en el chat. */
enum class AiSource(val label: String) {
    DEVICE_COMMAND("Dispositivo"),
    DEVICE_MODEL("Dispositivo"),
    CLOUD("Nube"),
    ERROR("Error"),
}

data class AiRouteResult(
    val text: String,
    val source: AiSource,
    /** Se persiste en `ChatMessage.kind` para poder mostrar el badge al reabrir la app. */
    val kind: String,
    val provider: String? = null,
    val effect: Effect? = null,
    /** Cantidad de herramientas que ejecutó el agente en este turno. */
    val agentSteps: Int = 0,
) {
    companion object {
        fun error(message: String): AiRouteResult = AiRouteResult(
            text = message,
            source = AiSource.ERROR,
            kind = "ERROR",
        )
    }
}

/**
 * Enrutador híbrido de Jarvis.
 */
class AiRouter(
    private val settings: SettingsStore,
    private val commandProcessor: CommandProcessor,
    private val agentRouter: AgentRouter,
    private val localJarvis: LocalJarvis,
    private val cloudAiEngine: CloudAiEngine,
    private val agentLoop: AgentLoop,
) {
    private val mutex = Mutex()
    private var pending: PendingAction? = null

    suspend fun route(
        prompt: String,
        history: List<ChatMessage>,
        onLocalDelta: suspend (String) -> Unit = {},
    ): AiRouteResult = mutex.withLock {
        val input = prompt.trim()
        if (input.isBlank()) {
            return@withLock AiRouteResult.error("Decime algo y te ayudo.")
        }

        // 1. Comandos conversacionales deterministas.
        val command = commandProcessor.process(
            rawInput = input,
            persona = Persona(addressAs = settings.addressAs),
            pending = pending,
        )
        pending = command.pending

        var limitationFallback: AiRouteResult? = null
        when (command.kind) {
            ReplyKind.UNKNOWN -> Unit
            ReplyKind.LIMITATION -> {
                limitationFallback = AiRouteResult(
                    text = command.text,
                    source = AiSource.DEVICE_COMMAND,
                    kind = "LOCAL_LIMITATION",
                )
            }
            else -> return@withLock AiRouteResult(
                text = command.text,
                source = AiSource.DEVICE_COMMAND,
                kind = "LOCAL_COMMAND",
                effect = command.effect,
            )
        }

        // 2. Herramientas locales del dispositivo.
        agentRouter.tryHandleLocally(input)?.let { toolResult ->
            return@withLock AiRouteResult(
                text = toolResult,
                source = AiSource.DEVICE_COMMAND,
                kind = "LOCAL_COMMAND",
            )
        }

        val cloudConfigured = cloudAiEngine.configuredProviders().isNotEmpty()
        val cloudPreferred = settings.useCloudMode || isComplexQuery(input)
        val localLoaded = settings.useLlmForChat && localJarvis.isModelLoaded()

        // 3. Modo agente: herramientas reales sobre la nube (F6).
        if (settings.agentEnabled && cloudConfigured) {
            val agent = tryAgent(input, history)
            if (agent != null) {
                return@withLock AiRouteResult(
                    text = agent.text,
                    source = AiSource.CLOUD,
                    kind = cloudBadge(agent.provider, agent.model),
                    provider = agent.provider,
                    agentSteps = agent.steps.size,
                )
            }
        }

        var cloudTried = false
        var localTried = false
        var lastCloudError: String? = null

        // 4. Nube primero si el usuario la eligió o la consulta es compleja.
        if (cloudPreferred) {
            if (cloudConfigured) {
                cloudTried = true
                when (val cloud = tryCloud(input, history)) {
                    is CloudAiResult.Success -> return@withLock fromCloud(cloud)
                    is CloudAiResult.Failure -> lastCloudError = cloud.message
                    is CloudAiResult.NotConfigured -> lastCloudError = cloud.message
                }
            } else {
                lastCloudError = "No hay API Keys de nube configuradas."
            }
        }

        // 4. Local si ya está cargado.
        if (!localTried && localLoaded) {
            localTried = true
            val local = tryLocal(input, history, onLocalDelta)
            if (local != null) {
                return@withLock AiRouteResult(
                    text = local,
                    source = AiSource.DEVICE_MODEL,
                    kind = "AI_LOCAL",
                )
            }
        }

        // 5. Si todavía no se probó la nube, se prueba ahora.
        if (!cloudTried && cloudConfigured) {
            cloudTried = true
            when (val cloud = tryCloud(input, history)) {
                is CloudAiResult.Success -> return@withLock fromCloud(cloud)
                is CloudAiResult.Failure -> lastCloudError = cloud.message
                is CloudAiResult.NotConfigured -> lastCloudError = cloud.message
            }
        }

        // 6. Último recurso: cargar el modelo local.
        if (!localTried && settings.useLlmForChat) {
            localTried = true
            val local = tryLocal(input, history, onLocalDelta)
            if (local != null) {
                return@withLock AiRouteResult(
                    text = local,
                    source = AiSource.DEVICE_MODEL,
                    kind = "AI_LOCAL",
                )
            }
        }

        limitationFallback?.let { return@withLock it }

        val detail = lastCloudError?.takeIf { it.isNotBlank() }
            ?.let { " Detalle: $it" }
            .orEmpty()
        return@withLock AiRouteResult.error(
            "No pude responder. Configurá una API Key en Ajustes → Proveedores de IA para el " +
                "Modo Nube, activá el modelo LLM o descargá un modelo local en la pestaña Modelos.$detail",
        )
    }

    fun resetPending() {
        pending = null
    }

    fun isCloudConfigured(): Boolean = cloudAiEngine.configuredProviders().isNotEmpty()

    fun configuredCloudProviders(): List<String> = cloudAiEngine.configuredProviderNames()

    private suspend fun tryLocal(
        prompt: String,
        history: List<ChatMessage>,
        onDelta: suspend (String) -> Unit,
    ): String? {
        if (!settings.useLlmForChat) return null

        if (!localJarvis.isModelLoaded()) {
            val loaded = withTimeoutOrNull(settings.localModelLoadTimeoutMs) {
                localJarvis.ensureModelLoaded().isSuccess
            } ?: false
            if (!loaded) return null
        }

        val builder = StringBuilder()
        var failureDetected = false
        var firstPiece = true

        val completed = withTimeoutOrNull(settings.localTimeoutMs) {
            localJarvis.generateReply(prompt, historyWithoutCurrent(prompt, history)).collect { piece ->
                builder.append(piece)
                if (firstPiece) {
                    firstPiece = false
                    failureDetected = looksLikeLocalFailureStart(piece)
                }
                if (!failureDetected) onDelta(piece)
            }
            true
        } ?: false

        if (!completed) return null

        val text = builder.toString().trim()
        return text.takeIf { it.isNotBlank() && !looksLikeLocalFailure(it) }
    }

    private suspend fun tryCloud(prompt: String, history: List<ChatMessage>): CloudAiResult {
        val turns = historyWithoutCurrent(prompt, history).map { message ->
            ChatTurn(
                fromUser = message.author == Author.USER,
                text = message.text,
            )
        }
        return withTimeoutOrNull(settings.cloudTimeoutMs) {
            cloudAiEngine.generateWithProvider(prompt, turns)
        } ?: CloudAiResult.Failure("timeout total de la nube")
    }

    private suspend fun tryAgent(
        prompt: String,
        history: List<ChatMessage>,
    ): AgentLoop.Result? {
        val turns = historyWithoutCurrent(prompt, history).map { message ->
            ChatTurn(
                fromUser = message.author == Author.USER,
                text = message.text,
            )
        }
        return withTimeoutOrNull(settings.cloudTimeoutMs * 2) {
            agentLoop.run(prompt, turns) { agentPrompt, agentHistory, systemPrompt ->
                cloudAiEngine.generateWithProvider(agentPrompt, agentHistory, systemPrompt)
            }
        }
    }

    private fun fromCloud(cloud: CloudAiResult.Success): AiRouteResult {
        return AiRouteResult(
            text = cloud.text,
            source = AiSource.CLOUD,
            kind = cloudBadge(cloud.provider, cloud.model),
            provider = cloud.provider,
        )
    }

    private fun cloudBadge(provider: String?, model: String?): String = buildString {
        append("AI_CLOUD:")
        append(provider.orEmpty().ifBlank { "proveedor" })
        model?.takeIf { it.isNotBlank() }?.let { value ->
            append('|')
            append(value)
        }
    }

    private fun historyWithoutCurrent(
        prompt: String,
        history: List<ChatMessage>,
    ): List<ChatMessage> {
        val last = history.lastOrNull() ?: return emptyList()
        return if (last.author == Author.USER && last.text.trim() == prompt.trim()) {
            history.dropLast(1)
        } else {
            history
        }
    }

    private fun isComplexQuery(text: String): Boolean {
        val lower = text.lowercase()
        if (lower.length > 160) return true
        return COMPLEX_KEYWORDS.any { lower.contains(it) }
    }

    private fun looksLikeLocalFailure(text: String): Boolean =
        failurePrefixes.any { text.startsWith(it) }

    private fun looksLikeLocalFailureStart(text: String): Boolean =
        failurePrefixes.any { text.startsWith(it) }

    private companion object {
        val failurePrefixes = listOf(
            "No hay modelo",
            "No se pudo cargar",
            "No pude cargar",
            "Modo local activo",
            "Error:",
        )

        val COMPLEX_KEYWORDS = listOf(
            "explica", "explícame", "explícame", "analiza", "compara", "razona",
            "por qué", "porque", "cómo funciona", "como funciona", "escribe",
            "redacta", "resume", "resumen", "traduce", "código", "codigo",
            "plan", "estrategia", "historia", "filosofía", "filosofia",
            "consecuencias",
        )
    }
}
