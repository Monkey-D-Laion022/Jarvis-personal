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

private enum class OriginTone { CLOUD, DEVICE, ERROR }

private data class MessageOrigin(val label: String, val tone: OriginTone)

/**
 * El origen se guarda en `ChatMessage.kind` para que el badge siga visible
 * aunque se cierre y se vuelva a abrir la app.
 */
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
        val provider = kind.substringAfter(':', "").trim().ifBlank { "proveedor" }
        MessageOrigin("☁ Nube · $provider", OriginTone.CLOUD)
    }
    else -> null
}

@Composable
private fun MessageOrigin.color(): Color = when (tone) {
    OriginTone.CLOUD -> MaterialTheme.colorScheme.tertiary
    OriginTone.DEVICE -> MaterialTheme.colorScheme.primary
    OriginTone.ERROR -> MaterialTheme.colorScheme.error
}
