package com.jarvis.android.core.ai

import com.jarvis.android.core.agent.AgentRouter
import com.jarvis.android.core.data.ChatMessage
import com.jarvis.android.core.data.MemoryRepository
import com.jarvis.android.core.settings.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class LocalJarvis(
    private val context: android.content.Context,
    private val settings: SettingsStore,
    private val modelRepo: ModelRepository,
    private val memory: MemoryRepository,
    private val router: AgentRouter,
) {
    fun isModelLoaded(): Boolean = false
    fun loadedModelId(): String? = null
    fun systemInfo(): String = "Motor local desactivado en esta build (nube activa)."

    suspend fun ensureModelLoaded(): Result<ModelSpec> =
        Result.failure(IllegalStateException("El motor local está desactivado en esta versión."))

    fun unload() { /* nada */ }

    fun generateReply(userText: String, history: List<ChatMessage>): Flow<String> = flow {
        emit("El modelo local está desactivado. Usá el Modo Nube en Ajustes.")
    }
}
