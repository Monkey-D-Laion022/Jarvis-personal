package com.jarvis.android.core.ai

data class ModelSpec(
    val id: String,
    val displayName: String,
    val filename: String,
    val url: String,
    val sizeBytes: Long,
    val license: String,
    val recommended: Boolean = false,
    val notes: String = "",
)

object ModelCatalog {
    val models: List<ModelSpec> = listOf(
        ModelSpec(
            id = "qwen2.5-0.5b-instruct-q4_k_m",
            displayName = "Qwen2.5 0.5B Instruct (Q4_K_M) — recomendado",
            filename = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            sizeBytes = 491_400_032L,
            license = "Apache-2.0",
            recommended = true,
            notes = "El más liviano. Buen punto de partida para Redmi 14C (CPU)."
        ),
        ModelSpec(
            id = "qwen2.5-0.5b-instruct-q8_0",
            displayName = "Qwen2.5 0.5B Instruct (Q8_0)",
            filename = "qwen2.5-0.5b-instruct-q8_0.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q8_0.gguf",
            sizeBytes = 675_710_816L,
            license = "Apache-2.0",
            notes = "Más calidad que Q4, pero usa más RAM/almacenamiento."
        ),
        ModelSpec(
            id = "qwen2.5-1.5b-instruct-q4_k_m",
            displayName = "Qwen2.5 1.5B Instruct (Q4_K_M)",
            filename = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            sizeBytes = 1_117_320_736L,
            license = "Apache-2.0",
            notes = "Mejor calidad, pero pesado para 4 GB de RAM. Puede ser lento o fallar por memoria."
        ),
    )

    fun byId(id: String?): ModelSpec? = models.firstOrNull { it.id == id }
    fun recommended(): ModelSpec = models.first { it.recommended }
}
