package com.jarvis.android.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jarvis.android.core.voice.ElevenLabsVoices
import com.jarvis.android.feature.JarvisUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    ui: JarvisUiState,
    systemInfo: String,
    onUseLlm: (Boolean) -> Unit,
    onUseCloudMode: (Boolean) -> Unit,
    onVoiceEnabled: (Boolean) -> Unit,
    onUseCloudVoice: (Boolean) -> Unit,
    onOpenProviders: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenDevices: () -> Unit,
    onAgentMode: (Boolean) -> Unit,
    onElevenLabsKey: (String) -> Unit,
    onElevenLabsVoice: (String) -> Unit,
    onAddressAs: (String) -> Unit,
    onClearChat: () -> Unit,
    onRefreshVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onRefreshVoice() }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Ajustes", style = MaterialTheme.typography.titleMedium)

        Text("Identidad", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = ui.addressAs,
            onValueChange = onAddressAs,
            label = { Text("¿Cómo te llamo?") },
            placeholder = { Text("Ej.: señor, Leo, jefe…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider()

        Text("Modelo local", style = MaterialTheme.typography.titleSmall)
        SwitchRow(
            title = "Usar modelo LLM para chat",
            subtitle = "Si está apagado, Jarvis responde solo con comandos locales (sin modelo).",
            checked = ui.useLlm,
            onCheckedChange = onUseLlm,
        )

        HorizontalDivider()

        Text("Modo híbrido (nube)", style = MaterialTheme.typography.titleSmall)
        SwitchRow(
            title = "Modo Nube",
            subtitle = "Manda primero a la nube lo que no sea un comando. Si falla, intenta el dispositivo.",
            checked = ui.useCloudMode,
            onCheckedChange = onUseCloudMode,
        )
        Text(
            if (ui.configuredCloudProviders.isEmpty()) {
                "No hay proveedores configurados. Entrá a Proveedores de IA y cargá al menos una API Key (varios tienen nivel gratuito; depende de tu plan)."
            } else {
                "Proveedores listos (en orden): ${ui.configuredCloudProviders.joinToString(" → ")}."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (ui.configuredCloudProviders.isEmpty()) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
        )

        Text(
            "Las respuestas de la nube usan proveedores compatibles con OpenAI. La app no " +
                "promete cuotas: si uno devuelve 429/402 o la clave es rechazada, Jarvis salta " +
                "al siguiente proveedor habilitado. Verificá el plan de cada proveedor.",
            style = MaterialTheme.typography.bodySmall,
        )

        OutlinedButton(
            onClick = onOpenProviders,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Administrar proveedores de IA")
        }
        Text(
            "Ahí podés cargar claves cifradas, ordenar la prioridad, descubrir modelos, " +
                "ver contadores de uso y activar el modo privado.",
            style = MaterialTheme.typography.bodySmall,
        )

        SwitchRow(
            title = "Modo Agente (herramientas reales)",
            subtitle = "El modelo de la nube puede ejecutar herramientas locales: hora, batería, " +
                "memorias, notas, luces de Home Assistant y mensajes a dispositivos emparejados. " +
                "Cada acción se ejecuta de verdad y se informa el resultado.",
            checked = ui.agentEnabled,
            onCheckedChange = onAgentMode,
        )

        HorizontalDivider()

        Text("Integraciones locales", style = MaterialTheme.typography.titleSmall)
        OutlinedButton(
            onClick = onOpenHome,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Hogar inteligente (Home Assistant)")
        }
        Text(
            if (ui.home.configured) {
                "Home Assistant configurado. Entidades cargadas: ${ui.home.entities.size}."
            } else {
                "Conectá tu Home Assistant por la API REST con un token de larga duración. " +
                    "El token se guarda cifrado con el Android Keystore."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(
            onClick = onOpenDevices,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Dispositivos y TV en la red local")
        }
        Text(
            if (ui.devices.paired.isEmpty()) {
                "Emparejá otro teléfono o Android TV en la misma red Wi-Fi. Sin nube, con " +
                    "código de 6 dígitos y mensajes cifrados con AES-256-GCM."
            } else {
                "Dispositivos emparejados: ${ui.devices.paired.size}."
            },
            style = MaterialTheme.typography.bodySmall,
        )

        HorizontalDivider()

        Text("Voz", style = MaterialTheme.typography.titleSmall)
        SwitchRow(
            title = "Leer las respuestas en voz alta",
            subtitle = "Apagado = Jarvis responde solo por texto.",
            checked = ui.voiceEnabled,
            onCheckedChange = onVoiceEnabled,
        )
        SwitchRow(
            title = "Voz en la nube (ElevenLabs)",
            subtitle = "Más natural. Si no hay red, cuota o API Key, se usa el TTS de Android.",
            checked = ui.useCloudVoice,
            onCheckedChange = onUseCloudVoice,
        )

        SecretField(
            label = "API Key de ElevenLabs (elevenlabs.io → Profile → API Keys)",
            value = ui.elevenLabsApiKey,
            onValueChange = onElevenLabsKey,
        )

        var voiceMenuExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = voiceMenuExpanded,
            onExpandedChange = { voiceMenuExpanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = ElevenLabsVoices.labelFor(ui.elevenLabsVoiceId),
                onValueChange = {},
                readOnly = true,
                label = { Text("Voz de ElevenLabs") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceMenuExpanded)
                },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded = voiceMenuExpanded,
                onDismissRequest = { voiceMenuExpanded = false },
            ) {
                ElevenLabsVoices.options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            onElevenLabsVoice(option.id)
                            voiceMenuExpanded = false
                        },
                    )
                }
            }
        }

        OutlinedTextField(
            value = ui.elevenLabsVoiceId,
            onValueChange = onElevenLabsVoice,
            label = { Text("voice_id personalizado (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (ui.elevenLabsQuota.isNotBlank()) {
            Text(ui.elevenLabsQuota, style = MaterialTheme.typography.bodySmall)
        }
        if (ui.useCloudVoice && ui.elevenLabsRemaining in 1 until 1_000) {
            Text(
                "⚠ Quedan ${ui.elevenLabsRemaining} caracteres gratuitos este mes. " +
                    "Cuando se agoten, Jarvis usará la voz del sistema.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (ui.useCloudVoice && ui.elevenLabsRemaining <= 0) {
            Text(
                "⚠ Límite gratuito de ElevenLabs alcanzado este mes. Se usará la voz del sistema.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Text(
            "La cuota gratuita de ElevenLabs es de 10.000 caracteres por mes. " +
                "El contador es local y aproximado; ElevenLabs también lleva su propio control.",
            style = MaterialTheme.typography.bodySmall,
        )

        HorizontalDivider()

        Button(onClick = onClearChat) { Text("Borrar chat") }

        HorizontalDivider()
        Text("Info del motor nativo", style = MaterialTheme.typography.titleSmall)
        Text(systemInfo, style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()
        Text("Honestidad / límites", style = MaterialTheme.typography.titleSmall)
        Text(
            "• El cerebro es la nube: proveedores compatibles con OpenAI. El motor llama.cpp/GGUF " +
                "local está desactivado en esta build.\n" +
                "• Con Modo Nube, el texto de la consulta viaja al proveedor elegido. No se envían claves a otros proveedores.\n" +
                "• El Modo Agente ejecuta herramientas reales en el teléfono y en tu Home Assistant; no simula acciones.\n" +
                "• Home Assistant se consulta directo por REST, sin servidores intermedios de Jarvis.\n" +
                "• Los dispositivos se emparejan en la misma red local con un código de 6 dígitos; los mensajes van cifrados con AES-256-GCM.\n" +
                "• La voz en la nube usa ElevenLabs; si falla o no hay cuota, se usa el TTS del sistema Android.\n" +
                "• Las claves de proveedores y el token de Home Assistant se guardan cifrados con AES-GCM del Android Keystore; no se muestran de nuevo.\n" +
                "• El catálogo de proveedores y sus URLs viven en app/src/main/assets/providers.json y se pueden importar desde la pantalla Proveedores.\n" +
                "• El wake word sigue siendo un scaffold: todavía no escucha en segundo plano.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SecretField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (visible) "Ocultar clave" else "Mostrar clave",
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
