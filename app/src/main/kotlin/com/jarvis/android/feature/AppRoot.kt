package com.jarvis.android.feature

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.android.feature.chat.ChatScreen
import com.jarvis.android.feature.memory.MemoryScreen
import com.jarvis.android.feature.models.ModelsScreen
import com.jarvis.android.feature.settings.SettingsScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: JarvisViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Chat", "Modelos", "Memoria", "Ajustes")
    val icons = listOf(
        Icons.AutoMirrored.Filled.Chat,
        Icons.Filled.SmartToy,
        Icons.Filled.Memory,
        Icons.Filled.Settings,
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (ui.useCloudMode) "Jarvis · Modo Nube" else "Jarvis · Dispositivo")
                },
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, label ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(icons[i], contentDescription = label) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { padding ->
        when (tab) {
            0 -> ChatScreen(
                messages = ui.messages,
                input = ui.input,
                isGenerating = ui.isGenerating,
                listening = ui.listening,
                status = ui.status,
                onInput = vm::onInput,
                onSend = { vm.send() },
                onStop = vm::stop,
                onMic = vm::startListening,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            )
            1 -> ModelsScreen(
                models = ui.models,
                installedModelIds = ui.installedModelIds,
                selectedModelId = ui.selectedModelId,
                isDownloading = ui.isDownloading,
                download = ui.download,
                onSelect = vm::selectModel,
                onDownload = vm::downloadModel,
                onImport = vm::importModel,
                onDelete = vm::deleteModel,
                onLoad = vm::loadSelectedModel,
                onUnload = vm::unloadModel,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            )
            2 -> MemoryScreen(
                memories = ui.memories,
                notes = ui.notes,
                onSaveMemory = vm::saveMemory,
                onSaveNote = vm::saveNote,
                onRefresh = vm::refreshMemory,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            )
            3 -> SettingsScreen(
                ui = ui,
                systemInfo = buildString {
                    appendLine("Modelo seleccionado: ${ui.selectedModelId ?: "(ninguno)"}")
                    appendLine("Instalados: ${ui.installedModelIds.joinToString().ifBlank { "(ninguno)" }}")
                    appendLine("Nube configurada: ${ui.configuredCloudProviders.joinToString().ifBlank { "(ninguna)" }}")
                    appendLine("Voz nube: ${if (ui.useCloudVoice) "ElevenLabs" else "TTS de Android"}")
                    appendLine("ABI objetivo: arm64-v8a")
                    append("Motor: llama.cpp (JNI local) + fallback HTTP OpenAI-compatible")
                },
                onUseLlm = vm::toggleUseLlm,
                onUseCloudMode = vm::toggleCloudMode,
                onVoiceEnabled = vm::toggleVoiceEnabled,
                onUseCloudVoice = vm::toggleCloudVoice,
                onCloudKey = vm::setCloudKey,
                onElevenLabsKey = vm::setElevenLabsKey,
                onElevenLabsVoice = vm::setElevenLabsVoice,
                onAddressAs = vm::setAddressAs,
                onClearChat = vm::clearChat,
                onRefreshVoice = vm::refreshVoiceState,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            )
        }
    }
}
