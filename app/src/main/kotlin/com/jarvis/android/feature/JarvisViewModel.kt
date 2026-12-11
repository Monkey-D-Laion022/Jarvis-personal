package com.jarvis.android.feature

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.android.JarvisApp
import com.jarvis.android.core.ai.AiRouteResult
import com.jarvis.android.core.ai.AiSource
import com.jarvis.android.core.ai.DownloadState
import com.jarvis.android.core.ai.ModelCatalog
import com.jarvis.android.core.ai.ModelSpec
import com.jarvis.android.core.command.Effect
import com.jarvis.android.core.data.Author
import com.jarvis.android.core.data.ChatMessage
import com.jarvis.android.core.settings.CloudKey
import com.jarvis.android.core.settings.SettingsStore
import com.jarvis.android.core.voice.ElevenLabsVoices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class JarvisUiState(
    val messages: List<ChatMessage> = emptyList(),
    val input: String = "",
    val isGenerating: Boolean = false,
    val isDownloading: Boolean = false,
    val download: DownloadState? = null,
    val models: List<ModelSpec> = ModelCatalog.models,
    val installedModelIds: Set<String> = emptySet(),
    val selectedModelId: String? = null,
    val status: String = "Listo. Modelo local no verificado en este dispositivo.",
    val memories: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    val listening: Boolean = false,
    val useLlm: Boolean = true,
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
)

class JarvisViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as JarvisApp).container
    private val chatRepo = container.chatRepository
    private val memoryRepo = container.memoryRepository
    private val modelRepo = container.modelRepository
    private val settings = container.settings
    private val jarvis = container.localJarvis
    private val router = container.aiRouter
    private val voice = container.voice
    private val cloudVoice = container.cloudVoiceEngine

    private val _ui = MutableStateFlow(JarvisUiState())
    val ui: StateFlow<JarvisUiState> = _ui.asStateFlow()

    private var genJob: Job? = null
    private var nextLocalId = -1L

    init {
        viewModelScope.launch {
            val msgs = chatRepo.listMessages()
            val greeting = if (msgs.isEmpty()) {
                listOf(
                    chatRepo.addAssistantMessage(
                        "Hola. Soy Jarvis. Funciono en el teléfono con comandos locales y un modelo " +
                            "GGUF opcional. Si configurás una API Key en Ajustes, puedo usar el Modo Nube " +
                            "gratuito como respaldo y una voz más natural con ElevenLabs.",
                        kind = null,
                    )
                )
            } else {
                msgs
            }
            refreshModels()
            _ui.update {
                it.copy(
                    messages = greeting,
                    selectedModelId = settings.selectedModelId ?: ModelCatalog.recommended().id,
                    useLlm = settings.useLlmForChat,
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
                )
            }
            refreshMemory()
        }
    }

    fun onInput(v: String) {
        _ui.update { it.copy(input = v) }
    }

    fun send(text: String = _ui.value.input) {
        val msg = text.trim()
        if (msg.isBlank() || _ui.value.isGenerating) return
        _ui.update { it.copy(input = "") }
        genJob = viewModelScope.launch {
            try {
                val user = chatRepo.addUserMessage(msg)
                val history = _ui.value.messages + user
                val assistant = ChatMessage(
                    id = nextLocalId--,
                    author = Author.ASSISTANT,
                    text = "",
                )
                _ui.update {
                    it.copy(
                        messages = history + assistant,
                        isGenerating = true,
                        status = thinkingStatus(),
                    )
                }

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
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    AiRouteResult.error("Error: ${t.message ?: "falló la generación"}")
                }

                if (result.effect == Effect.CLEAR_HISTORY) {
                    chatRepo.clear()
                    router.resetPending()
                }

                val finalText = result.text.trim().ifBlank { "(sin respuesta)" }
                chatRepo.addAssistantMessage(finalText, kind = result.kind)
                val finalMessages = chatRepo.listMessages()
                _ui.update {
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
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                val err = "Error: ${t.message ?: "falló la generación"}"
                chatRepo.addAssistantMessage(err, kind = "ERROR")
                _ui.update {
                    it.copy(
                        messages = chatRepo.listMessages(),
                        isGenerating = false,
                        status = err,
                    )
                }
            }
        }
    }

    fun stop() {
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
    }

    fun clearChat() {
        val running = genJob
        genJob = null
        cloudVoice.stop()
        viewModelScope.launch {
            running?.cancelAndJoin()
            chatRepo.clear()
            router.resetPending()
            jarvis.unload()
            val greeting = chatRepo.addAssistantMessage("Chat limpio. Jarvis listo.", kind = null)
            _ui.update { it.copy(messages = listOf(greeting), status = "Chat borrado.") }
        }
    }

    fun selectModel(id: String) {
        settings.selectedModelId = id
        _ui.update {
            it.copy(
                selectedModelId = id,
                status = "Modelo seleccionado: ${ModelCatalog.byId(id)?.displayName ?: id}",
            )
        }
    }

    fun downloadModel(spec: ModelSpec) {
        if (_ui.value.isDownloading) return
        viewModelScope.launch {
            _ui.update { it.copy(isDownloading = true, status = "Descargando ${spec.displayName}…") }
            modelRepo.download(spec).collect { st ->
                _ui.update { it.copy(download = st) }
                if (st.done) {
                    settings.selectedModelId = spec.id
                    refreshModels()
                    _ui.update {
                        it.copy(
                            isDownloading = false,
                            status = "Modelo descargado: ${spec.displayName}",
                            selectedModelId = spec.id,
                        )
                    }
                } else if (st.error != null) {
                    _ui.update { it.copy(isDownloading = false, status = "Descarga falló: ${st.error}") }
                }
            }
        }
    }

    fun importModel(uri: Uri, spec: ModelSpec) {
        viewModelScope.launch {
            runCatching {
                val input = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?: error("No se pudo abrir el archivo")
                val tmp = File(getApplication<Application>().cacheDir, "import.gguf")
                input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                modelRepo.importModel(tmp, spec)
                tmp.delete()
                settings.selectedModelId = spec.id
                refreshModels()
                _ui.update {
                    it.copy(selectedModelId = spec.id, status = "Modelo importado: ${spec.displayName}")
                }
            }.onFailure { e ->
                _ui.update { it.copy(status = "No se pudo importar: ${e.message}") }
            }
        }
    }

    fun deleteModel(spec: ModelSpec) {
        viewModelScope.launch {
            modelRepo.deleteModel(spec)
            if (settings.selectedModelId == spec.id) {
                settings.selectedModelId = null
                jarvis.unload()
            }
            refreshModels()
            _ui.update {
                it.copy(
                    status = "Modelo eliminado: ${spec.displayName}",
                    selectedModelId = settings.selectedModelId,
                )
            }
        }
    }

    fun loadSelectedModel() {
        viewModelScope.launch {
            _ui.update { it.copy(status = "Cargando modelo en memoria…") }
            val r = jarvis.ensureModelLoaded()
            _ui.update {
                it.copy(
                    status = r.fold(
                        { "Modelo cargado: ${it.displayName}" },
                        { it.message ?: "No se pudo cargar" },
                    )
                )
            }
        }
    }

    fun unloadModel() {
        jarvis.unload()
        _ui.update { it.copy(status = "Modelo descargado de memoria.") }
    }

    private fun refreshModels() {
        val installed = modelRepo.installedModels().map { it.id }.toSet()
        _ui.update { it.copy(installedModelIds = installed, selectedModelId = settings.selectedModelId) }
    }

    fun refreshMemory() {
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    memories = memoryRepo.recentMemories(30),
                    notes = memoryRepo.recentNotes(30),
                )
            }
        }
    }

    fun saveNote(text: String) {
        val t = text.trim()
        if (t.isBlank()) return
        viewModelScope.launch {
            memoryRepo.saveNote(t)
            refreshMemory()
            _ui.update { it.copy(status = "Nota guardada.") }
        }
    }

    fun saveMemory(text: String) {
        val t = text.trim()
        if (t.isBlank()) return
        viewModelScope.launch {
            memoryRepo.saveMemory(t)
            refreshMemory()
            _ui.update { it.copy(status = "Memoria guardada.") }
        }
    }

    fun toggleUseLlm(v: Boolean) {
        settings.useLlmForChat = v
        _ui.update { it.copy(useLlm = v) }
    }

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

    fun startListening() {
        voice.startListening(
            onResult = { text ->
                _ui.update { it.copy(listening = false, input = text) }
                send(text)
            },
            onError = { err -> _ui.update { it.copy(listening = false, status = err) } },
            onListening = { listening -> _ui.update { it.copy(listening = listening) } },
        )
    }

    override fun onCleared() {
        cloudVoice.stop()
        voice.stopSpeaking()
        super.onCleared()
    }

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
}
