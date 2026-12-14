package com.jarvis.android.core.agent

import com.google.gson.JsonParser

class AgentRouter(private val tools: ToolRegistry) {

    suspend fun tryHandleLocally(text: String): String? {
        val t = text.lowercase().trim()

        if (tools.isAvailable("home_control")) {
            homeCommand(text)?.let { return it }
        }

        return when {
            Regex("""\b(qué hora|que hora|hora es|hora actual)\b""").containsMatchIn(t) ->
                tools.execute(ToolCall("get_time", emptyMap()))
            Regex("""\b(fecha|qué día|que dia|día es|dia es)\b""").containsMatchIn(t) ->
                tools.execute(ToolCall("get_date", emptyMap()))
            Regex("""\b(dispositivo|tel[eé]fono|modelo|android|sistema)\b""").containsMatchIn(t) && Regex("""\b(info|informaci[oó]n|qué|que|cual|cuál|mi)\b""").containsMatchIn(t) ->
                tools.execute(ToolCall("get_device_info", emptyMap()))
            Regex("""\b(bater[ií]a|nivel de carga|carga)\b""").containsMatchIn(t) ->
                tools.execute(ToolCall("get_battery", emptyMap()))
            t.startsWith("calcula ") || t.startsWith("calculá ") ->
                tools.execute(ToolCall("calculator", mapOf("expression" to text.substringAfter(' ').trim())))
            t.startsWith("recorda ") || t.startsWith("recordá ") || t.startsWith("recuerda ") ->
                tools.execute(ToolCall("memory_save", mapOf("text" to text.substringAfter(' ').trim())))
            t.startsWith("busca en memoria ") ->
                tools.execute(ToolCall("memory_search", mapOf("query" to text.substringAfter("busca en memoria ").trim())))
            t.startsWith("guarda nota ") ->
                tools.execute(ToolCall("note_save", mapOf("text" to text.substringAfter("guarda nota ").trim())))
            t == "notas" || t == "mis notas" || t == "lista de notas" ->
                tools.execute(ToolCall("notes_list", emptyMap()))
            t == "estado de la casa" || t == "lista de dispositivos" ->
                tools.execute(ToolCall("home_list", emptyMap()))
            else -> null
        }
    }

    suspend fun handleToolCall(text: String): String? {
        val call = extractToolCall(text) ?: return null
        return tools.execute(call)
    }

    private suspend fun homeCommand(text: String): String? {
        val raw = text.trim()
        val lower = raw.lowercase()
        if (lower == "estado de la casa" || lower == "lista de dispositivos") {
            return tools.execute(ToolCall("home_list", emptyMap()))
        }

        val scene = Regex(
            """^\s*(?:activ[aá]r?|ejecut[aá]r?|pon(?:er)?|escena)\s+(?:la\s+)?(?:escena\s+)?(.+)$""",
            RegexOption.IGNORE_CASE,
        ).find(raw)
        if (scene != null && (lower.contains("escena") || lower.startsWith("activ"))) {
            val name = scene.groupValues[1].trim()
            if (name.isNotBlank()) {
                return tools.execute(ToolCall("home_scene", mapOf("name" to name)))
            }
        }

        val on = Regex(
            """^\s*(prende|prendé|enciende|encendé|activa|activá)\s+(.+)$""",
            RegexOption.IGNORE_CASE,
        ).find(raw)
        if (on != null) {
            val entity = on.groupValues[2].trim()
            if (entity.isNotBlank()) {
                return tools.execute(
                    ToolCall("home_control", mapOf("entity" to entity, "action" to "on")),
                )
            }
        }

        val off = Regex(
            """^\s*(apaga|apagá|desactiva|desactivá)\s+(.+)$""",
            RegexOption.IGNORE_CASE,
        ).find(raw)
        if (off != null) {
            val entity = off.groupValues[2].trim()
            if (entity.isNotBlank()) {
                return tools.execute(
                    ToolCall("home_control", mapOf("entity" to entity, "action" to "off")),
                )
            }
        }

        return null
    }

    companion object {
        private val TOOL_TAG = Regex(
            """\[\[tool:([a-zA-Z0-9_]+)\|(\{[^{}]*\})\]\]""",
            RegexOption.DOT_MATCHES_ALL,
        )

        fun extractToolCall(text: String): ToolCall? {
            val match = TOOL_TAG.find(text) ?: return null
            val name = match.groupValues[1]
            val rawArgs = match.groupValues[2]
            val args = runCatching {
                val obj = JsonParser.parseString(rawArgs).asJsonObject
                obj.entrySet().associate { (key, value) ->
                    key to if (value.isJsonPrimitive) value.asString else value.toString()
                }
            }.getOrDefault(emptyMap())
            return ToolCall(name, args)
        }
    }
}
