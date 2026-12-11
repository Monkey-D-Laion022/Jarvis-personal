import androidx.compose.material.icons.automirrored.filled.Chat
    val icons = listOf(
        Icons.AutoMirrored.Filled.Chat,
        Icons.Filled.SmartToy,
        Icons.Filled.Memory,
        Icons.Filled.Settings,
    )
        topBar = {
            TopAppBar(
                title = {
                    Text(if (ui.useCloudMode) "Jarvis · Modo Nube" else "Jarvis · Dispositivo")
                },
            )
        },
                    ui = ui,
                    systemInfo = buildString {
                        appendLine("Modelo seleccionado: ${ui.selectedModelId ?: "(ninguno)"}")
                        appendLine("Instalados: ${ui.installedModelIds.joinToString().ifBlank { "(ninguno)" }}")
                        appendLine("Nube configurada: ${ui.configuredCloudProviders.joinToString().ifBlank { "(ninguna)" }}")
                        appendLine("Voz nube: ${if (ui.useCloudVoice) "ElevenLabs" else "TTS de Android"}")
                        appendLine("ABI objetivo: arm64-v8a")
                        append("Motor: llama.cpp (JNI local) + fallback HTTP OpenAI-compatible")
                    },
                    onUseCloudMode = vm::toggleCloudMode,
                    onVoiceEnabled = vm::toggleVoiceEnabled,
                    onUseCloudVoice = vm::toggleCloudVoice,
                    onCloudKey = vm::setCloudKey,
                    onElevenLabsKey = vm::setElevenLabsKey,
                    onElevenLabsVoice = vm::setElevenLabsVoice,
                    onAddressAs = vm::setAddressAs,
                    onRefreshVoice = vm::refreshVoiceState,
