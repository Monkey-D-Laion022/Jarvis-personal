# REGLAS PARA LA IA (DeepSeek) — proyecto JARVIS Android

## Contexto
Programo SOLO desde el celular: sin PC ni Android Studio. Mi único compilador es el workflow
"2 - Build APK" de GitHub Actions (Gradle 8.13, JDK 21, AGP 8.13.2, Kotlin 2.0.21, KSP 2.0.21-1.0.28,
Compose BOM 2024.12.01, Room 2.6.1, minSdk 29, compileSdk 36). Cada build roto me cuesta horas.

## Qué pasó en el último fallo (`:app:compileDebugKotlin`, ~70 errores "Unresolved reference")
1. Un archivo quedó pisado con un FRAGMENTO: AppContainer.kt tenía líneas sueltas, sin package, sin class, sin imports.
2. Se usaron clases que NUNCA existieron en el repo: ModelSpec, ModelCatalog, DownloadState, ModelRepository,
   MemoryRepository, JarvisDb, VoiceController, ModelsScreen, MemoryScreen.
3. Se cambiaron firmas sin actualizar a quienes llaman: ChatRepository ahora devuelve ChatMessage y tiene
   listMessages(); ChatMessage necesitaba valores por defecto.
4. Se perdió `suspend` en ToolRegistry.execute y AgentRouter (llaman a funciones suspend).
5. MainActivity llamaba ChatScreen(viewModel), una firma que no existe. La UI real es AppRoot().
6. Se llamaron pantallas con parámetros inexistentes (installedModelIds, modifier).

## Reglas obligatorias
1. Entregá SIEMPRE archivos COMPLETOS (package + imports + clase entera). Nunca fragmentos ni "...resto igual".
2. No uses ninguna clase, función o parámetro que no esté en el INVENTARIO de abajo o que no crees en la MISMA entrega.
3. Si cambiás una firma, actualizá TODOS los que la llaman en la misma entrega y listá los archivos tocados.
4. Un cambio a la vez. Nada de refactors "ya que estamos".
5. No agregues dependencias, plugins ni versiones sin avisarme. Usá gradle/libs.versions.toml. Usá KSP, no kapt.
6. NO reactives el módulo :llama ni código nativo: está desactivado a propósito. LocalJarvis es un stub.
7. Una función `suspend` solo se llama desde otra suspend o una corrutina. Los `when` deben ser exhaustivos.
8. Antes de entregar, hacé AUTOVERIFICACIÓN y escribí el resultado: (a) cada import existe,
   (b) cada símbolo usado existe, (c) cada llamada coincide en nombre, orden y tipo de parámetros,
   (d) nullability y suspend correctos. Si no podés verificar algo, decilo.
9. No inventes APIs, URLs ni nombres de modelos. Si no estás seguro, decilo.
10. No digas "compilado" o "probado": nada se compila hasta que corre el workflow.
11. Formato de entrega: UN ZIP llamado jarvis-port.zip, rutas desde la raíz del repo (app/..., docs/...),
    SIN carpeta contenedora, menos de 25 MB, sin binarios y sin tocar .github (el workflow no puede modificarlo).
    Yo lo subo al repo, corro "1 - Descomprimir ZIP" y después "2 - Build APK".
12. Las APIs EXPERIMENTALES de Compose (TopAppBar, ExposedDropdownMenuBox, ModalBottomSheet, DatePicker, FlowRow,
    combinedClickable, stickyHeader, etc.) son ERROR de compilación sin `@OptIn(ExperimentalMaterial3Api::class)`
    (o ExperimentalFoundationApi / ExperimentalLayoutApi) en la función Y su import. Revisalo en cada pantalla.
13. Toda clase Application, Activity, Service o Receiver DEBE estar registrada en AndroidManifest.xml
    (la Application con android:name=".JarvisApp"). Compilar bien no garantiza que la app abra.
14. Si el build falla, te pego las primeras líneas `e:`. Corregí SOLO eso y buscá el mismo error en otros archivos.

## INVENTARIO vigente (package com.jarvis.android)
- core.AppContainer(context): settings, db, memoryRepository, chatDatabase, chatRepository, modelRepository,
  toolRegistry, agentRouter, agentLoop, localJarvis, commandProcessor, providerRegistry, secureKeys, providerStates, chatApi,
  homeAssistant, deviceLinkManager, cloudAiEngine, aiRouter, aiEngine, voice, cloudVoiceEngine
