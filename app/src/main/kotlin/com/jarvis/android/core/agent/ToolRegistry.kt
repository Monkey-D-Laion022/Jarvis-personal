package com.jarvis.android.core.agent

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import com.jarvis.android.core.calc.CalcError
import com.jarvis.android.core.calc.CalcResult
import com.jarvis.android.core.calc.Calculator
import com.jarvis.android.core.data.MemoryRepository
import com.jarvis.android.core.devices.DeviceLinkManager
import com.jarvis.android.core.devices.DeviceSendResult
import com.jarvis.android.core.home.HomeActionResult
import com.jarvis.android.core.home.HomeAssistantClient
import com.jarvis.android.core.home.HomeListOutcome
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
    private val home: HomeAssistantClient? = null,
    private val devices: DeviceLinkManager? = null,
) {
    fun isAvailable(name: String): Boolean = when (name) {
        "home_list", "home_control", "home_scene" -> home?.isConfigured() == true
        "device_list", "device_send" -> devices?.pairedDevices()?.isNotEmpty() == true
        else -> true
    }

    fun agentHelp(): String = buildString {
        appendLine("get_time() → hora actual.")
        appendLine("get_date() → fecha actual.")
        appendLine("get_device_info() → datos del teléfono.")
        appendLine("get_battery() → batería.")
        appendLine("calculator(expression) → cuenta matemática.")
        appendLine("memory_save(text) / memory_search(query) → memorias.")
        appendLine("note_save(text) / notes_list() → notas.")
        if (isAvailable("home_list")) {
            appendLine("home_list() → lista entidades de Home Assistant.")
            appendLine("home_control(entity, action, brightness?) → action: on/off/toggle; entity puede ser nombre o entity_id.")
            appendLine("home_scene(name) → activa una escena.")
        }
        if (isAvailable("device_list")) {
            appendLine("device_list() → dispositivos emparejados.")
            appendLine("device_send(device, text) → envía un mensaje a un dispositivo emparejado.")
        }
    }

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
        "home_list" -> {
            when (val result = home?.fetchEntities()) {
                is HomeListOutcome.Success -> result.entities.take(30).joinToString("\n") {
                    "- ${it.name} (${it.entityId}): ${it.friendlyState}"
                }
                is HomeListOutcome.Failure -> result.message
                null -> "Hogar no configurado."
            }
        }
        "home_control" -> {
            val entity = call.args["entity"] ?: call.args["query"] ?: call.args["name"]
                ?: return "Falta la entidad o el nombre del dispositivo."
            val action = call.args["action"] ?: "toggle"
            val brightness = call.args["brightness"]?.toIntOrNull()
            when (val result = home?.control(entity, action, brightness)) {
                is HomeActionResult.Success -> result.message
                is HomeActionResult.Failure -> result.message
                null -> "Hogar no configurado. Cargá la URL y el token en Ajustes → Hogar inteligente."
            }
        }
        "home_scene" -> {
            val name = call.args["name"] ?: call.args["scene"] ?: call.args["text"]
                ?: return "Falta el nombre de la escena."
            when (val result = home?.control("escena $name", "on")) {
                is HomeActionResult.Success -> result.message
                is HomeActionResult.Failure -> result.message
                null -> "Hogar no configurado."
            }
        }
        "device_list" -> {
            val paired = devices?.pairedDevices().orEmpty()
            if (paired.isEmpty()) {
                "No hay dispositivos emparejados."
            } else {
                paired.joinToString("\n") { "- ${it.name} (${it.id}) en ${it.host}:${it.port}" }
            }
        }
        "device_send" -> {
            val query = call.args["device"] ?: call.args["id"] ?: call.args["name"]
                ?: return "Falta el dispositivo de destino."
            val text = call.args["text"] ?: return "Falta el texto del mensaje."
            val paired = devices?.pairedDevices().orEmpty()
            val target = paired.firstOrNull {
                it.id.equals(query, true) || it.name.equals(query, true)
            } ?: paired.firstOrNull {
                it.id.contains(query, true) || it.name.contains(query, true)
            }
            if (target == null) {
                "No encontré un dispositivo emparejado que coincida con «$query»."
            } else {
                when (val result = devices?.send(target.id, text)) {
                    is DeviceSendResult.Success -> result.message
                    is DeviceSendResult.Failure -> result.message
                    null -> "No hay conexión de dispositivos disponible."
                }
            }
        }
        else -> "Herramienta desconocida: ${call.name}"
    }
}
