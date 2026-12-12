package com.jarvis.android.core.agent

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import com.jarvis.android.core.calc.CalcError
import com.jarvis.android.core.calc.CalcResult
import com.jarvis.android.core.calc.Calculator
import com.jarvis.android.core.data.MemoryRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ToolCall(
    val name: String,
    val args: Map<String, String> = emptyMap(),
)

class ToolRegistry(
    private val context: Context,
    private val memory: MemoryRepository,
) {
    suspend fun execute(call: ToolCall): String = when (call.name) {
        "get_time" -> {
            val now = Date()
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            "Hora actual: ${fmt.format(now)}"
        }
        "get_date" -> {
            val now = Date()
            val fmt = SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy", Locale("es", "AR"))
            "Fecha actual: ${fmt.format(now)}"
        }
        "get_device_info" -> {
            "Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) | ABI: ${Build.SUPPORTED_ABIS.firstOrNull() ?: "?"}"
        }
        "get_battery" -> {
            val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (level < 0) {
                "No pude leer el nivel de batería en este dispositivo."
            } else {
                val charging = manager?.isCharging == true
                "Batería: $level% (${if (charging) "cargando" else "descargando"})."
            }
        }
        "calculator" -> {
            val expr = call.args["expression"] ?: call.args["input"] ?: ""
            try {
                when (val result = Calculator.evaluate(expr)) {
                    is CalcResult.Success -> "Resultado: ${result.format()}"
                    is CalcResult.Failure -> "No pude calcular: ${result.error.name}"
                }
            } catch (t: Throwable) {
                "No pude calcular: ${t.message ?: CalcError.SYNTAX.name}"
            }
        }
        "memory_save" -> {
            val text = call.args["text"] ?: return "Falta el texto de la memoria."
            memory.saveMemory(text)
            "Memoria guardada."
        }
        "memory_search" -> {
            val query = call.args["query"] ?: return "Falta la consulta."
            val results = memory.search(query, 5)
            if (results.isEmpty()) "No encontré memorias relacionadas." else results.joinToString("\n") { "- $it" }
        }
        "note_save" -> {
            val text = call.args["text"] ?: return "Falta el texto de la nota."
            memory.saveNote(text)
            "Nota guardada."
        }
        "notes_list" -> {
            val notes = memory.recentNotes(10)
            if (notes.isEmpty()) "No hay notas guardadas." else notes.joinToString("\n") { "- $it" }
        }
        else -> "Herramienta desconocida: ${call.name}"
    }
}