- core.data.ChatMessage(id=0, author, text, createdAt=now, kind=null); enum Author { USER, ASSISTANT }
- core.data.ChatRepository(dao): observeMessages(): Flow<List<ChatMessage>>; suspend listMessages(limit=200);
  suspend addUserMessage(text): ChatMessage; suspend addAssistantMessage(text, kind: String?): ChatMessage;
  suspend recentTurns(limit); suspend clear()
- core.data.MemoryRepository(db: JarvisDb): suspend saveMemory(text): Long; suspend saveNote(text): Long;
  suspend search(query, limit=5) / recentMemories(limit=20) / recentNotes(limit=20): List<String>
- Bases de datos: Room "jarvis_chat.db" (JarvisDatabase, ChatMessageEntity, ChatDao) para el chat;
  SQLite "jarvis.db" (JarvisDb) para memorias y notas. Nunca el mismo nombre de archivo.
- core.ai.ModelSpec(id, displayName, filename, url, sizeBytes, license, recommended, notes);
  ModelCatalog.models / byId(String?) / recommended(); DownloadState(modelId, bytesDownloaded, totalBytes, done, error)
- core.ai.ModelRepository(context): fileFor, isInstalled, installedModels(), importModel(File, ModelSpec),
  deleteModel(spec), download(spec): Flow<DownloadState>
- core.voice.VoiceController(context): speak(text), stopSpeaking(), isSttAvailable(),
  startListening(onResult, onError, onListening), release()
- core.agent: ToolCall(name, args); ToolRegistry(context, memory, home = null, devices = null):
  isAvailable(name), agentHelp(), suspend execute(call): String;
  AgentRouter(tools).suspend tryHandleLocally(text): String? / handleToolCall(text): String?;
  AgentLoop(tools, maxSteps = 4).suspend run(prompt, history, chat): Result?;
  AgentRouter.extractToolCall(text): ToolCall?
- core.home (F5): HomeEntity(entityId, name, domain, state, unit) con friendlyState/isOn/canToggle/canActivate;
  HomeListOutcome {Success(entities), Failure(message)}; HomeActionResult {Success(message), Failure(message)};
  HomeAssistantClient(settings, keys: ProviderKeys, http = defaultClient()): isConfigured(), tokenSaved(),
  suspend fetchEntities(): HomeListOutcome, suspend control(query, action, brightnessPercent = null): HomeActionResult;
  companion TOKEN_KEY = "home_assistant"
- core.devices (F4): PairedDevice(id, name, host, port, pairedAt, lastSeenAt = 0);
  DiscoveredDevice(id, name, host, port, pairing, lastSeenAt);
  DevicePairResult {Success(device), Failure(message)}; DeviceSendResult {Success(message), Failure(message)};
  DeviceLinkStore(context, cipher = KeystoreSecretCipher(...)): localId, localName, pairedDevices(), upsert(),
  touch(), remove(), secretFor(), setSecret(); DeviceCrypto interno (AES-256-GCM);
  DeviceLinkManager(context, store, voice): start(), stop(), beginPairing(), endPairing(), localId, localName,
  pairedDevices(), discoveredDevices(), suspend discover(timeoutMs = 2500), suspend pair(device, code),
  suspend pairManual(host, port, code), suspend send(deviceId, text, kind = "notify"), removeDevice(id)
- core.ai.AiRouter(settings, commandProcessor, agentRouter, localJarvis, cloudAiEngine, agentLoop):
  suspend route(prompt, history, onLocalDelta). AiRouteResult(text, source, kind, provider = null,
  effect = null, agentSteps = 0).
- core.ai.CloudAiEngine(settings, catalog: ProviderCatalog, keys: ProviderKeys, states: ProviderStateStore,
  api: ChatApi = OkHttpChatApi()): configuredProviders(): List<CloudProvider>,
  configuredProviderNames(): List<String>, suspend generateWithProvider(prompt, history, systemPromptOverride = null): CloudAiResult,
  generate(prompt, history): AiResult. CloudAiResult.Success(text, provider, model = null).
