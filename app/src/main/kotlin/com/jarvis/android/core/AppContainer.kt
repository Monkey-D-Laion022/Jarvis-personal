package com.jarvis.android.core

import android.content.Context
import com.jarvis.android.core.agent.AgentLoop
import com.jarvis.android.core.agent.AgentRouter
import com.jarvis.android.core.agent.ToolRegistry
import com.jarvis.android.core.ai.AiEngine
import com.jarvis.android.core.ai.AiRouter
import com.jarvis.android.core.ai.CloudAiEngine
import com.jarvis.android.core.ai.LocalJarvis
import com.jarvis.android.core.ai.ModelRepository
import com.jarvis.android.core.ai.providers.ChatApi
import com.jarvis.android.core.ai.providers.OkHttpChatApi
import com.jarvis.android.core.ai.providers.ProviderRegistry
import com.jarvis.android.core.ai.providers.ProviderStateStore
import com.jarvis.android.core.ai.providers.SecureApiKeyStore
import com.jarvis.android.core.command.CommandProcessor
import com.jarvis.android.core.data.ChatRepository
import com.jarvis.android.core.data.JarvisDatabase
import com.jarvis.android.core.data.JarvisDb
import com.jarvis.android.core.data.MemoryRepository
import com.jarvis.android.core.devices.DeviceLinkManager
import com.jarvis.android.core.devices.DeviceLinkStore
import com.jarvis.android.core.home.HomeAssistantClient
import com.jarvis.android.core.settings.CloudKey
import com.jarvis.android.core.settings.SettingsStore
import com.jarvis.android.core.voice.CloudVoiceEngine
import com.jarvis.android.core.voice.VoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Único lugar donde se arma todo el grafo de dependencias de la app.
 * Lo crea JarvisApp una sola vez. Si agregás una clase nueva que otras necesitan,
 * se instancia acá y se expone como `val`.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings = SettingsStore(appContext)

    // SQLite clásica (archivo jarvis.db): memorias y notas.
    val db = JarvisDb(appContext)
    val memoryRepository = MemoryRepository(db)

    // Room (archivo jarvis_chat.db): historial del chat.
    val chatDatabase = JarvisDatabase.create(appContext)
    val chatRepository = ChatRepository(chatDatabase.chatDao())

    val modelRepository = ModelRepository(appContext)

    val voice = VoiceController(appContext)
    val cloudVoiceEngine = CloudVoiceEngine(appContext, settings, voice)

    // F1: catálogo editable, claves cifradas y estado de proveedores.
    private val providerHttpClient = ProviderRegistry.defaultHttpClient()
    val providerRegistry = ProviderRegistry(
        context = appContext,
        http = providerHttpClient,
    )
    val secureKeys = SecureApiKeyStore.create(appContext)
    val providerStates = ProviderStateStore.create(appContext)
    val chatApi: ChatApi = OkHttpChatApi(providerHttpClient)

    // F5: Home Assistant directo por REST, con token cifrado.
    val homeAssistant = HomeAssistantClient(
        settings = settings,
        keys = secureKeys,
        http = providerHttpClient,
    )

    // F4: conexión LAN entre dispositivos, con emparejamiento y AES-GCM.
    val deviceLinkManager = DeviceLinkManager(
        context = appContext,
        store = DeviceLinkStore(appContext),
        voice = voice,
    )

    val toolRegistry = ToolRegistry(
        context = appContext,
        memory = memoryRepository,
        home = homeAssistant,
        devices = deviceLinkManager,
    )
    val agentRouter = AgentRouter(toolRegistry)
    val agentLoop = AgentLoop(toolRegistry)
    val localJarvis = LocalJarvis(appContext, settings, modelRepository, memoryRepository, agentRouter)

    val commandProcessor = CommandProcessor()

    val cloudAiEngine = CloudAiEngine(
        settings = settings,
        catalog = providerRegistry,
        keys = secureKeys,
        states = providerStates,
        api = chatApi,
    )

    val aiRouter = AiRouter(
        settings = settings,
        commandProcessor = commandProcessor,
        agentRouter = agentRouter,
        localJarvis = localJarvis,
        cloudAiEngine = cloudAiEngine,
        agentLoop = agentLoop,
    )

    /** Adaptador para código que solo conoce la interfaz AiEngine. */
    val aiEngine: AiEngine = cloudAiEngine

    init {
        migrateLegacyCloudKeys()
        // Abrir sockets en segundo plano: la red no puede bloquear el hilo principal.
        appScope.launch { deviceLinkManager.start() }
    }

    /**
     * Las versiones anteriores guardaban las API Keys en texto plano dentro de
     * `jarvis_settings`. Se cifran una vez y se borra la copia plana.
     */
    private fun migrateLegacyCloudKeys() {
        val mapping = mapOf(
            CloudKey.OPENROUTER to "openrouter",
            CloudKey.GROQ to "groq",
            CloudKey.HUGGINGFACE to "huggingface",
            CloudKey.KIMI to "kimi",
            CloudKey.GLM to "zai",
        )
        mapping.forEach { (legacyKey, providerId) ->
            val legacyValue = settings.apiKeyFor(legacyKey).trim()
            if (legacyValue.isBlank()) return@forEach
            val alreadyMigrated = secureKeys.has(providerId)
            if (!alreadyMigrated && secureKeys.put(providerId, legacyValue)) {
                settings.setApiKey(legacyKey, "")
            } else if (alreadyMigrated) {
                settings.setApiKey(legacyKey, "")
            }
        }
    }
}
