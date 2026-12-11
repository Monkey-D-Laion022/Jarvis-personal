import com.jarvis.android.core.ai.AiRouter
import com.jarvis.android.core.ai.AiSource
/**
 * Camino de chat "clásico" (pantalla basada en Room).
 * Usa el mismo [AiRouter] que la pantalla principal, así el origen de cada
 * respuesta también queda guardado en `ChatMessage.kind`.
 */
    private val router: AiRouter,
                val history = repository.listMessages(20)
                val result = router.route(input, history)
                if (result.effect == Effect.CLEAR_HISTORY) {
                    repository.clear()
                    router.resetPending()
                val reply = result.text.trim().ifBlank { "(sin respuesta)" }
                repository.addAssistantMessage(reply, result.kind)
                if (result.source == AiSource.ERROR) {
                    error.value = reply
                }
                router.resetPending()
                router.resetPending()
            container.aiRouter,
