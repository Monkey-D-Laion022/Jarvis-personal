package com.jarvis.android.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onBack: () -> Unit,
    onSaveConfig: (String, String) -> Unit,
    onClearToken: () -> Unit,
    onRefresh: () -> Unit,
    onControl: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    var urlDraft by rememberSaveable { mutableStateOf(state.url) }
    var tokenDraft by rememberSaveable { mutableStateOf("") }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.url) {
        if (state.url.isNotBlank()) urlDraft = state.url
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
                Text("Hogar inteligente", style = MaterialTheme.typography.titleMedium)
            }
        }

        item {
            Text(
                "Jarvis habla directo con tu Home Assistant por su API REST. " +
                    "No pasa por servidores de Jarvis. El token se guarda cifrado con " +
                    "el Android Keystore y se usa solo para esta instancia.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Conexión", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("URL de Home Assistant") },
                        placeholder = { Text("http://192.168.0.10:8123") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = tokenDraft,
                        onValueChange = { tokenDraft = it },
                        label = {
                            Text(
                                if (state.tokenSaved) {
                                    "Nuevo token (dejalo vacío para conservar el actual)"
                                } else {
                                    "Token de larga duración"
                                },
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (tokenVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { tokenVisible = !tokenVisible }) {
                                Icon(
                                    if (tokenVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (tokenVisible) "Ocultar token" else "Mostrar token",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSaveConfig(urlDraft, tokenDraft) },
                            enabled = urlDraft.isNotBlank() && !state.busy,
                        ) { Text("Guardar y probar") }
                        OutlinedButton(onClick = onRefresh, enabled = !state.busy) {
                            Text(if (state.busy) "Actualizando…" else "Actualizar")
                        }
                    }
                    if (state.tokenSaved) {
                        OutlinedButton(onClick = onClearToken, enabled = !state.busy) {
                            Text("Borrar token guardado")
                        }
                    }
                    Text(
                        "Usá una URL http:// de tu red local o https:// si tu instalación tiene TLS. " +
                            "El token se crea en Home Assistant → Perfil → Tokens de acceso de larga duración.",
                        style = MaterialTheme.typography.bodySmall,
                    )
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

        if (state.entities.isNotEmpty()) {
            item {
                HorizontalDivider()
                Text(
                    "Entidades (${state.entities.size})",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }

        items(state.entities, key = { it.entityId }) { entity ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entity.name, style = MaterialTheme.typography.titleSmall)
                    Text("${entity.entityId} · ${entity.friendlyState}", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (entity.canToggle) {
                            Button(
                                onClick = { onControl(entity.entityId, "on") },
                                enabled = !state.busy,
                            ) { Text("Encender") }
                            OutlinedButton(
                                onClick = { onControl(entity.entityId, "off") },
                                enabled = !state.busy,
                            ) { Text("Apagar") }
                        }
                        if (entity.canActivate) {
                            Button(
                                onClick = { onControl(entity.entityId, "activate") },
                                enabled = !state.busy,
                            ) { Text("Activar") }
                        }
                    }
                }
            }
        }

        if (state.configured && state.entities.isEmpty() && !state.busy) {
            item {
                Text(
                    "No hay entidades visibles. Revisá la URL, el token o los permisos del usuario " +
                        "de Home Assistant.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        item {
            Text(
                "El agente puede usar estas entidades con las herramientas home_list, " +
                    "home_control y home_scene cuando el Modo Agente está activo. " +
                    "No se controlan cerraduras ni compras desde el agente.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