- core.ai.providers (Fase 1): ProviderCapability {CHAT,FAST,REASONING,TOOL_CALLING,VISION,AUDIO};
  DataPolicy {NO_TRAINING,TRAINS_ON_DATA,UNKNOWN}; ModelDef(id, displayName=id, capabilities, contextTokens, notes);
  ProviderDef(id, displayName, baseUrl, chatPath, modelsPath, supportsModelDiscovery, apiKeyUrl, docsUrl,
  dataPolicy, extraHeaders, notes, models) con chatUrl(), modelsUrl(), chatModels();
  ProviderCatalog, ProviderKeys, RouterConfig; orderProviders(catalog, savedOrder)
  ProviderRegistry(context, http, store): providers(), byId(), importFromJson(json), suspend importFromUrl(url),
  resetToBundled(), exportJson(); KeyValueStore / SharedPrefsKeyValueStore / InMemoryKeyValueStore
  ProviderStateStore(store): providerState, modelState, providerStates, modelStates, providerOrder, setProviderOrder,
  moveProvider, setProviderEnabled, setModelEnabled, recordSuccess, recordFailure, recordCooldown,
  recordProviderCooldown, recordInvalidKey, recordDeadModel, clearErrors, resetCounters, discoveredModels,
  setDiscoveredModels
  SecretCipher / KeystoreSecretCipher / SecureApiKeyStore(store, cipher): apiKeyFor, put, remove, has
  ChatApi / OkHttpChatApi: suspend chat(ChatCall), suspend listModels(provider, apiKey); ChatOutcome
  {Success,HttpError,NetworkError,InvalidResponse}; ModelsOutcome {Success,Failure}
  ProviderRouter(catalog, keys, states, api, config, now): orderedProviders(), configuredProviders(),
  configuredProviderNames(), suspend generate(prompt, history, systemPromptOverride = null): RouterOutcome
  {Success(text,providerId,providerName,modelId), AllFailed, NotConfigured}
- UI: MainActivity -> AppRoot(vm = JarvisViewModel) con 4 pestañas.
  ChatScreen(messages, input, isGenerating, listening, status, onInput, onSend, onStop, onMic, modifier)
  ModelsScreen(models, installedModelIds, selectedModelId, isDownloading, download, onSelect, onDownload, onImport, onDelete, onLoad, onUnload, modifier)
  MemoryScreen(memories, notes, onSaveMemory, onSaveNote, onRefresh, modifier)
  SettingsScreen(ui, systemInfo, onUseLlm, onUseCloudMode, onVoiceEnabled, onUseCloudVoice, onOpenProviders,
  onOpenHome, onOpenDevices, onAgentMode, onElevenLabsKey, onElevenLabsVoice, onAddressAs, onClearChat, onRefreshVoice, modifier)
  HomeScreen(state: HomeUiState, onBack, onSaveConfig, onClearToken, onRefresh, onControl, modifier)
  HomeUiState(url, tokenSaved, configured, entities, busy, message)
  DevicesScreen(state: DevicesUiState, onBack, onSaveName, onStartPairing, onStopPairing, onDiscover, onPair,
  onPairManual, onRemove, onSend, modifier)
  DevicesUiState(localId, localName, pairingCode, discovered, paired, busy, message)
  ProvidersScreen(state: ProvidersUiState, privateMode, onBack, onPrivateMode, onSetKey, onRemoveKey,
  onToggleProvider, onMoveProvider, onDiscover, onClearErrors, onResetCounters, onToggleModel, onImportJson,
  onImportUrl, onResetCatalog, modifier)
  ProvidersUiState(providers, message, busy); ProviderUi(id, displayName, enabled, hasKey, invalidKey,
  cooldownUntil, lastError, successCount, failureCount, promptTokens, completionTokens, baseUrl, apiKeyUrl,
  docsUrl, dataPolicy, supportsModelDiscovery, models, seedModelIds); ProviderModelUi(id, displayName,
  enabled, dead, cooldownUntil, successCount, failureCount, lastError, lastLatencyMs, contextTokens)
- JarvisUiState: agrega providers, cloudPrivateMode, agentEnabled, devices: DevicesUiState, home: HomeUiState.
- JarvisViewModel: agrega providers: ProvidersUiState, cloudPrivateMode; setProviderKey, removeProviderKey,
  toggleProvider, moveProvider, setProviderModelEnabled, clearProviderErrors, resetProviderCounters,
  discoverProviderModels, importProvidersFromJson, importProvidersFromUrl, resetProviderCatalog,
  toggleCloudPrivateMode, toggleAgentMode, refreshDevices, saveDeviceName, startDevicePairing, stopDevicePairing,
  discoverDevices, pairDevice, pairDeviceManual, removeDevice, sendDeviceMessage, saveHomeConfig, clearHomeToken,
  refreshHome, controlHome. Quita cloudKeys y setCloudKey.
- SettingsStore: agentEnabled, homeAssistantUrl (además de lo ya existente).
- Badge de chat: `AI_CLOUD:<proveedor>|<modelo>` (compatible con el viejo `AI_CLOUD:<proveedor>`).
- Assets: app/src/main/assets/providers.json (catálogo base editable; copia del usuario en SharedPreferences).

