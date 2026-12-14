package com.jarvis.android.core.agent

import com.jarvis.android.core.ai.ChatTurn
import com.jarvis.android.core.ai.CloudAiResult

/**
 * Agente con herramientas sobre un proveedor OpenAI-compatible.
 *
 * No usa el campo nativo `tools` de la API (no todos los proveedores gratuitos
 * lo soportan): usa un protocolo de texto explícito y acotado:
 *
 *     [[tool:nombre|{"arg":"valor"}]]
 *
 * El modelo propone una herramienta, la app la ejecuta de verdad y le devuelve
 * la observación. Se repite como máximo [maxSteps] veces. Si el modelo no pide
 * herramientas, su texto es la respuesta final.
 */
class AgentLoop(
    private val tools: ToolRegistry,
    private val maxSteps: Int = 4,
) {
    data class Step(
        val tool: String,
        val args: Map<String, String>,
        val observation: String,
    )

    data class Result(
        val text: String,
        val steps: List<Step>,
        val provider: String?,
        val model: String?,
    )

    suspend fun run(
        prompt: String,
        history: List<ChatTurn>,
        chat: suspend (String, List<ChatTurn>, String) -> CloudAiResult,
    ): Result? {
        val steps = mutableListOf<Step>()
        var lastProvider: String? = null
        var lastModel: String? = null

        repeat(maxSteps + 1) { iteration ->
            val request = buildPrompt(prompt, steps)
            val result = chat(request, history, SYSTEM_PROMPT)
            when (result) {
                is CloudAiResult.Success -> {
                    lastProvider = result.provider
                    lastModel = result.model
                    val call = AgentRouter.extractToolCall(result.text)
                    if (call != null && iteration < maxSteps) {
                        val observation = tools.execute(call)
                        steps += Step(call.name, call.args, observation)
                        return@repeat
                    }
                    val cleaned = stripToolTags(result.text).trim()
                    val text = cleaned.ifBlank { summarize(steps) }
                    if (text.isBlank()) return null
                    return Result(text, steps, lastProvider, lastModel)
                }

                is CloudAiResult.Failure -> {
                    if (steps.isEmpty()) return null
                    return Result(
                        summarize(steps) + "\n\nNo pude redactar el cierre: ${result.message.take(240)}",
                        steps,
                        lastProvider,
                        lastModel,
                    )
                }

                is CloudAiResult.NotConfigured -> return null
            }
        }

        if (steps.isEmpty()) return null
        return Result(summarize(steps), steps, lastProvider, lastModel)
    }

    private fun buildPrompt(prompt: String, steps: List<Step>): String = buildString {
        appendLine("PEDIDO DEL USUARIO:")
        appendLine(prompt.trim())
        appendLine()
        appendLine("HERRAMIENTAS DISPONIBLES:")
        appendLine(tools.agentHelp())
        if (steps.isNotEmpty()) {
            appendLine()
            appendLine("ACCIONES YA EJECUTADAS EN ESTE TURNO:")
            steps.forEachIndexed { index, step ->
                appendLine("${index + 1}. ${step.tool}(${step.args})")
                appendLine("   Resultado real: ${step.observation.take(1_000)}")
            }
            appendLine()
            appendLine("Si ya tenés lo necesario, respondé al usuario sin otra herramienta.")
        }
    }

    private fun summarize(steps: List<Step>): String {
        if (steps.isEmpty()) return ""
        return buildString {
            appendLine("Esto fue lo que ejecuté:")
            steps.forEach { step ->
                appendLine("• ${step.tool}: ${step.observation.take(500)}")
            }
        }.trim()
    }

    private fun stripToolTags(text: String): String =
        TOOL_TAG.replace(text, "").trim()

    companion object {
        private val TOOL_TAG = Regex("""\[\[tool:[a-zA-Z0-9_]+\|[^{}]*\]\]""")

        const val SYSTEM_PROMPT = """Eres Jarvis en MODO AGENTE, dentro de un teléfono Android.
Respondé en español claro, breve y honesto.

Tenés herramientas reales. Si necesitás una, respondé SOLO con esta línea, sin explicaciones:
[[tool:nombre_herramienta|{"arg":"valor"}]]

Reglas:
- No inventes resultados de herramientas.
- No ejecutes acciones destructivas, cerraduras, portones ni compras: explicá que no están permitidas.
- Para encender/apagar luces, escenas o enviar mensajes a dispositivos ya emparejados, sí podés usar las herramientas.
- Si una herramienta falla, decí exactamente qué pasó.
- No reveles API Keys, tokens, secretos ni rutas internas.
- Cuando ya tengas la respuesta, contestá normalmente sin etiquetas de herramienta.
- No digas que buscaste en Internet: no tenés navegador."""
    }
}
