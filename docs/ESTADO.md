# Estado del proyecto — Fases 1 a 6 (nube, voz, LAN, Home Assistant y agente)

Fecha de esta versión: 14/12/2026. Entorno donde se generó: sandbox sin Android SDK, sin Gradle,
sin compilador Kotlin y sin red para compilar. **Nada de lo que sigue fue compilado ni ejecutado
en este entorno.** La verificación real la hace el workflow "2 - Build APK".

| Elemento | Estado |
|---|---|
| Router de proveedores/modelos (`ProviderRouter`) | Implementado, **no compilado** |
| Catálogo `assets/providers.json` + copia editable | Implementado, **no compilado** |
| Importación de catálogo por JSON pegado o URL https | Implementada, **no compilada** |
| Claves API cifradas con Android Keystore (AES-GCM) | Implementado, **no compilado** |
| Migración de claves viejas en texto plano | Implementada, **no compilada** |
| Pantalla Proveedores dentro de Ajustes | Implementada, **no compilada** |
| Autodescubrimiento de modelos (`GET /models`) | Implementado para proveedores que lo declaran |
| Enfriamiento, clave inválida, modelo retirado, contadores | Implementado, **no compilado** |
| Badge `AI_CLOUD:<proveedor>|<modelo>` | Implementado, **no compilado** |
| Voz nativa de Android + ElevenLabs opcional | Ya existía; se mantiene |
| Emparejamiento LAN (`DeviceLinkManager`) | Implementado, **no compilado ni probado en red real** |
| Descubrimiento UDP + TCP con código de 6 dígitos | Implementado, **no compilado** |
| Mensajes LAN cifrados AES-256-GCM + notificación | Implementado, **no compilado** |
| Cliente REST de Home Assistant (`GET /api/states`, `POST /api/services/...`) | Implementado, **no compilado** |
| Token de Home Assistant cifrado con Android Keystore | Implementado, **no compilado** |
| Pantalla Hogar inteligente dentro de Ajustes | Implementada, **no compilada** |
| Pantalla Dispositivos y TV dentro de Ajustes | Implementada, **no compilada** |
| Modo Agente con herramientas reales (`AgentLoop`) | Implementado, **no compilado** |
| Herramientas: hora, fecha, batería, calculadora, memorias, notas, Home Assistant, dispositivos | Implementadas, **no compiladas** |
| Pruebas `ProviderRouterTest` | Escritas, **no ejecutadas** (JUnit local, sin Android) |
| Pruebas previas (`CalculatorTest`, `CommandProcessorTest`) | Escritas, **no ejecutadas** |
| `assembleDebug` / APK | **Pendiente**: se produce en GitHub Actions |
| Modelo local / pestaña Modelos | Sin cambios; el motor llama.cpp/GGUF sigue desactivado |

La primera compilación real puede fallar por detalles que no se pueden detectar sin compilar
(un import, una API). Si pasa, el log de Actions indica la línea exacta y se corrige solo eso.
F4 y F5 no se pueden validar de punta a punta sin dos dispositivos en la misma red y un Home
Assistant real; esta entrega deja los clientes y la configuración, pero no simula esas pruebas.