## AUTOVERIFICACIÓN de esta entrega (Fases 1-6, 14/12/2026)
Hecho en el sandbox, SIN compilar ni ejecutar la app:
- (a) Imports internos: script sobre todos los `.kt` verificó que cada `import com.jarvis.android...`
  corresponda a un archivo/clase/símbolo existente. Resultado: `MISSING_IMPORTS 0`.
- (b) Símbolos y firmas: `AppContainer` construye `HomeAssistantClient`, `DeviceLinkStore`,
  `DeviceLinkManager`, `ToolRegistry(context, memory, home, devices)`, `AgentRouter`, `AgentLoop`,
  `LocalJarvis` y `AiRouter(..., agentLoop)` con los parámetros de esta entrega. `JarvisViewModel`
  usa `settings.agentEnabled`, `settings.homeAssistantUrl`, `HomeAssistantClient.TOKEN_KEY` y
  `secureKeys.put/remove`, que existen.
- (c) Referencias del UI: script extrajo todos los `vm::...` de `AppRoot.kt` y confirmó que cada
  método existe en `JarvisViewModel` (`MISSING_VM_FUNS 0`). `SettingsScreen`, `HomeScreen` y
  `DevicesScreen` reciben exactamente los parámetros declarados.
- (d) `suspend`: `discover`, `pair`, `pairManual`, `send`, `fetchEntities`, `control` y
  `AgentLoop.run` se llaman desde corrutinas o funciones suspend. Los `when` sobre
  `RouterOutcome`, `ChatOutcome`, `ModelsOutcome`, `AiSource`, `HomeListOutcome`,
  `HomeActionResult`, `DevicePairResult`, `DeviceSendResult` y `CalcResult` cubren todas las ramas.
- (e) `@OptIn`: `SettingsScreen`, `ProvidersScreen`, `HomeScreen` y `DevicesScreen` tienen
  `@OptIn(ExperimentalMaterial3Api::class)`.
- (f) F1 conservado: router, catálogo editable, claves cifradas, importación JSON/URL, privacidad,
  contadores, autodescubrimiento y badge `AI_CLOUD:<proveedor>|<modelo>`.
- (g) F4 real: descubrimiento UDP 47830, servidor TCP 47831 con fallback efímero, código de
  6 dígitos, límite de intentos, secreto por dispositivo y AES-256-GCM. No hay relé ni nube.
  El servidor se inicia en un scope `Dispatchers.IO`, no en el hilo principal.
- (h) F5 real: `GET /api/states` y `POST /api/services/{domain}/{service}` con Bearer token;
  token guardado cifrado con `SecureApiKeyStore`. No se controlan cerraduras ni compras.
- (i) F6 real: protocolo `[[tool:nombre|{"arg":"valor"}]]`, máximo 4 pasos, timeout doble del de
  la nube; herramientas de hora/fecha/batería/dispositivo/calculadora/memorias/notas/Home
  Assistant/dispositivos. Nada de resultados inventados.
- (j) Manifest: no se agregaron componentes nuevos; `JarvisApp`, `MainActivity` y `WakeWordService`
  ya estaban registrados. INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO y POST_NOTIFICATIONS ya existían.
  Se agregó `android:usesCleartextTraffic="true"` para que F5 pueda hablar con un Home Assistant local
  por `http://`; se recomienda HTTPS cuando la instalación lo permita.
- (k) Catálogo: `providers.json` valida con `python3 -m json.tool`. IDs y URLs revisados en
  documentación oficial el 14/12/2026 (Google Gemini 4, Groq gpt-oss, Cerebras qwen-3.8-27b y
  gpt-oss-120b, OpenRouter free, Mistral small, NVIDIA llama/gpt-oss, Hugging Face DeepSeek V4.1
  Flash, Kimi K3.1, Z.AI GLM-5.4 y GLM-5.3 Flash).
- (l) Balance de llaves/paréntesis/corchetes de todos los `.kt` revisado con un escáner que ignora
  comentarios y strings: sin desbalances. ZIP validado con `unzip -t`, sin carpeta contenedora,
  sin `.github`, sin binarios, sin `local.properties` y sin `third_party`.
- PENDIENTE: `assembleDebug` y las pruebas en GitHub Actions. F4/F5 tampoco se pudieron probar
  contra dispositivos o un Home Assistant reales. No se afirma que compile ni que funcione en red.

