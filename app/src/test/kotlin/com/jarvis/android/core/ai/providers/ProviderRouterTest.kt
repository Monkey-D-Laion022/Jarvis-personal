package com.jarvis.android.core.ai.providers

import com.jarvis.android.core.ai.ChatTurn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderRouterTest {

    private val now = 1_000_000L

    private fun provider(
        id: String,
        models: List<String> = listOf("$id-model-a"),
    ): ProviderDef = ProviderDef(
        id = id,
        displayName = id.uppercase(),
        baseUrl = "https://$id.example/v1",
        supportsModelDiscovery = false,
        models = models.map { ModelDef(it) },
    )

    private fun buildRouter(
        providers: List<ProviderDef>,
        configuredIds: Set<String>,
        api: ChatApi,
        order: List<String> = emptyList(),
    ): Triple<ProviderRouter, ProviderStateStore, InMemoryKeyValueStore> {
        val store = InMemoryKeyValueStore()
        val states = ProviderStateStore(store)
        if (order.isNotEmpty()) states.setProviderOrder(order)
        val catalog = object : ProviderCatalog {
            override fun providers(): List<ProviderDef> = providers
            override fun byId(id: String): ProviderDef? = providers.firstOrNull { it.id == id }
        }
        val keys = object : ProviderKeys {
            override fun apiKeyFor(providerId: String): String =
                if (providerId in configuredIds) "key-$providerId" else ""
        }
        val config = object : RouterConfig {
            override val temperature: Float = 0.7f
            override val maxTokens: Int = 256
            override val cloudSystemPrompt: String = "system"
            override val addressAs: String = ""
            override val privateMode: Boolean = false
        }
        val router = ProviderRouter(
            catalog = catalog,
            keys = keys,
            states = states,
            api = api,
            config = config,
            now = { now },
        )
        return Triple(router, states, store)
    }

    @Test
    fun `respeta el orden guardado y el orden del catalogo`() {
        val p1 = provider("p1")
        val p2 = provider("p2")
        val (router, _, _) = buildRouter(
            providers = listOf(p1, p2),
            configuredIds = setOf("p1", "p2"),
            api = FakeApi(),
            order = listOf("p2"),
        )

        assertEquals(listOf("p2", "p1"), router.orderedProviders().map { it.id })
        assertEquals(listOf("P2", "P1"), router.configuredProviderNames())
    }

    @Test
    fun `sin clave configurada devuelve NotConfigured`() = runBlocking {
        val (router, _, _) = buildRouter(
            providers = listOf(provider("p1")),
            configuredIds = emptySet(),
            api = FakeApi(),
        )

        val outcome = router.generate("hola", emptyList())
        assertTrue(outcome is RouterOutcome.NotConfigured)
    }

    @Test
    fun `usa el primer proveedor y registra el modelo`() = runBlocking {
        val api = FakeApi()
        api.enqueue("p1-model-a", ChatOutcome.Success("respuesta", 10, 20, 123))
        val (router, states, _) = buildRouter(
            providers = listOf(provider("p1"), provider("p2")),
            configuredIds = setOf("p1", "p2"),
            api = api,
        )

        val outcome = router.generate("hola", emptyList())
        assertEquals(
            RouterOutcome.Success("respuesta", "p1", "P1", "p1-model-a"),
            outcome,
        )
        assertEquals(1, states.providerState("p1").successCount)
        assertEquals(10L, states.providerState("p1").promptTokens)
        assertEquals(20L, states.providerState("p1").completionTokens)
        assertEquals(123L, states.modelState("p1", "p1-model-a").lastLatencyMs)
        assertEquals(1, api.calls.size)
    }

    @Test
    fun `429 enfria el proveedor y salta al siguiente`() = runBlocking {
        val api = FakeApi()
        api.enqueue(
            "p1-model-a",
            ChatOutcome.HttpError(429, "rate limit", retryAfterMs = 120_000L),
        )
        api.enqueue("p2-model-b", ChatOutcome.Success("ok", 0, 0, 1))
        val (router, states, _) = buildRouter(
            providers = listOf(provider("p1"), provider("p2", listOf("p2-model-b"))),
            configuredIds = setOf("p1", "p2"),
            api = api,
        )

        val outcome = router.generate("hola", emptyList())
        assertTrue(outcome is RouterOutcome.Success)
        assertEquals("p2-model-b", (outcome as RouterOutcome.Success).modelId)
        assertTrue(states.providerState("p1").cooldownUntil > now)
    }

    @Test
    fun `401 marca clave invalida y no prueba mas modelos`() = runBlocking {
        val api = FakeApi()
        api.enqueue(
            "p1-model-a",
            ChatOutcome.HttpError(401, "unauthorized", retryAfterMs = null),
        )
        api.enqueue("p2-model-b", ChatOutcome.Success("ok", 0, 0, 1))
        val (router, states, _) = buildRouter(
            providers = listOf(
                provider("p1", listOf("p1-model-a", "p1-model-c")),
                provider("p2", listOf("p2-model-b")),
            ),
            configuredIds = setOf("p1", "p2"),
            api = api,
        )

        router.generate("hola", emptyList())
        assertTrue(states.providerState("p1").invalidKey)
        assertEquals(1, api.calls.count { it.provider.id == "p1" })
    }

    @Test
    fun `404 marca el modelo como retirado y prueba el siguiente`() = runBlocking {
        val api = FakeApi()
        api.enqueue(
            "p1-model-a",
            ChatOutcome.HttpError(404, "model not found", retryAfterMs = null),
        )
        api.enqueue("p1-model-c", ChatOutcome.Success("ok", 0, 0, 1))
        val (router, states, _) = buildRouter(
            providers = listOf(provider("p1", listOf("p1-model-a", "p1-model-c"))),
            configuredIds = setOf("p1"),
            api = api,
        )

        val outcome = router.generate("hola", emptyList())
        assertEquals("p1-model-c", (outcome as RouterOutcome.Success).modelId)
        assertTrue(states.modelState("p1", "p1-model-a").dead)
        assertFalse(states.modelState("p1", "p1-model-c").dead)
    }

    @Test
    fun `si todos fallan devuelve AllFailed con el detalle`() = runBlocking {
        val api = FakeApi()
        api.enqueue(
            "p1-model-a",
            ChatOutcome.HttpError(500, "server error", retryAfterMs = null),
        )
        val (router, _, _) = buildRouter(
            providers = listOf(provider("p1")),
            configuredIds = setOf("p1"),
            api = api,
        )

        val outcome = router.generate("hola", emptyList())
        assertTrue(outcome is RouterOutcome.AllFailed)
        val message = (outcome as RouterOutcome.AllFailed).message
        assertTrue(message.contains("Todos los proveedores"))
        assertTrue(message.contains("P1"))
    }

    @Test
    fun `el modo privado no envia historial`() = runBlocking {
        val api = FakeApi()
        api.enqueue("p1-model-a", ChatOutcome.Success("ok", 0, 0, 1))
        val configured = provider("p1")
        val catalog = object : ProviderCatalog {
            override fun providers(): List<ProviderDef> = listOf(configured)
            override fun byId(id: String): ProviderDef? = configured
        }
        val keys = object : ProviderKeys {
            override fun apiKeyFor(providerId: String): String = "key"
        }
        val config = object : RouterConfig {
            override val temperature: Float = 0.7f
            override val maxTokens: Int = 256
            override val cloudSystemPrompt: String = "system"
            override val addressAs: String = ""
            override val privateMode: Boolean = true
        }
        val router = ProviderRouter(
            catalog = catalog,
            keys = keys,
            states = ProviderStateStore(InMemoryKeyValueStore()),
            api = api,
            config = config,
            now = { now },
        )

        router.generate(
            prompt = "actual",
            history = listOf(ChatTurn(true, "viejo")),
        )

        val sent = api.calls.single().messages
        assertEquals(2, sent.size)
        assertEquals("system", sent[0].content)
        assertEquals("actual", sent[1].content)
    }

    private class FakeApi : ChatApi {
        val calls = mutableListOf<ChatCall>()
        private val outcomes = mutableMapOf<String, ArrayDeque<ChatOutcome>>()

        fun enqueue(modelId: String, outcome: ChatOutcome) {
            outcomes.getOrPut(modelId) { ArrayDeque() }.addLast(outcome)
        }

        override suspend fun chat(call: ChatCall): ChatOutcome {
            calls += call
            val queue = outcomes[call.modelId]
            return if (queue.isNullOrEmpty()) {
                ChatOutcome.NetworkError("sin respuesta preparada para ${call.modelId}")
            } else {
                queue.removeFirst()
            }
        }

        override suspend fun listModels(
            provider: ProviderDef,
            apiKey: String,
        ): ModelsOutcome = ModelsOutcome.Failure("no usado")
    }
}
