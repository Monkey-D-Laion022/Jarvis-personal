package com.jarvis.android.core.voice

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log

/**
 * Scaffold de wake word ("Jarvis, …") para el teléfono y para dispositivos futuros.
 *
 * IMPORTANTE: esta clase NO detecta la palabra clave todavía. Es un punto de
 * extensión deliberadamente vacío para no fingir una capacidad que no existe.
 *
 * ## Cómo integrar openWakeWord en Android
 *
 * 1. Conseguir un modelo `.onnx` entrenado (por ejemplo, el modelo "hey jarvis"
 *    de openWakeWord, o uno propio entrenado con el dataset de tu voz).
 * 2. Agregar ONNX Runtime Mobile al módulo `:app`:
 *    `implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")`.
 * 3. Capturar audio con `AudioRecord` en PCM 16-bit, 16 kHz, mono, en bloques
 *    de 80 ms (1280 muestras). openWakeWord espera features melspectrogram de
 *    16 kHz; se puede usar el preprocesador oficial o replicar el pipeline.
 * 4. Pasar los bloques por el modelo `.onnx` y comparar el score con un umbral
 *    (p. ej. 0.5) durante N frames consecutivos para evitar falsos positivos.
 * 5. Cuando se detecta la wake word:
 *    - pausar la captura,
 *    - abrir el reconocedor de voz / grabar la orden,
 *    - enviar el texto a `AiRouter.route(...)`,
 *    - hablar la respuesta con `CloudVoiceEngine` (o el TTS nativo),
 *    - reanudar la escucha.
 * 6. En Android 13+ pedir `POST_NOTIFICATIONS` y, si el servicio queda en
 *    segundo plano, usar `startForeground(...)` con
 *    `android:foregroundServiceType="microphone"` y el permiso
 *    `FOREGROUND_SERVICE_MICROPHONE`.
 *
 * ## Integración con Raspberry Pi / ESP32
 *
 * El objetivo es que el teléfono sea el cerebro y los dispositivos sean sensores
 * y actuadores. Este servicio puede exponer/consumir un protocolo simple:
 *
 * - `POST /wake` con `{ "deviceId": "...", "score": 0.87 }` cuando un ESP32
 *   detecta la wake word localmente (los ESP32 pueden correr un modelo TFLite
 *   pequeño o un detector por energía + palabra).
 * - WebSocket `ws://<telefono>:<puerto>/jarvis` para enviar
 *   `{ "type": "transcript", "text": "..." }` y recibir
 *   `{ "type": "reply", "text": "..." }`.
 * - Para Raspberry Pi se puede usar el mismo contrato HTTP/WebSocket o MQTT.
 *
 * La implementación de red debe quedar detrás de una interfaz (por ejemplo
 * `DeviceTransport`) para no acoplar el resto de la app a un protocolo.
 *
 * Nota de seguridad: si se expone un servidor HTTP/WebSocket en la LAN, usar
 * un token compartido y no aceptar conexiones desde Internet sin TLS.
 */
class WakeWordService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startWakeLoop()
            ACTION_STOP -> stopWakeLoop()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopWakeLoop()
        super.onDestroy()
    }

    private fun startWakeLoop() {
        // TODO: inicializar AudioRecord + ONNX Runtime y comenzar la detección.
        // Por ahora solo dejamos el servicio vivo sin consumir micrófono.
        Log.i(TAG, "Wake word scaffold iniciado (sin detección real todavía).")
    }

    private fun stopWakeLoop() {
        // TODO: detener AudioRecord, liberar el entorno ONNX y cerrar sockets.
        Log.i(TAG, "Wake word scaffold detenido.")
    }

    companion object {
        private const val TAG = "WakeWordService"

        const val ACTION_START = "com.jarvis.android.action.WAKE_WORD_START"
        const val ACTION_STOP = "com.jarvis.android.action.WAKE_WORD_STOP"

        /** Extensión futura: endpoint del dispositivo (Raspberry Pi / ESP32). */
        const val EXTRA_DEVICE_ENDPOINT = "device_endpoint"

        fun start(context: Context, deviceEndpoint: String? = null) {
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_START
                if (!deviceEndpoint.isNullOrBlank()) {
                    putExtra(EXTRA_DEVICE_ENDPOINT, deviceEndpoint)
                }
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, WakeWordService::class.java).apply { action = ACTION_STOP },
            )
        }
    }
}
