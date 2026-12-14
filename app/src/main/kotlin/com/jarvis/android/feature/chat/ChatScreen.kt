package com.jarvis.android.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.jarvis.android.core.data.Author
import com.jarvis.android.core.data.ChatMessage

@Composable
fun ChatScreen(
    messages: List<ChatMessage>,
    input: String,
    isGenerating: Boolean,
    listening: Boolean,
    status: String,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onMic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size, messages.lastOrNull()?.text) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }
    Column(modifier.fillMaxSize().imePadding()) {
        Text(
            status,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                messages,
                key = { it.id.toString() + it.author.name + it.text.hashCode() },
            ) { msg ->
                val isUser = msg.author == Author.USER
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                ) {
                    Surface(
                        color = if (isUser) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.widthIn(max = 320.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                msg.text.ifBlank { if (isGenerating && !isUser) "…" else "" },
                                color = if (isUser) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            val origin = if (!isUser) originOf(msg.kind) else null
                            if (origin != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    origin.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = origin.color(),
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = onInput,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Escribí un mensaje…") },
                maxLines = 4,
            )
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = onMic, enabled = !isGenerating) {
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = "Voz",
                    tint = if (listening) {
                        Color(0xFFEF4444)
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
            if (isGenerating) {
                IconButton(onClick = onStop) {
                    Icon(Icons.Filled.Stop, contentDescription = "Detener")
                }
            } else {
                IconButton(onClick = onSend, enabled = input.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar")
                }
            }
        }
    }
}

private enum class OriginTone { CLOUD, DEVICE, ERROR }

private data class MessageOrigin(val label: String, val tone: OriginTone)

private fun originOf(kind: String?): MessageOrigin? = when {
    kind == null -> null
    kind == "AI_LOCAL" || kind == "AI" ->
        MessageOrigin("📱 Dispositivo · modelo local", OriginTone.DEVICE)
    kind == "LOCAL_COMMAND" ->
        MessageOrigin("📱 Dispositivo · comando", OriginTone.DEVICE)
    kind == "LOCAL_LIMITATION" || kind == "LIMITATION" ->
        MessageOrigin("📱 Dispositivo · límite", OriginTone.DEVICE)
    kind in setOf("SMALL_TALK", "INFO", "CALCULATION", "CONFIRMATION") ->
        MessageOrigin("📱 Dispositivo · comando", OriginTone.DEVICE)
    kind == "ERROR" ->
        MessageOrigin("⚠ Error", OriginTone.ERROR)
    kind.startsWith("AI_CLOUD") -> {
        val payload = kind.substringAfter(':', "").trim()
        val provider = payload.substringBefore('|').trim().ifBlank { "proveedor" }
        val model = payload.substringAfter('|', "").trim()
        val label = if (model.isBlank()) {
            "☁ Nube · $provider"
        } else {
            "☁ Nube · $provider · $model"
        }
        MessageOrigin(label, OriginTone.CLOUD)
    }
    else -> null
}

@Composable
private fun MessageOrigin.color(): Color = when (tone) {
    OriginTone.CLOUD -> MaterialTheme.colorScheme.tertiary
    OriginTone.DEVICE -> MaterialTheme.colorScheme.primary
    OriginTone.ERROR -> MaterialTheme.colorScheme.error
}
