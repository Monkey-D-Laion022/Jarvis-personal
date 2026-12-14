package com.jarvis.android.feature.providers

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jarvis.android.core.ai.providers.DataPolicy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvidersScreen(
    state: ProvidersUiState,
    privateMode: Boolean,
    onBack: () -> Unit,
    onPrivateMode: (Boolean) -> Unit,
    onSetKey: (String, String) -> Unit,
    onRemoveKey: (String) -> Unit,
    onToggleProvider: (String, Boolean) -> Unit,
    onMoveProvider: (String, Int) -> Unit,
    onDiscover: (String) -> Unit,
    onClearErrors: (String) -> Unit,
    onResetCounters: (String) -> Unit,
    onToggleModel: (String, String, Boolean) -> Unit,
    onImportJson: (String) -> Unit,
    onImportUrl: (String) -> Unit,
    onResetCatalog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    var jsonDraft by rememberSaveable { mutableStateOf("") }
    var urlDraft by rememberSaveable { mutableStateOf("") }
    val uriHandler = LocalUriHandler.current

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Volver a Ajustes",
                    )
                }
                Text("Proveedores de IA", style = MaterialTheme.typography.titleMedium)
            }
        }

        item {
            Text(
                "Jarvis no ejecuta ningún modelo de lenguaje en el teléfono cuando usa la nube. " +
                    "El router prueba los proveedores en este orden, salta los que están en espera " +
                    "y rota solo entre proveedores y modelos: nunca entre cuentas.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Modo privado")
                    Text(
                        "No se envía el historial de la conversación; solo el mensaje actual. " +
                            "No cambia lo que el proveedor hace con ese mensaje.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = privateMode, onCheckedChange = onPrivateMode)
            }
        }

        if (state.message.isNotBlank()) {
            item {
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Importar catálogo", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "El JSON debe tener una lista \"providers\" con id, displayName y baseUrl " +
                            "https://. Importar no borra los proveedores que no aparezcan: los " +
                            "reemplaza por id y agrega los nuevos.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = jsonDraft,
                        onValueChange = { jsonDraft = it },
                        label = { Text("Pegar JSON") },
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onImportJson(jsonDraft)
                                jsonDraft = ""
                            },
                            enabled = jsonDraft.isNotBlank() && !state.busy,
                        ) { Text("Importar pegado") }
                        OutlinedButton(
                            onClick = onResetCatalog,
                            enabled = !state.busy,
                        ) { Text("Restaurar catálogo") }
                    }
                    HorizontalDivider()
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("URL https:// del JSON") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = { onImportUrl(urlDraft) },
                        enabled = urlDraft.isNotBlank() && !state.busy,
                    ) { Text("Descargar e importar") }
                }
            }
        }

        items(state.providers, key = { it.id }) { provider ->
            ProviderCard(
                provider = provider,
                busy = state.busy,
                onSetKey = onSetKey,
                onRemoveKey = onRemoveKey,
                onToggleProvider = onToggleProvider,
                onMoveProvider = onMoveProvider,
                onDiscover = onDiscover,
                onClearErrors = onClearErrors,
                onResetCounters = onResetCounters,
                onToggleModel = onToggleModel,
                onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
            )
        }

        item {
            Text(
                "Las claves se guardan cifradas con AES-GCM del Android Keystore y no se " +
                    "muestran de nuevo. La política de datos de cada proveedor queda como " +
                    "\"sin verificar\" hasta que la confirmes en su documentación o edites el JSON.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderCard(
    provider: ProviderUi,
    busy: Boolean,
    onSetKey: (String, String) -> Unit,
    onRemoveKey: (String) -> Unit,
    onToggleProvider: (String, Boolean) -> Unit,
    onMoveProvider: (String, Int) -> Unit,
    onDiscover: (String) -> Unit,
    onClearErrors: (String) -> Unit,
    onResetCounters: (String) -> Unit,
    onToggleModel: (String, String, Boolean) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    var draftKey by remember(provider.id) { mutableStateOf("") }
    var visible by remember(provider.id) { mutableStateOf(false) }
    val cooldownMs = provider.cooldownUntil - System.currentTimeMillis()

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(provider.displayName, style = MaterialTheme.typography.titleSmall)
                    Text(provider.baseUrl, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = provider.enabled,
                    onCheckedChange = { onToggleProvider(provider.id, it) },
                )
            }

            Text(
                statusText(provider, cooldownMs),
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    !provider.hasKey -> MaterialTheme.colorScheme.error
                    provider.invalidKey -> MaterialTheme.colorScheme.error
                    cooldownMs > 0 -> MaterialTheme.colorScheme.tertiary
                    provider.enabled -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            Text(
                "Política de datos: ${dataPolicyText(provider.dataPolicy)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (provider.dataPolicy == DataPolicy.TRAINS_ON_DATA) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            Text(
                "Éxitos: ${provider.successCount} · Fallos: ${provider.failureCount} · " +
                    "Tokens: ${compact(provider.promptTokens)} entrada / " +
                    "${compact(provider.completionTokens)} salida",
                style = MaterialTheme.typography.bodySmall,
            )

            provider.lastError?.takeIf { it.isNotBlank() }?.let { error ->
                Text(
                    "Último error: ${error.take(220)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onMoveProvider(provider.id, -1) },
                    enabled = !busy,
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Subir prioridad")
                    Text("Subir")
                }
                OutlinedButton(
                    onClick = { onMoveProvider(provider.id, 1) },
                    enabled = !busy,
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Bajar prioridad")
                    Text("Bajar")
                }
                if (provider.supportsModelDiscovery) {
                    OutlinedButton(
                        onClick = { onDiscover(provider.id) },
                        enabled = provider.hasKey && !busy,
                    ) { Text("Descubrir modelos") }
                }
            }

            OutlinedTextField(
                value = draftKey,
                onValueChange = { draftKey = it },
                label = { Text("API Key (se guarda cifrada)") },
                placeholder = {
                    Text(if (provider.hasKey) "•••••• ya configurada" else "Pegá la clave")
                },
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

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = {
                        onSetKey(provider.id, draftKey)
                        draftKey = ""
                    },
                    enabled = draftKey.isNotBlank(),
                ) { Text("Guardar clave") }
                if (provider.hasKey) {
                    TextButton(onClick = { onRemoveKey(provider.id) }) { Text("Borrar clave") }
                }
                TextButton(onClick = { onClearErrors(provider.id) }) { Text("Limpiar errores") }
                TextButton(onClick = { onResetCounters(provider.id) }) { Text("Reiniciar uso") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (provider.apiKeyUrl.isNotBlank()) {
                    TextButton(onClick = { onOpenUrl(provider.apiKeyUrl) }) {
                        Text("Obtener clave")
                    }
                }
                if (provider.docsUrl.isNotBlank()) {
                    TextButton(onClick = { onOpenUrl(provider.docsUrl) }) { Text("Documentación") }
                }
            }

            if (provider.models.isNotEmpty()) {
                HorizontalDivider()
                Text("Modelos (${provider.models.size})", style = MaterialTheme.typography.titleSmall)
                provider.models.take(12).forEach { model ->
                    ModelRow(
                        model = model,
                        onToggle = { enabled -> onToggleModel(provider.id, model.id, enabled) },
                    )
                }
                if (provider.models.size > 12) {
                    Text(
                        "… y ${provider.models.size - 12} más. El router prueba hasta 5 por proveedor.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                Text(
                    "Sin modelos confirmados. Escribí una clave y usá Descubrir modelos, " +
                        "o importá un JSON con IDs verificados en la documentación oficial.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ModelRow(
    model: ProviderModelUi,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(model.displayName, style = MaterialTheme.typography.bodySmall)
            val details = buildList {
                if (model.dead) add("marcado como retirado")
                model.contextTokens?.let { add("$it tokens de contexto") }
                if (model.failureCount > 0) add("fallos: ${model.failureCount}")
                if (model.lastLatencyMs > 0) add("última latencia: ${model.lastLatencyMs} ms")
            }
            if (details.isNotEmpty()) {
                Text(
                    details.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (model.dead) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Switch(checked = model.enabled, onCheckedChange = onToggle)
    }
}

private fun statusText(provider: ProviderUi, cooldownMs: Long): String = when {
    !provider.hasKey -> "Sin API Key"
    !provider.enabled -> "Desactivado por el usuario"
    provider.invalidKey -> "La API Key fue rechazada (401/403)"
    cooldownMs > 0 -> "En espera ${minutes(cooldownMs)} por límite o error reciente"
    else -> "Listo para usarse"
}

private fun dataPolicyText(policy: DataPolicy): String = when (policy) {
    DataPolicy.NO_TRAINING -> "no entrena con tus datos (declarado por el usuario)"
    DataPolicy.TRAINS_ON_DATA -> "puede entrenar con los datos"
    DataPolicy.UNKNOWN -> "sin verificar"
}

private fun minutes(ms: Long): String {
    val total = ((ms + 59_999L) / 60_000L).coerceAtLeast(1L)
    return if (total >= 60L) {
        "${total / 60L} h ${total % 60L} min"
    } else {
        "$total min"
    }
}

private fun compact(value: Long): String = when {
    value >= 1_000_000L -> "${value / 1_000_000L}M"
    value >= 1_000L -> "${value / 1_000L}k"
    else -> value.toString()
}
