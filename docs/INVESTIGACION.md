# Investigación inicial (acotada)

Hecha con búsqueda web el 25/11/2026. Solo se registran como verificados los datos que aparecieron en las fuentes citadas.
El resto de candidatos queda **pendiente de verificación** y no se adoptó nada en Fase 1.

## Vosk (reconocimiento de voz offline)
- **Enlace:** https://github.com/alphacep/vosk-api — biblioteca Android: `com.alphacephei:vosk-android` (Maven Central).
- **Función real:** STT offline, streaming, modelos pequeños (~50 MB según el README de un fork), incluye español.
- **Licencia:** Apache-2.0 (metadatos del repo y del POM de Maven Central).
- **Mantenimiento:** versión 0.3.75 en Maven Central; último push al repo según un agregador: 2025-05-01 (dato con fecha de sincronización 2025-05-05, puede estar desactualizado); ~525 issues abiertos.
- **Dependencias:** JNA (AAR).
- **Offline:** sí. **Costo:** gratis.
- **Riesgos/pendientes:** medir RAM, latencia y precisión en el Redmi 14C; confirmar tamaño y licencia del modelo de español; revisar issues de seguridad.
- **Capacidad de JARVIS:** entrada de voz offline (Fase 2).
- **Decisión:** **evaluar en Fase 2**, comparando con el reconocimiento integrado de Android (su privacidad y funcionamiento offline aún no se verificaron).

## Home Assistant Companion para Android
- **Enlace:** https://github.com/home-assistant/android (app oficial; proyecto de la Open Home Foundation).
- **Función real:** app para acceder y controlar una instancia de Home Assistant; **requiere un servidor Home Assistant**.
- **Licencia:** Apache-2.0 (listado de F-Droid).
- **Mantenimiento:** activo; versión `2026.11.1-minimal` listada en IzzyOnDroid con actualización del repo el 2026-11-06.
- **Permisos:** muy amplios (ubicación en segundo plano, NFC, etc.); no conviene embeber la app.
- **Decisión:** **evaluar en Fase 5**. JARVIS hablaría con la API de un servidor Home Assistant, no reutilizaría la app. Pendiente verificar requisitos de hardware del servidor (no hay computadora) y autenticación.

## Pendiente de verificar (no adoptado)
Motores locales de LLM para Android (llama.cpp, MediaPipe LLM Inference, etc.), TTS offline (Piper, TTS de Android), wake word (openWakeWord, Porcupine y sus términos),
whisper.cpp, MQTT. Para cada uno hay que registrar licencia, mantenimiento, requisitos y consumo **antes** de decidir.

## Proveedores cloud de IA (Fase 1)
Consulta hecha el 14/12/2026 en documentación oficial. Solo se sembraron las URLs y los IDs que aparecieron
en esas fuentes; los IDs de modelo cambian con el tiempo y la app permite descubrirlos o editarlos.

| Proveedor | Base URL sembrada | Modelo(s) sembrado(s) | Fuente consultada |
|---|---|---|---|
| Google AI Studio | `https://generativelanguage.googleapis.com/v1beta/openai` | `gemini-4-hydrogen`, `gemini-4-neon`, `gemini-4-carbon` | ai.google.dev/gemini-api/docs/models (Gemini 4) |
| Groq | `https://api.groq.com/openai/v1` | `openai/gpt-oss-120b`, `openai/gpt-oss-20b` | console.groq.com/docs/models y /docs/openai |
| Cerebras | `https://api.cerebras.ai/v1` | `qwen-3.8-27b`, `gpt-oss-120b` | inference-docs.cerebras.ai/models/overview y /api-reference/models/list-models |
| OpenRouter | `https://openrouter.ai/api/v1` | `openrouter/free`, `meta-llama/llama-3.2-3b-instruct:free` | openrouter.ai/docs (free router y variantes `:free`) |
| Mistral AI | `https://api.mistral.ai/v1` | `mistral-small-latest` | docs.mistral.ai (quickstart y API reference) |
| NVIDIA NIM | `https://integrate.api.nvidia.com/v1` | `meta/llama-3.1-8b-instruct`, `openai/gpt-oss-120b` | docs.api.nvidia.com/nim/reference/llm-apis |
| Hugging Face Router | `https://router.huggingface.co/v1` | `deepseek-ai/DeepSeek-V4.1-Flash` | huggingface.co/docs/inference-providers (API OpenAI-compatible, quick start LLM) |
| Kimi / Moonshot | `https://api.moonshot.ai/v1` | `kimi-k3.1-pro`, `kimi-k3` | platform.kimi.ai/docs/models y /docs/api/chat |
| Z.AI (GLM) | `https://api.z.ai/api/paas/v4` | `glm-5.4`, `glm-5.3-flash` | docs.z.ai/guides/llm/glm-5.4 y /guides/vlm/glm-5.3-flash |

Notas de honestidad:
- La **política de datos** de todos queda en `UNKNOWN` en el JSON: no se afirma que entrenen o no entrenen
  sin leer los términos vigentes de cada uno. Se puede editar en el JSON importado.
- Hugging Face: la base `https://router.huggingface.co/v1` y el modelo `deepseek-ai/DeepSeek-V4.1-Flash`
  aparecen en la guía oficial de Inference Providers; el router real de HF usa OpenRouter por dentro y
  puede requerir créditos o plan. El modelo sembrado es un ejemplo verificado, no una promesa de gratuidad.
- Groq: los modelos `openai/gpt-oss-*` están en la lista oficial; `llama-3.1-8b-instant` quedó como
  enterprise-only en la documentación de 2026, por eso no se sembró.
- Google: los tres IDs `gemini-4-*` salieron de la página oficial de modelos el 14/12/2026. Aun así,
  pueden cambiar o requerir plan; la app permite editar el JSON y no afirma cuotas.
- No se agregaron proveedores de los grupos B/C sin verificarlos: es preferible un catálogo corto y real
  que uno largo con URLs inventadas.
- No se usan cuotas numéricas de terceros: los límites reales los aplica cada proveedor y el router solo
  recuerda enfriamientos por 429/402/errores.

## Fases 4-6 (14/12/2026)

- **F4, dispositivos en LAN:** no se adoptó MQTT ni un servidor externo. Se implementó un protocolo
  propio sobre sockets: UDP broadcast 47830 para descubrir y TCP 47831 para emparejar/mensajear, con
  código de 6 dígitos, límite de 5 intentos fallidos y AES-256-GCM por dispositivo. Funciona solo en la
  misma red y con la app abierta; no hay relé, nube ni garantía de que el router permita broadcast.
  Pendiente de prueba real entre dos teléfonos/TV.
- **F5, Home Assistant:** se usa la API REST documentada por Home Assistant (estados y servicios) con
  el token de larga duración del perfil del usuario. No se reutiliza la app Companion ni se agrega MQTT.
  El token se cifra localmente; la app no promete compatibilidad con todas las versiones ni integraciones.
- **F6, agente:** se descartó el campo `tools` nativo como requisito porque no todos los proveedores
  gratuitos lo soportan. Se usa un protocolo de texto acotado (`[[tool:...]]`) con máximo 4 pasos.
  Herramientas destructivas o de compra quedan fuera. No hay navegador ni acceso a Internet como
  herramienta: el agente solo usa lo que está implementado en `ToolRegistry`.
- **Voz (F2):** se mantiene el TTS de Android y ElevenLabs opcional ya existente; el STT sigue siendo
  el reconocimiento del sistema. El wake word continúa como scaffold, no escucha en segundo plano.


