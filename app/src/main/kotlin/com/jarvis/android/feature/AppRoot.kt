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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.android.feature.chat.ChatScreen
import com.jarvis.android.feature.devices.DevicesScreen
import com.jarvis.android.feature.home.HomeScreen
import com.jarvis.android.feature.memory.MemoryScreen
import com.jarvis.android.feature.models.ModelsScreen
import com.jarvis.android.feature.providers.ProvidersScreen
import com.jarvis.android.feature.settings.SettingsScreen

private enum class SettingsPane { ROOT, PROVIDERS, HOME, DEVICES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: JarvisViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var settingsPane by remember { mutableStateOf(SettingsPane.ROOT) }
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
                        onClick = {
                            tab = i
                            settingsPane = SettingsPane.ROOT
                        },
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
            3 -> when (settingsPane) {
                SettingsPane.PROVIDERS -> ProvidersScreen(
                    state = ui.providers,
                    privateMode = ui.cloudPrivateMode,
                    onBack = { settingsPane = SettingsPane.ROOT },
                    onPrivateMode = vm::toggleCloudPrivateMode,
                    onSetKey = vm::setProviderKey,
                    onRemoveKey = vm::removeProviderKey,
                    onToggleProvider = vm::toggleProvider,
                    onMoveProvider = vm::moveProvider,
                    onDiscover = vm::discoverProviderModels,
                    onClearErrors = vm::clearProviderErrors,
                    onResetCounters = vm::resetProviderCounters,
                    onToggleModel = vm::setProviderModelEnabled,
                    onImportJson = vm::importProvidersFromJson,
                    onImportUrl = vm::importProvidersFromUrl,
                    onResetCatalog = vm::resetProviderCatalog,
                    modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                )

                SettingsPane.HOME -> HomeScreen(
                    state = ui.home,
                    onBack = { settingsPane = SettingsPane.ROOT },
                    onSaveConfig = vm::saveHomeConfig,
                    onClearToken = vm::clearHomeToken,
                    onRefresh = vm::refreshHome,
                    onControl = vm::controlHome,
                    modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                )

                SettingsPane.DEVICES -> DevicesScreen(
                    state = ui.devices,
                    onBack = { settingsPane = SettingsPane.ROOT },
                    onSaveName = vm::saveDeviceName,
                    onStartPairing = vm::startDevicePairing,
                    onStopPairing = vm::stopDevicePairing,
                    onDiscover = vm::discoverDevices,
                    onPair = vm::pairDevice,
                    onPairManual = vm::pairDeviceManual,
                    onRemove = vm::removeDevice,
                    onSend = vm::sendDeviceMessage,
                    modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                )

                SettingsPane.ROOT -> SettingsScreen(
                    ui = ui,
                    systemInfo = buildString {
                        appendLine("Modelo local: desactivado en esta build (el cerebro es la nube).")
                        appendLine("Nube configurada: ${ui.configuredCloudProviders.joinToString().ifBlank { "(ninguna)" }}")
                        appendLine("Modo Agente: ${if (ui.agentEnabled) "activo" else "apagado"}")
                        appendLine("Home Assistant: ${if (ui.home.configured) "configurado" else "sin configurar"}")
                        appendLine("Dispositivos emparejados: ${ui.devices.paired.size}")
                        appendLine("Voz nube: ${if (ui.useCloudVoice) "ElevenLabs" else "TTS de Android"}")
                        append("Motor: router HTTP OpenAI-compatible + herramientas locales")
                    },
                    onUseLlm = vm::toggleUseLlm,
                    onUseCloudMode = vm::toggleCloudMode,
                    onVoiceEnabled = vm::toggleVoiceEnabled,
                    onUseCloudVoice = vm::toggleCloudVoice,
                    onOpenProviders = { settingsPane = SettingsPane.PROVIDERS },
                    onOpenHome = { settingsPane = SettingsPane.HOME },
                    onOpenDevices = { settingsPane = SettingsPane.DEVICES },
                    onAgentMode = vm::toggleAgentMode,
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
}
