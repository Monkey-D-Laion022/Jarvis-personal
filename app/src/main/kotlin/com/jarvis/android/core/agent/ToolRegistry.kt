import android.os.BatteryManager
import com.jarvis.android.core.calc.CalcError
import com.jarvis.android.core.calc.CalcResult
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
                    when (val result = Calculator.evaluate(expr)) {
                        is CalcResult.Success -> "Resultado: ${result.format()}"
                        is CalcResult.Failure -> "No pude calcular: ${result.error.name}"
                    }
                    "No pude calcular: ${t.message ?: CalcError.SYNTAX.name}"
