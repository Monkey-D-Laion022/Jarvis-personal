package com.jarvis.android.core.data

import com.jarvis.android.core.ai.ChatTurn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

/**
 * Único punto de acceso al historial de chat.
 * Usa Room (ChatDao) y traduce entre ChatMessageEntity (persistencia) y ChatMessage (dominio/UI).
 */
class ChatRepository(
    private val dao: ChatDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Historial observable, en orden cronológico. */
    fun observeMessages(): Flow<List<ChatMessage>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    /** Lectura puntual de los últimos [limit] mensajes, en orden cronológico. */
    suspend fun listMessages(limit: Int = 200): List<ChatMessage> =
        dao.latest(limit).reversed().map { it.toDomain() }

    suspend fun addUserMessage(text: String): ChatMessage =
        addMessage(Author.USER, text, kind = null)

    suspend fun addAssistantMessage(text: String, kind: String?): ChatMessage =
        addMessage(Author.ASSISTANT, text, kind)

    /** Contexto compacto para el motor de IA. */
    suspend fun recentTurns(limit: Int = 10): List<ChatTurn> =
        dao.latest(limit).reversed().map { entity ->
            ChatTurn(
                fromUser = entity.author.toAuthor() == Author.USER,
                text = entity.text,
            )
        }

    suspend fun clear() = dao.clear()

    private suspend fun addMessage(author: Author, text: String, kind: String?): ChatMessage {
        val createdAt = now()
        val entity = ChatMessageEntity(
            author = author.name,
            text = text,
            createdAt = createdAt,
            kind = kind,
        )
        val id = dao.insert(entity)
        return ChatMessage(
            id = id,
            author = author,
            text = text,
            createdAt = createdAt,
            kind = kind,
        )
    }

    private fun ChatMessageEntity.toDomain(): ChatMessage =
        ChatMessage(
            id = id,
            author = author.toAuthor(),
            text = text,
            createdAt = createdAt,
            kind = kind,
        )

    /** Un autor desconocido o corrupto no debe romper la lectura del historial. */
    private fun String?.toAuthor(): Author =
        runCatching { Author.valueOf(this.orEmpty().uppercase(Locale.ROOT)) }
            .getOrDefault(Author.ASSISTANT)
}
