import com.jarvis.android.core.ai.AiRouter
import com.jarvis.android.core.ai.CloudAiEngine
import com.jarvis.android.core.voice.CloudVoiceEngine
    val cloudAiEngine = CloudAiEngine(settings)
    val aiRouter = AiRouter(
        settings = settings,
        commandProcessor = commandProcessor,
        agentRouter = agentRouter,
        localJarvis = localJarvis,
        cloudAiEngine = cloudAiEngine,
    )

    /** Adaptador para pantallas antiguas que solo conocen [AiEngine]. */
    val aiEngine: AiEngine = cloudAiEngine
    val cloudVoiceEngine = CloudVoiceEngine(appContext, settings, voice)
