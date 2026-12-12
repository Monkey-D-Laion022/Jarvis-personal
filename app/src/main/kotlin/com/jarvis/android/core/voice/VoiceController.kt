package com.jarvis.android.core.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import java.util.Locale

/** Voz nativa de Android: TextToSpeech para hablar y SpeechRecognizer para escuchar. */
class VoiceController(private val context: Context) : TextToSpeech.OnInitListener {
    private var ttsReady = false
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var recognizer: SpeechRecognizer? = null

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            val engine = tts ?: return
            val result = engine.setLanguage(Locale.forLanguageTag("es-AR"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.forLanguageTag("es"))
            }
        }
    }

    fun speak(text: String) {
        if (!ttsReady || text.isBlank()) return
        tts?.speak(text.take(1200), TextToSpeech.QUEUE_FLUSH, null, "jarvis-tts")
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    fun isSttAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
        onListening: (Boolean) -> Unit,
    ) {
        // Alias para no confundir con RecognitionListener.onError(Int) de más abajo.
        val fail: (String) -> Unit = onError

        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            fail("Falta el permiso de micrófono. Activalo en Ajustes de Android > Apps > JARVIS > Permisos.")
            return
        }
        if (!isSttAvailable()) {
            fail("Reconocimiento de voz no disponible en este dispositivo.")
            return
        }

        stopSpeaking()
        destroyRecognizer()

        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { onListening(true) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { onListening(false) }
            override fun onError(error: Int) {
                onListening(false)
                fail(describeError(error))
                destroyRecognizer()
            }
            override fun onResults(results: Bundle?) {
                onListening(false)
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (text.isNotBlank()) onResult(text) else fail("No se entendió audio.")
                destroyRecognizer()
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        sr.startListening(intent)
    }

    private fun describeError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            "No te escuché bien. Probá de nuevo."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "El reconocimiento de voz necesita conexión en este teléfono."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            "Falta el permiso de micrófono."
        else -> "Error de voz ($code). Probá de nuevo."
    }

    private fun destroyRecognizer() {
        val current = recognizer ?: return
        recognizer = null
        runCatching { current.destroy() }
    }

    fun release() {
        destroyRecognizer()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
