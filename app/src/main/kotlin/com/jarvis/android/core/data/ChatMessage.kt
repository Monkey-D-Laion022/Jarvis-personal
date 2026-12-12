package com.jarvis.android.core.data

/** Quién escribió el mensaje. */
enum class Author { USER, ASSISTANT }

/**
 * Mensaje de chat que usa la capa de UI y de dominio.
 * La persistencia se hace con [ChatMessageEntity] a través de Room.
 */
data class ChatMessage(
    val id: Long = 0L,
    val author: Author,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
    val kind: String? = null,
)
