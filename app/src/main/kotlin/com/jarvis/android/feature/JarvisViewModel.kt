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
import com.jarvis.android.core.ai.providers.ModelDef
import com.jarvis.android.core.ai.providers.ModelsOutcome
import com.jarvis.android.core.command.Effect
import com.jarvis.android.core.data.Author
import com.jarvis.android.core.data.ChatMessage
import com.jarvis.android.core.devices.DevicePairResult
import com.jarvis.android.core.devices.DeviceSendResult
import com.jarvis.android.core.home.HomeActionResult
import com.jarvis.android.core.home.HomeAssistantClient
import com.jarvis.android.core.home.HomeListOutcome
import com.jarvis.android.core.settings.SettingsStore
import com.jarvis.android.core.voice.ElevenLabsVoices
import com.jarvis.android.feature.devices.DevicesUiState
import com.jarvis.android.feature.home.HomeUiState
import com.jarvis.android.feature.providers.ProviderModelUi
import com.jarvis.android.feature.providers.ProviderUi
import com.jarvis.android.feature.providers.ProvidersUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    val agentEnabled: Boolean = false,
    val useCloudVoice: Boolean = false,
    val cloudVoiceProvider: String = "ElevenLabs",
    val cloudPrivateMode: Boolean = false,
    val providers: ProvidersUiState = ProvidersUiState(),
    val configuredCloudProviders: List<String> = emptyList(),
    val devices: DevicesUiState = DevicesUiState(),
    val home: HomeUiState = HomeUiState(),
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
    private val providerRegistry = container.providerRegistry
    private val secureKeys = container.secureKeys
    private val providerStates = container.providerStates
    private val chatApi = container.chatApi
    private val homeAssistant = container.homeAssistant
    private val deviceLink = container.deviceLinkManager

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
                    agentEnabled = settings.agentEnabled,
                    useCloudVoice = settings.useCloudVoice,
                    cloudVoiceProvider = settings.cloudVoiceProvider,
                    elevenLabsApiKey = settings.elevenLabsApiKey,
                    elevenLabsVoiceId = settings.elevenLabsVoiceId,
                    addressAs = settings.addressAs,
                    elevenLabsQuota = cloudVoice.quotaStatus(),
                    elevenLabsRemaining = settings.elevenLabsRemaining(),
                    cloudPrivateMode = settings.cloudPrivateMode,
                    configuredCloudProviders = router.configuredCloudProviders(),
                )
            }
            refreshProviders()
            refreshMemory()
            refreshDevices()
            refreshHomeConfig(refreshEntities = true)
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

    fun toggleCloudPrivateMode(enabled: Boolean) {
        settings.cloudPrivateMode = enabled
        _ui.update { it.copy(cloudPrivateMode = enabled) }
    }

    fun toggleAgentMode(enabled: Boolean) {
        settings.agentEnabled = enabled
        val configured = router.configuredCloudProviders()
        _ui.update {
            it.copy(
                agentEnabled = enabled,
                configuredCloudProviders = configured,
                status = when {
                    enabled && configured.isEmpty() ->
                        "Modo Agente activo, pero no hay proveedores de nube configurados."
                    enabled -> "Modo Agente activo. Las herramientas reales se usan con la nube."
                    else -> "Modo Agente desactivado."
                },
            )
        }
    }

    fun setProviderKey(providerId: String, value: String) {
        val ok = secureKeys.put(providerId, value)
        if (ok) {
            providerStates.clearErrors(providerId)
            if (value.isNotBlank()) providerStates.setProviderEnabled(providerId, true)
        }
        val message = when {
            !ok -> "No se pudo guardar la clave: el Keystore del dispositivo no está disponible."
            value.isBlank() -> "Clave borrada."
            else -> "Clave guardada cifrada."
        }
        refreshProviders(message)
    }

    fun removeProviderKey(providerId: String) {
        setProviderKey(providerId, "")
    }

    fun toggleProvider(providerId: String, enabled: Boolean) {
        providerStates.setProviderEnabled(providerId, enabled)
        refreshProviders(if (enabled) "Proveedor habilitado." else "Proveedor deshabilitado.")
    }

    fun moveProvider(providerId: String, delta: Int) {
        val knownIds = providerRegistry.providers().map { it.id }
        providerStates.moveProvider(providerId, delta, knownIds)
        refreshProviders("Orden de prioridad actualizado.")
    }

    fun setProviderModelEnabled(providerId: String, modelId: String, enabled: Boolean) {
        providerStates.setModelEnabled(providerId, modelId, enabled)
        refreshProviders(
            if (enabled) "Modelo habilitado: $modelId." else "Modelo deshabilitado: $modelId.",
        )
    }

    fun clearProviderErrors(providerId: String) {
        providerStates.clearErrors(providerId)
        refreshProviders("Errores y enfriamientos borrados.")
    }

    fun resetProviderCounters(providerId: String) {
        providerStates.resetCounters(providerId)
        refreshProviders("Contadores de uso reiniciados.")
    }

    fun discoverProviderModels(providerId: String) {
        val provider = providerRegistry.byId(providerId) ?: return
        if (!provider.supportsModelDiscovery) {
            refreshProviders("${provider.displayName} no publica una lista de modelos.")
            return
        }
        val apiKey = secureKeys.apiKeyFor(providerId)
        if (apiKey.isBlank()) {
            refreshProviders("Cargá la API Key antes de descubrir modelos.")
            return
        }
        if (_ui.value.providers.busy) return

        viewModelScope.launch {
            _ui.update {
                it.copy(
                    providers = it.providers.copy(
                        busy = true,
                        message = "Consultando modelos de ${provider.displayName}…",
                    ),
                )
            }
            val message = when (val result = chatApi.listModels(provider, apiKey)) {
                is ModelsOutcome.Success -> {
                    providerStates.setDiscoveredModels(providerId, result.ids)
                    "Modelos encontrados: ${result.ids.size}."
                }
                is ModelsOutcome.Failure -> {
                    "No se pudieron descubrir modelos: ${result.message}"
                }
            }
            _ui.update { it.copy(providers = it.providers.copy(busy = false)) }
            refreshProviders(message)
        }
    }

    fun importProvidersFromJson(json: String) {
        val result = providerRegistry.importFromJson(json)
        refreshProviders(result.message)
    }

    fun importProvidersFromUrl(url: String) {
        if (_ui.value.providers.busy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    providers = it.providers.copy(busy = true, message = "Descargando catálogo…"),
                )
            }
            val result = providerRegistry.importFromUrl(url)
            _ui.update { it.copy(providers = it.providers.copy(busy = false)) }
            refreshProviders(result.message)
        }
    }

    fun resetProviderCatalog() {
        val result = providerRegistry.resetToBundled()
        refreshProviders(result.message)
    }

    // ---------------------------------------------------------------------
    // F4: dispositivos emparejados en la red local
    // ---------------------------------------------------------------------

    private fun refreshDevices(message: String = _ui.value.devices.message) {
        _ui.update {
            it.copy(
                devices = it.devices.copy(
                    localId = deviceLink.localId,
                    localName = deviceLink.localName,
                    paired = deviceLink.pairedDevices(),
                    message = message,
                ),
            )
        }
    }

    fun saveDeviceName(name: String) {
        deviceLink.localName = name
        refreshDevices("Nombre guardado.")
    }

    fun startDevicePairing() {
        viewModelScope.launch {
            val code = kotlinx.coroutines.withContext(Dispatchers.IO) {
                deviceLink.beginPairing()
            }
            _ui.update {
                it.copy(
                    devices = it.devices.copy(
                        localId = deviceLink.localId,
                        localName = deviceLink.localName,
                        pairingCode = code,
                        message = if (code == null) {
                            "No pude abrir el puerto de emparejamiento en este dispositivo."
                        } else {
                            "Código generado. Escribilo en el otro dispositivo."
                        },
                    ),
                )
            }
        }
    }

    fun stopDevicePairing() {
        deviceLink.endPairing()
        _ui.update {
            it.copy(
                devices = it.devices.copy(
                    pairingCode = null,
                    message = "Emparejamiento cerrado.",
                ),
            )
        }
    }

    fun discoverDevices() {
        if (_ui.value.devices.busy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    devices = it.devices.copy(
                        busy = true,
                        message = "Buscando dispositivos en la red local…",
                    ),
                )
            }
            val found = deviceLink.discover()
            _ui.update {
                it.copy(
                    devices = it.devices.copy(
                        discovered = found,
                        paired = deviceLink.pairedDevices(),
                        busy = false,
                        message = if (found.isEmpty()) {
                            "No apareció ningún dispositivo. Revisá que estén en la misma red Wi-Fi."
                        } else {
                            "Dispositivos encontrados: ${found.size}."
                        },
                    ),
                )
            }
        }
    }

    fun pairDevice(deviceId: String, code: String) {
        val device = _ui.value.devices.discovered.firstOrNull { it.id == deviceId } ?: return
        if (_ui.value.devices.busy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    devices = it.devices.copy(busy = true, message = "Emparejando…"),
                )
            }
            val result = deviceLink.pair(device, code)
            val message = when (result) {
                is DevicePairResult.Success -> "Emparejado con ${result.device.name}."
                is DevicePairResult.Failure -> result.message
            }
            _ui.update {
                it.copy(
                    devices = it.devices.copy(
                        pairingCode = if (result is DevicePairResult.Success) null else it.devices.pairingCode,
                        discovered = it.devices.discovered.filterNot { item -> item.id == deviceId },
                        paired = deviceLink.pairedDevices(),
                        busy = false,
                        message = message,
                    ),
                )
            }
        }
    }

    fun pairDeviceManual(host: String, port: Int, code: String) {
        if (_ui.value.devices.busy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    devices = it.devices.copy(busy = true, message = "Emparejando…"),
                )
            }
            val result = deviceLink.pairManual(host, port, code)
            val message = when (result) {
                is DevicePairResult.Success -> "Emparejado con ${result.device.name}."
                is DevicePairResult.Failure -> result.message
            }
            _ui.update {
                it.copy(
                    devices = it.devices.copy(
                        paired = deviceLink.pairedDevices(),
                        busy = false,
                        message = message,
                    ),
                )
            }
        }
    }

    fun removeDevice(id: String) {
        deviceLink.removeDevice(id)
        refreshDevices("Dispositivo eliminado.")
    }

    fun sendDeviceMessage(deviceId: String, text: String) {
        if (_ui.value.devices.busy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    devices = it.devices.copy(busy = true, message = "Enviando mensaje…"),
                )
            }
            val result = deviceLink.send(deviceId, text)
            val message = when (result) {
                is DeviceSendResult.Success -> result.message
                is DeviceSendResult.Failure -> result.message
            }
            _ui.update {
                it.copy(
                    devices = it.devices.copy(
                        paired = deviceLink.pairedDevices(),
                        busy = false,
                        message = message,
                    ),
                )
            }
        }
    }

    // ---------------------------------------------------------------------
    // F5: Home Assistant directo por REST
    // ---------------------------------------------------------------------

    private fun refreshHomeConfig(refreshEntities: Boolean) {
        val configured = homeAssistant.isConfigured()
        _ui.update {
            it.copy(
                home = it.home.copy(
                    url = settings.homeAssistantUrl,
                    tokenSaved = homeAssistant.tokenSaved(),
                    configured = configured,
                ),
            )
        }
        if (refreshEntities && configured) refreshHome()
    }

    fun saveHomeConfig(url: String, token: String) {
        settings.homeAssistantUrl = url
        if (token.isNotBlank()) {
            val saved = secureKeys.put(HomeAssistantClient.TOKEN_KEY, token)
            if (!saved) {
                _ui.update {
                    it.copy(
                        home = it.home.copy(
                            message = "No pude guardar el token cifrado: el Keystore no está disponible.",
                        ),
                    )
                }
                return
            }
        }
        refreshHomeConfig(refreshEntities = false)
        if (homeAssistant.isConfigured()) {
            refreshHomeWith("Guardado. Probando conexión…")
        } else {
            _ui.update {
                it.copy(
                    home = it.home.copy(
                        message = "Faltan la URL o el token de Home Assistant.",
                    ),
                )
            }
        }
    }

    fun clearHomeToken() {
        secureKeys.remove(HomeAssistantClient.TOKEN_KEY)
        _ui.update {
            it.copy(
                home = it.home.copy(
                    tokenSaved = false,
                    configured = false,
                    entities = emptyList(),
                    message = "Token de Home Assistant borrado.",
                ),
            )
        }
    }

    fun refreshHome() {
        refreshHomeWith("Actualizando…")
    }

    private fun refreshHomeWith(message: String) {
        if (_ui.value.home.busy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(home = it.home.copy(busy = true, message = message))
            }
            when (val result = homeAssistant.fetchEntities()) {
                is HomeListOutcome.Success -> {
                    _ui.update {
                        it.copy(
                            home = it.home.copy(
                                configured = true,
                                entities = result.entities,
                                busy = false,
                                message = "Conectado. Entidades: ${result.entities.size}.",
                            ),
                        )
                    }
                }
                is HomeListOutcome.Failure -> {
                    _ui.update {
                        it.copy(
                            home = it.home.copy(
                                busy = false,
                                message = result.message,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun controlHome(entityId: String, action: String) {
        if (_ui.value.home.busy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(home = it.home.copy(busy = true, message = "Enviando acción…"))
            }
            val actionResult = homeAssistant.control(entityId, action)
            val message = when (actionResult) {
                is HomeActionResult.Success -> actionResult.message
                is HomeActionResult.Failure -> actionResult.message
            }
            _ui.update {
                it.copy(home = it.home.copy(busy = false, message = message))
            }
            if (actionResult is HomeActionResult.Success) {
                when (val list = homeAssistant.fetchEntities()) {
                    is HomeListOutcome.Success -> {
                        _ui.update { it.copy(home = it.home.copy(entities = list.entities)) }
                    }
                    is HomeListOutcome.Failure -> Unit
                }
            }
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
                agentEnabled = settings.agentEnabled,
                voiceEnabled = settings.voiceEnabled,
                elevenLabsQuota = cloudVoice.quotaStatus(),
                elevenLabsRemaining = settings.elevenLabsRemaining(),
                elevenLabsApiKey = settings.elevenLabsApiKey,
                elevenLabsVoiceId = settings.elevenLabsVoiceId,
                cloudPrivateMode = settings.cloudPrivateMode,
                configuredCloudProviders = router.configuredCloudProviders(),
                addressAs = settings.addressAs,
            )
        }
        refreshProviders()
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

    private fun refreshProviders(message: String = _ui.value.providers.message) {
        val providers = buildProviderUi()
        _ui.update {
            it.copy(
                providers = it.providers.copy(
                    providers = providers,
                    message = message,
                ),
                configuredCloudProviders = router.configuredCloudProviders(),
            )
        }
    }

    private fun buildProviderUi(): List<ProviderUi> {
        val all = providerRegistry.providers()
        val byId = all.associateBy { it.id }
        val savedOrder = providerStates.providerOrder()
        val ordered = (
            savedOrder.mapNotNull { byId[it] } +
                all.filter { it.id !in savedOrder }
            ).distinctBy { it.id }
        return ordered.map { provider ->
            val state = providerStates.providerState(provider.id)
            val discovered = providerStates.discoveredModels(provider.id)
            val models = if (discovered.isNotEmpty()) {
                discovered.map { id ->
                    provider.models.firstOrNull { it.id == id } ?: ModelDef(id)
                }
            } else {
                provider.chatModels()
            }

            ProviderUi(
                id = provider.id,
                displayName = provider.displayName,
                enabled = state.enabled,
                hasKey = secureKeys.has(provider.id),
                invalidKey = state.invalidKey,
                cooldownUntil = state.cooldownUntil,
                lastError = state.lastError,
                successCount = state.successCount,
                failureCount = state.failureCount,
                promptTokens = state.promptTokens,
                completionTokens = state.completionTokens,
                baseUrl = provider.baseUrl,
                apiKeyUrl = provider.apiKeyUrl,
                docsUrl = provider.docsUrl,
                dataPolicy = provider.dataPolicy,
                supportsModelDiscovery = provider.supportsModelDiscovery,
                models = models.map { model ->
                    val modelState = providerStates.modelState(provider.id, model.id)
                    ProviderModelUi(
                        id = model.id,
                        displayName = model.displayName,
                        enabled = modelState.enabled,
                        dead = modelState.dead,
                        cooldownUntil = modelState.cooldownUntil,
                        successCount = modelState.successCount,
                        failureCount = modelState.failureCount,
                        lastError = modelState.lastError,
                        lastLatencyMs = modelState.lastLatencyMs,
                        contextTokens = model.contextTokens,
                    )
                },
                seedModelIds = provider.chatModels().map { it.id },
            )
        }
    }
}
