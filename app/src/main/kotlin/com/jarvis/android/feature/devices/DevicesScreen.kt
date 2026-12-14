package com.jarvis.android.feature.devices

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    state: DevicesUiState,
    onBack: () -> Unit,
    onSaveName: (String) -> Unit,
    onStartPairing: () -> Unit,
    onStopPairing: () -> Unit,
    onDiscover: () -> Unit,
    onPair: (String, String) -> Unit,
    onPairManual: (String, Int, String) -> Unit,
    onRemove: (String) -> Unit,
    onSend: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    var nameDraft by rememberSaveable { mutableStateOf(state.localName) }
    var codeDraft by rememberSaveable { mutableStateOf("") }
    var manualHost by rememberSaveable { mutableStateOf("") }
    var manualPort by rememberSaveable { mutableStateOf("47831") }
    var manualCode by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(state.localName) {
        if (state.localName.isNotBlank()) nameDraft = state.localName
    }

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
                Text("Dispositivos y TV", style = MaterialTheme.typography.titleMedium)
            }
        }

        item {
            Text(
                "Conexión directa en la misma red Wi-Fi, sin servidores externos. " +
                    "El emparejamiento usa un código de 6 dígitos y después los mensajes " +
                    "viajan cifrados con AES-256-GCM.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Este dispositivo", style = MaterialTheme.typography.titleSmall)
                    Text("ID: ${state.localId}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Nombre visible") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = { onSaveName(nameDraft) },
                        enabled = nameDraft.isNotBlank(),
                    ) { Text("Guardar nombre") }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Emparejar un dispositivo", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Generá un código acá y escribilo en el otro dispositivo, o usá " +
                            "el código que generó el otro equipo.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (state.pairingCode == null) {
                        Button(onClick = onStartPairing) { Text("Generar código de 6 dígitos") }
                    } else {
                        Text(
                            "Código: ${state.pairingCode}",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(onClick = onStopPairing) { Text("Cerrar emparejamiento") }
                    }
                    OutlinedTextField(
                        value = codeDraft,
                        onValueChange = { codeDraft = it.filter(Char::isDigit).take(6) },
                        label = { Text("Código del otro dispositivo") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = onDiscover,
                        enabled = !state.busy,
                    ) { Text(if (state.busy) "Buscando…" else "Buscar dispositivos en la red") }
                }
            }
        }

        items(state.discovered, key = { "discovered-${it.id}" }) { device ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${device.host}:${device.port} · " +
                            if (device.pairing) "esperando código" else "emparejamiento cerrado",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = { onPair(device.id, codeDraft) },
                        enabled = codeDraft.length == 6 && !state.busy,
                    ) { Text("Emparejar con este código") }
                }
            }
        }

        item {
            HorizontalDivider()
            Text("Emparejamiento manual", style = MaterialTheme.typography.titleSmall)
            Text(
                "Si el router bloquea el descubrimiento, escribí la IP del otro dispositivo.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = manualHost,
                    onValueChange = { manualHost = it },
                    label = { Text("IP o host") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = manualPort,
                    onValueChange = { manualPort = it.filter(Char::isDigit).take(5) },
                    label = { Text("Puerto") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = manualCode,
                onValueChange = { manualCode = it.filter(Char::isDigit).take(6) },
                label = { Text("Código de 6 dígitos") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = {
                    onPairManual(
                        manualHost,
                        manualPort.toIntOrNull() ?: 47831,
                        manualCode,
                    )
                },
                enabled = manualHost.isNotBlank() && manualCode.length == 6 && !state.busy,
            ) { Text("Emparejar manualmente") }
        }

        item {
            HorizontalDivider()
            Text("Dispositivos emparejados", style = MaterialTheme.typography.titleSmall)
            if (state.paired.isEmpty()) {
                Text("Todavía no hay dispositivos emparejados.", style = MaterialTheme.typography.bodySmall)
            }
        }

        items(state.paired, key = { "paired-${it.id}" }) { device ->
            var messageDraft by rememberSaveable(device.id) { mutableStateOf("") }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleSmall)
                    Text("${device.host}:${device.port}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = messageDraft,
                        onValueChange = { messageDraft = it },
                        label = { Text("Mensaje para este dispositivo") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (messageDraft.isNotBlank()) {
                                    onSend(device.id, messageDraft)
                                    messageDraft = ""
                                }
                            },
                            enabled = messageDraft.isNotBlank() && !state.busy,
                        ) { Text("Enviar") }
                        OutlinedButton(
                            onClick = { onRemove(device.id) },
                            enabled = !state.busy,
                        ) { Text("Eliminar") }
                    }
                }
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
            Text(
                "Android TV: la app también se puede abrir en TV con control remoto. " +
                    "El emparejamiento no usa Internet ni cuentas; si el router aísla a los " +
                    "clientes, el descubrimiento puede fallar y hay que usar la IP manual.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
