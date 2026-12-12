package com.jarvis.android.core.agent

class AgentRouter(private val tools: ToolRegistry) {

    suspend fun tryHandleLocally(text: String): String? {
        val t = text.lowercase().trim()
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
            else -> null
        }
    }

    suspend fun handleToolCall(text: String): String? {
        val regex = Regex("""\[\[tool:([a-zA-Z0-9_]+)\|(\{.*?\})\]\]""")
        val match = regex.find(text) ?: return null
        val name = match.groupValues[1]
        val argsJson = match.groupValues[2]
        val args = parseArgs(argsJson)
        return tools.execute(ToolCall(name, args))
    }

    private fun parseArgs(json: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val regex = Regex(""""([^"]+)"\s*:\s*"([^"]*)"""")
        regex.findAll(json).forEach { m ->
            result[m.groupValues[1]] = m.groupValues[2]
        }
        return result
    }
                          }
