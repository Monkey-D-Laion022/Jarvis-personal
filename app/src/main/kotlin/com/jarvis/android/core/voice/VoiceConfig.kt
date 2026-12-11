package com.jarvis.android.core.voice

/**
 * Configuración de voz que puede viajar entre capas sin acoplarse a SharedPreferences.
 * La persistencia real vive en [com.jarvis.android.core.settings.SettingsStore].
 */
data class VoiceConfig(
    val useCloudVoice: Boolean = false,
    val provider: String = "ElevenLabs",
    val voiceId: String = ElevenLabsVoices.DEFAULT_VOICE_ID,
    val monthlyCharacterQuota: Int = 10_000,
)

data class CloudVoiceOption(
    val id: String,
    val label: String,
)

/**
 * Voces públicas preconfiguradas de ElevenLabs.
 * El usuario también puede pegar cualquier voice_id manualmente desde Ajustes.
 */
object ElevenLabsVoices {
    const val DEFAULT_VOICE_ID = "pNInz6obpgDQGcFmaJgB"

    val options: List<CloudVoiceOption> = listOf(
        CloudVoiceOption("pNInz6obpgDQGcFmaJgB", "Adam (masculina, grave)"),
        CloudVoiceOption("21m00Tcm4TlvDq8ikWAM", "Rachel (femenina, clara)"),
        CloudVoiceOption("TxGEqnHWrfWFTfGW9XjX", "Josh (masculina, joven)"),
        CloudVoiceOption("EXAVITQu4vr4xnSDxMaL", "Bella (femenina, suave)"),
        CloudVoiceOption("VR6AewLTigWG4xSOukaG", "Arnold (masculina, firme)"),
        CloudVoiceOption("yoZ06aMxZJJ28mfd3POQ", "Sam (masculina, neutra)"),
    )

    fun labelFor(voiceId: String): String =
        options.firstOrNull { it.id == voiceId }?.label ?: voiceId.ifBlank { "Voz por defecto" }
}
