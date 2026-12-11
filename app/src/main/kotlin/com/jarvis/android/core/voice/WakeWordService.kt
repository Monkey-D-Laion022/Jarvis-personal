package com.jarvis.android.core.voice

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log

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
        Log.i(TAG, "Wake word scaffold iniciado (sin detección real todavía).")
    }

    private fun stopWakeLoop() {
        Log.i(TAG, "Wake word scaffold detenido.")
    }

    companion object {
        private const val TAG = "WakeWordService"

        const val ACTION_START = "com.jarvis.android.action.WAKE_WORD_START"
        const val ACTION_STOP = "com.jarvis.android.action.WAKE_WORD_STOP"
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
