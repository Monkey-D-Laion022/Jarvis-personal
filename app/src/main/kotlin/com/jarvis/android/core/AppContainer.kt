package com.jarvis.android.core

import android.content.Context
import com.jarvis.android.core.agent.AgentRouter
import com.jarvis.android.core.agent.ToolRegistry
import com.jarvis.android.core.ai.AiEngine
import com.jarvis.android.core.ai.AiRouter
import com.jarvis.android.core.ai.CloudAiEngine
import com.jarvis.android.core.ai.LocalJarvis
import com.jarvis.android.core.ai.ModelRepository
import com.jarvis.android.core.command.CommandProcessor
import com.jarvis.android.core.data.ChatRepository
import com.jarvis.android.core.data.JarvisDatabase
import com.jarvis.android.core.data.JarvisDb
import com.jarvis.android.core.data.MemoryRepository
import com.jarvis.android.core.settings.SettingsStore
import com.jarvis.android.core.voice.CloudVoiceEngine
import com.jarvis.android.core.voice.VoiceController

/**
 * Único lugar donde se arma todo el grafo de dependencias de la app.
 * Lo crea JarvisApp una sola vez. Si agregás una clase nueva que otras necesitan,
 * se instancia acá y se expone como `val`.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settings = SettingsStore(appContext)

    // SQLite clásica (archivo jarvis.db): memorias y notas.
    val db = JarvisDb(appContext)
    val memoryRepository = MemoryRepository(db)

    // Room (archivo jarvis_chat.db): historial del chat.
    val chatDatabase = JarvisDatabase.create(appContext)
    val chatRepository = ChatRepository(chatDatabase.chatDao())

    val modelRepository = ModelRepository(appContext)

    val toolRegistry = ToolRegistry(appContext, memoryRepository)
    val agentRouter = AgentRouter(toolRegistry)
    val localJarvis = LocalJarvis(appContext, settings, modelRepository, memoryRepository, agentRouter)

    val commandProcessor = CommandProcessor()
    val cloudAiEngine = CloudAiEngine(settings)

    val aiRouter = AiRouter(
        settings = settings,
        commandProcessor = commandProcessor,
        agentRouter = agentRouter,
        localJarvis = localJarvis,
        cloudAiEngine = cloudAiEngine,
    )

    /** Adaptador para código que solo conoce la interfaz AiEngine. */
    val aiEngine: AiEngine = cloudAiEngine

    val voice = VoiceController(appContext)
    val cloudVoiceEngine = CloudVoiceEngine(appContext, settings, voice)
}
