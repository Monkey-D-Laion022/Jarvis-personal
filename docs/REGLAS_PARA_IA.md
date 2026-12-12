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
  toolRegistry, agentRouter, localJarvis, commandProcessor, cloudAiEngine, aiRouter, aiEngine, voice, cloudVoiceEngine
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
- core.agent: ToolCall(name, args); ToolRegistry(context, memory).suspend execute(call): String;
  AgentRouter(tools).suspend tryHandleLocally(text): String? / handleToolCall(text): String?
- core.ai.AiRouter(settings, commandProcessor, agentRouter, localJarvis, cloudAiEngine): suspend route(prompt, history, onLocalDelta)
- UI: MainActivity -> AppRoot(vm = JarvisViewModel) con 4 pestañas.
  ChatScreen(messages, input, isGenerating, listening, status, onInput, onSend, onStop, onMic, modifier)
  ModelsScreen(models, installedModelIds, selectedModelId, isDownloading, download, onSelect, onDownload, onImport, onDelete, onLoad, onUnload, modifier)
  MemoryScreen(memories, notes, onSaveMemory, onSaveNote, onRefresh, modifier)
  SettingsScreen(ui, systemInfo, onUseLlm, onUseCloudMode, onVoiceEnabled, onUseCloudVoice, onCloudKey,
  onElevenLabsKey, onElevenLabsVoice, onAddressAs, onClearChat, onRefreshVoice, modifier)
