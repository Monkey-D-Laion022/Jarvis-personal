import com.jarvis.android.core.ai.AiRouteResult
import com.jarvis.android.core.ai.AiSource
import com.jarvis.android.core.command.Effect
import com.jarvis.android.core.settings.CloudKey
import com.jarvis.android.core.settings.SettingsStore
import com.jarvis.android.core.voice.ElevenLabsVoices
import kotlinx.coroutines.cancelAndJoin
    val voiceEnabled: Boolean = true,
    val useCloudMode: Boolean = false,
    val useCloudVoice: Boolean = false,
    val cloudVoiceProvider: String = "ElevenLabs",
    val cloudKeys: Map<CloudKey, String> = emptyMap(),
    val configuredCloudProviders: List<String> = emptyList(),
    val elevenLabsApiKey: String = "",
    val elevenLabsVoiceId: String = ElevenLabsVoices.DEFAULT_VOICE_ID,
    val elevenLabsQuota: String = "",
    val elevenLabsRemaining: Int = SettingsStore.ELEVENLABS_FREE_QUOTA,
    val addressAs: String = "",
    private val router = container.aiRouter
    private val cloudVoice = container.cloudVoiceEngine
                        "Hola. Soy Jarvis. Funciono en el teléfono con comandos locales y un modelo " +
                            "GGUF opcional. Si configurás una API Key en Ajustes, puedo usar el Modo Nube " +
                            "gratuito como respaldo y una voz más natural con ElevenLabs.",
                    voiceEnabled = settings.voiceEnabled,
                    useCloudMode = settings.useCloudMode,
                    useCloudVoice = settings.useCloudVoice,
                    cloudVoiceProvider = settings.cloudVoiceProvider,
                    elevenLabsApiKey = settings.elevenLabsApiKey,
                    elevenLabsVoiceId = settings.elevenLabsVoiceId,
                    addressAs = settings.addressAs,
                    elevenLabsQuota = cloudVoice.quotaStatus(),
                    elevenLabsRemaining = settings.elevenLabsRemaining(),
                    cloudKeys = currentCloudKeys(),
                    configuredCloudProviders = router.configuredCloudProviders(),
                        status = thinkingStatus(),
                val streamed = StringBuilder()
                val result = try {
                    router.route(msg, history) { piece ->
                        streamed.append(piece)
                        val partial = streamed.toString()
                        _ui.update { st ->
                            st.copy(
                                messages = st.messages.map { m ->
                                    if (m.id == assistant.id) m.copy(text = partial) else m
                                },
                            )
                        }
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    AiRouteResult.error("Error: ${t.message ?: "falló la generación"}")
                if (result.effect == Effect.CLEAR_HISTORY) {
                    chatRepo.clear()
                    router.resetPending()
                }

                val finalText = result.text.trim().ifBlank { "(sin respuesta)" }
                chatRepo.addAssistantMessage(finalText, kind = result.kind)
                    it.copy(
                        messages = finalMessages,
                        isGenerating = false,
                        status = statusFor(result),
                        elevenLabsQuota = cloudVoice.quotaStatus(),
                        elevenLabsRemaining = settings.elevenLabsRemaining(),
                    )
                }

                if (settings.voiceEnabled && result.source != AiSource.ERROR) {
                    cloudVoice.speak(finalText)
                    cloudVoice.quotaWarning()?.let { warning ->
                        _ui.update { it.copy(status = warning) }
                    }
                    it.copy(
                        messages = chatRepo.listMessages(),
                        isGenerating = false,
                        status = err,
                    )
        val running = genJob
        genJob = null
        cloudVoice.stop()
        viewModelScope.launch {
            running?.cancelAndJoin()
            val persisted = chatRepo.listMessages()
            _ui.update {
                it.copy(
                    messages = persisted,
                    isGenerating = false,
                    status = "Generación detenida.",
                )
            }
        }
        val running = genJob
        genJob = null
        cloudVoice.stop()
            running?.cancelAndJoin()
            router.resetPending()
    fun toggleVoiceEnabled(v: Boolean) {
        settings.voiceEnabled = v
        if (!v) cloudVoice.stop()
        _ui.update { it.copy(voiceEnabled = v) }
    }

    fun toggleCloudMode(v: Boolean) {
        settings.useCloudMode = v
        val configured = router.configuredCloudProviders()
        _ui.update {
            it.copy(
                useCloudMode = v,
                configuredCloudProviders = configured,
                status = if (v && configured.isEmpty()) {
                    "Modo Nube activo, pero todavía no hay API Keys configuradas."
                } else if (v) {
                    "Modo Nube activo. Proveedores: ${configured.joinToString()}."
                } else {
                    "Modo Nube desactivado. Prioridad: dispositivo."
                },
            )
        }
    }

    fun toggleCloudVoice(v: Boolean) {
        settings.useCloudVoice = v
        _ui.update {
            it.copy(
                useCloudVoice = v,
                elevenLabsQuota = cloudVoice.quotaStatus(),
                elevenLabsRemaining = settings.elevenLabsRemaining(),
                status = if (v) "Voz en la nube activada (ElevenLabs)." else "Voz nativa de Android.",
            )
        }
    }

    fun setCloudKey(key: CloudKey, value: String) {
        settings.setApiKey(key, value)
        val configured = router.configuredCloudProviders()
        _ui.update {
            it.copy(
                cloudKeys = currentCloudKeys(),
                configuredCloudProviders = configured,
                status = if (configured.isEmpty()) {
                    "Sin proveedores de nube configurados."
                } else {
                    "Proveedores de nube: ${configured.joinToString()}."
                },
            )
        }
    }

    fun setElevenLabsKey(value: String) {
        settings.elevenLabsApiKey = value
        _ui.update {
            it.copy(
                elevenLabsApiKey = settings.elevenLabsApiKey,
                elevenLabsQuota = cloudVoice.quotaStatus(),
                elevenLabsRemaining = settings.elevenLabsRemaining(),
            )
        }
    }

    fun setElevenLabsVoice(voiceId: String) {
        settings.elevenLabsVoiceId = voiceId
        _ui.update { it.copy(elevenLabsVoiceId = settings.elevenLabsVoiceId) }
    }

    fun setAddressAs(value: String) {
        settings.addressAs = value
        _ui.update { it.copy(addressAs = settings.addressAs) }
    }

    /** Se llama al abrir Ajustes para refrescar cuota y claves guardadas. */
    fun refreshVoiceState() {
        _ui.update {
            it.copy(
                useCloudMode = settings.useCloudMode,
                useCloudVoice = settings.useCloudVoice,
                voiceEnabled = settings.voiceEnabled,
                elevenLabsQuota = cloudVoice.quotaStatus(),
                elevenLabsRemaining = settings.elevenLabsRemaining(),
                elevenLabsApiKey = settings.elevenLabsApiKey,
                elevenLabsVoiceId = settings.elevenLabsVoiceId,
                cloudKeys = currentCloudKeys(),
                configuredCloudProviders = router.configuredCloudProviders(),
                addressAs = settings.addressAs,
            )
        }
    }

        // El contenedor vive en la Application: no liberamos el TTS de forma
        // definitiva acá, solo detenemos la reproducción en curso.
        cloudVoice.stop()
        voice.stopSpeaking()

    private fun thinkingStatus(): String = if (settings.useCloudMode) {
        "Consultando la nube…"
    } else {
        "Pensando en el dispositivo…"
    }

    private fun statusFor(result: AiRouteResult): String = when (result.source) {
        AiSource.CLOUD -> "Respondió la nube (${result.provider ?: "proveedor"})."
        AiSource.DEVICE_MODEL -> "Respondió el dispositivo (modelo local)."
        AiSource.DEVICE_COMMAND -> "Respuesta local del dispositivo."
        AiSource.ERROR -> "No pude responder."
    }

    private fun currentCloudKeys(): Map<CloudKey, String> =
        CloudKey.entries.associateWith { settings.apiKeyFor(it) }
