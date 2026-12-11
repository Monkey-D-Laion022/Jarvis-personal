package com.jarvis.android.core.voice

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import com.google.gson.annotations.SerializedName
import com.jarvis.android.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.io.File
import java.util.concurrent.TimeUnit

data class VoicePlaybackResult(
    val spokenByCloud: Boolean,
    val warning: String? = null,
)

/**
 * Voz en la nube con fallback nativo.
 *
 * - ElevenLabs genera un MP3 y se reproduce con [MediaPlayer].
 * - Si no hay API Key, no hay red, se agotó la cuota gratuita de 10.000
 *   caracteres/mes o la reproducción falla, se usa el TTS de Android
 *   ([VoiceController]).
 * - El contador de cuota es local y aproximado: sirve para avisar, no para
 *   garantizar el saldo real de ElevenLabs.
 */
class CloudVoiceEngine(
    private val context: Context,
    private val settings: SettingsStore,
    private val nativeVoice: VoiceController,
    private val client: OkHttpClient = defaultClient(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var player: MediaPlayer? = null
    private var currentFile: File? = null
    private var job: Job? = null

    private val api: ElevenLabsApi = Retrofit.Builder()
        .baseUrl("https://api.elevenlabs.io/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(ElevenLabsApi::class.java)

    /**
     * Habla sin bloquear al llamador. Cancela cualquier reproducción anterior.
     * [onFinished] se invoca en el hilo principal.
     */
    fun speak(text: String, onFinished: ((VoicePlaybackResult) -> Unit)? = null) {
        val clean = text.trim()
        if (clean.isBlank() || !settings.voiceEnabled) return
        job?.cancel()
        scope.launch(Dispatchers.Main) { releasePlayer() }
        job = scope.launch {
            val result = mutex.withLock { speakInternal(clean) }
            if (onFinished != null) {
                withContext(Dispatchers.Main) { onFinished(result) }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        scope.launch(Dispatchers.Main) { releasePlayer() }
        nativeVoice.stopSpeaking()
    }

    /** Estado legible para mostrar en Ajustes. */
    fun quotaStatus(): String {
        if (!settings.useCloudVoice) return "Voz nube desactivada · se usa el TTS de Android."
        if (settings.elevenLabsApiKey.isBlank()) {
            return "Falta la API Key de ElevenLabs · se usa el TTS de Android."
        }
        val remaining = settings.elevenLabsRemaining()
        val used = settings.elevenLabsCharsUsed
        return "ElevenLabs: $used / ${SettingsStore.ELEVENLABS_FREE_QUOTA} caracteres usados " +
            "este mes · quedan $remaining."
    }

    /** Aviso si estamos cerca del límite gratuito (o ya lo pasamos). */
    fun quotaWarning(): String? {
        if (!settings.useCloudVoice) return null
        if (settings.elevenLabsApiKey.isBlank()) {
            return "Modo voz nube activo sin API Key: se usará la voz del sistema."
        }
        val remaining = settings.elevenLabsRemaining()
        return when {
            remaining <= 0 ->
                "Límite gratuito de ElevenLabs alcanzado este mes: se usará la voz del sistema."
            remaining < NEAR_LIMIT_CHARS ->
                "Te quedan $remaining caracteres de ElevenLabs este mes."
            else -> null
        }
    }

    fun release() {
        job?.cancel()
        job = null
        releasePlayer()
        nativeVoice.stopSpeaking()
        scope.cancel()
    }

    private suspend fun speakInternal(text: String): VoicePlaybackResult {
        if (!settings.useCloudVoice) return native(text)
        if (!settings.cloudVoiceProvider.equals("ElevenLabs", ignoreCase = true)) return native(text)

        val apiKey = settings.elevenLabsApiKey.trim()
        if (apiKey.isBlank()) {
            return native(text, "Falta la API Key de ElevenLabs; uso la voz del sistema.")
        }

        val remaining = settings.elevenLabsRemaining()
        if (remaining <= 0) {
            return native(
                text,
                "Límite gratuito de ElevenLabs alcanzado; uso la voz del sistema.",
            )
        }

        // No mandamos más de lo que queda de cuota ni textos gigantes.
        val toSpeak = text.take(minOf(MAX_CHARS_PER_REQUEST, remaining))
        val remainingAfter = (remaining - toSpeak.length).coerceAtLeast(0)
        val warning = when {
            toSpeak.length < text.length ->
                "Límite de ElevenLabs: se leyó solo una parte del texto."
            remainingAfter in 1 until NEAR_LIMIT_CHARS ->
                "Te quedarán $remainingAfter caracteres de ElevenLabs este mes."
            else -> null
        }

        val audio = requestAudio(apiKey, settings.elevenLabsVoiceId, toSpeak)
        if (audio == null) {
            return native(
                text,
                warning ?: "No pude generar la voz en la nube; uso la voz del sistema.",
            )
        }

        return if (play(audio)) {
            settings.registerElevenLabsUsage(toSpeak.length)
            VoicePlaybackResult(spokenByCloud = true, warning = warning)
        } else {
            audio.delete()
            native(text, "No se pudo reproducir el audio de la nube; uso la voz del sistema.")
        }
    }

    private suspend fun native(text: String, warning: String? = null): VoicePlaybackResult =
        withContext(Dispatchers.Main) {
            nativeVoice.speak(text)
            VoicePlaybackResult(spokenByCloud = false, warning = warning)
        }

    private suspend fun requestAudio(apiKey: String, voiceId: String, text: String): File? =
        withContext(Dispatchers.IO) {
            try {
                val response = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                    api.textToSpeech(
                        apiKey = apiKey,
                        voiceId = voiceId.ifBlank { ElevenLabsVoices.DEFAULT_VOICE_ID },
                        body = TtsRequest(
                            text = text,
                            modelId = MODEL_ID,
                            voiceSettings = VoiceSettings(),
                        ),
                    )
                }

                if (response == null) {
                    Log.w(TAG, "ElevenLabs: timeout al pedir el audio")
                    return@withContext null
                }
                if (!response.isSuccessful) {
                    val detail = runCatching { response.errorBody()?.string() }
                        .getOrNull()
                        ?.take(240)
                        .orEmpty()
                    Log.w(TAG, "ElevenLabs HTTP ${response.code()}: $detail")
                    return@withContext null
                }

                val body = response.body() ?: return@withContext null
                val file = File(context.cacheDir, "jarvis_tts_${System.currentTimeMillis()}.mp3")
                body.use { source ->
                    file.outputStream().use { output ->
                        source.byteStream().copyTo(output)
                    }
                }
                if (file.length() <= 0L) {
                    file.delete()
                    null
                } else {
                    file
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.w(TAG, "ElevenLabs: ${t.message ?: t::class.java.simpleName}")
                null
            }
        }

    private suspend fun play(file: File): Boolean = withContext(Dispatchers.Main) {
        releasePlayer()
        currentFile = file
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                releasePlayer()
                file.delete()
            }
            mp.setOnErrorListener { _, _, _ ->
                releasePlayer()
                file.delete()
                true
            }
            mp.prepare()
            mp.start()
            true
        } catch (c: kotlinx.coroutines.CancellationException) {
            releasePlayer()
            file.delete()
            throw c
        } catch (t: Throwable) {
            Log.w(TAG, "No se pudo reproducir el MP3: ${t.message}")
            releasePlayer()
            file.delete()
            false
        }
    }

    private fun releasePlayer() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        // El MP3 temporal se borra también al detener o cancelar una reproducción.
        currentFile?.delete()
        currentFile = null
    }

    private interface ElevenLabsApi {
        @POST("v1/text-to-speech/{voiceId}")
        suspend fun textToSpeech(
            @Header("xi-api-key") apiKey: String,
            @Path("voiceId") voiceId: String,
            @Body body: TtsRequest,
        ): Response<ResponseBody>
    }

    private data class TtsRequest(
        val text: String,
        @SerializedName("model_id") val modelId: String,
        @SerializedName("voice_settings") val voiceSettings: VoiceSettings,
    )

    private data class VoiceSettings(
        val stability: Double = 0.45,
        @SerializedName("similarity_boost") val similarityBoost: Double = 0.75,
        val style: Double = 0.0,
        @SerializedName("use_speaker_boost") val useSpeakerBoost: Boolean = true,
    )

    companion object {
        private const val TAG = "CloudVoiceEngine"
        private const val MODEL_ID = "eleven_multilingual_v2"
        private const val MAX_CHARS_PER_REQUEST = 2_500
        private const val NEAR_LIMIT_CHARS = 1_000
        private const val REQUEST_TIMEOUT_MS = 30_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .build()
    }
}
