# Registro de decisiones técnicas

1. **Sin Gradle Wrapper.** El `gradle-wrapper.jar` es un binario que no se pudo generar sin red ni Gradle. CI instala Gradle 8.13
   con `gradle/actions/setup-gradle` y ejecuta `gradle`. Para Android Studio en una PC futura: `gradle wrapper --gradle-version 8.13`.
2. **Versiones fijadas:** AGP 8.13.2 + Gradle 8.13 + Kotlin 2.0.21 + KSP 2.0.21-1.0.28 + Compose BOM 2024.12.01 +
   Room 2.6.1 + JDK 21. minSdk 29, compileSdk 36. Combinación fijada por el usuario; **no verificada compilando** en el
   sandbox (ver ESTADO y AUTOVERIFICACIÓN).
3. **Room con KSP** (no kapt): es el procesador recomendado y más rápido. `exportSchema = false` para no depender de un directorio de esquemas en Fase 1.
4. **Sin Hilt:** inyección manual con `AppContainer` + `ViewModelProvider.Factory`.
5. **Calculadora propia** (parser descendente recursivo con `BigDecimal`): sin evaluar código ni motores de scripting; límites de longitud (200) y anidamiento (40).
6. **Procesador determinista primero, `AiEngine` después:** las órdenes conocidas nunca pasan por un modelo; solo lo desconocido se ofrece a `AiEngine`
   (en Fase 1 es `CloudAiEngine`, que habla con la nube por HTTP). Cambiar de motor no obliga a reescribir el resto.
7. **Confirmación para acciones destructivas:** borrar el historial por chat exige «sí»; por menú, un diálogo.
8. **Permisos declarados:** INTERNET y ACCESS_NETWORK_STATE (nube), RECORD_AUDIO (voz) y POST_NOTIFICATIONS (servicio).
   `allowBackup=true`, pero la clave del Android Keystore no se respalda: un blob restaurado se descarta y la app pide la
   clave de nuevo. Sin secretos en el repo ni en el APK.
9. **Preferencias** (cómo llamar al usuario) en `SharedPreferences` privadas: no son secretos. No se usa `EncryptedSharedPreferences`.
10. **Tema oscuro único** (estética HUD, menor consumo en pantallas OLED); sin modo claro en Fase 1.
11. **Textos de UI en Kotlin** y no en `strings.xml` (solo español rioplatense en Fase 1). Se externalizarán si se agrega otro idioma.
12. **Entrega vía ZIP + workflow de arranque**, porque GitHub web no descomprime ZIPs (ver README).
13. **Pruebas instrumentadas en CI** con emulador (`android-emulator-runner`); es un job separado para que un fallo del emulador no bloquee el APK.
14. **Router propio en vez de proveedores fijos.** `ProviderRouter` ordena por prioridad guardada, salta
    proveedores/modelos en enfriamiento o marcados como retirados y devuelve proveedor+modelo para el badge.
    No rota cuentas: solo proveedores y modelos del catálogo.
15. **Catálogo editable en JSON.** La base viaja en `assets/providers.json`; el usuario puede importar otro
    JSON por texto o URL https. El parseo es tolerante y valida `id`, `baseUrl https://` y modelos. Nada de
    URLs o IDs inventados: solo se sembraron los verificados en documentación oficial.
16. **Claves cifradas con Android Keystore.** AES-256-GCM con clave no exportable; los blobs van a
    SharedPreferences privadas. Sin dependencias nuevas. Las claves viejas en texto plano se migran una vez
    y se borra la copia plana.
17. **Sin números de cuota inventados.** El router solo guarda enfriamientos por error/429/402 y contadores
    locales de uso. Los límites reales los decide cada proveedor.
18. **Modo privado de nube.** Si está activo, no se envía el historial: solo el prompt actual. No cambia la
    política del proveedor ni evita que reciba ese mensaje.
19. **Pantalla Proveedores dentro de Ajustes**, no una quinta pestaña: mantiene la navegación de cuatro
    pestañas y deja el modelo local separado del cerebro en la nube.
20. **F4 sin nube ni relé.** El emparejamiento LAN usa UDP broadcast en el puerto 47830 y TCP en el
    47831 (o efímero si está ocupado), con un código de 6 dígitos. El secreto se intercambia una vez y
    los mensajes se cifran con AES-256-GCM derivando la clave por SHA-256. No se simula: si la red
    bloquea broadcast o aísla clientes, el usuario debe usar la IP manual.
21. **F5 directo contra Home Assistant.** La app habla con la instancia del usuario por REST
    (`GET /api/states` y `POST /api/services/{domain}/{service}`) con un token de larga duración.
    El token reutiliza `SecureApiKeyStore` con la clave interna `home_assistant`; no viaja a ningún
    servidor de Jarvis. No se controlan cerraduras ni compras desde el agente. Se habilita
    `usesCleartextTraffic` para instalaciones locales por `http://`; HTTPS es preferible.
22. **F6 con protocolo de texto, no `tools` nativo.** No todos los proveedores gratuitos soportan
    function calling; el agente pide herramientas con `[[tool:nombre|{"arg":"valor"}]]`, la app las
    ejecuta de verdad y devuelve la observación. Máximo 4 pasos y timeout del doble del de la nube.
23. **Herramientas acotadas.** El agente puede consultar hora/fecha/batería/dispositivo, calcular,
    guardar o buscar memorias y notas, controlar luces/escenas de Home Assistant y enviar mensajes a
    dispositivos ya emparejados. No hay navegador, compras, llamadas ni control de cerraduras.
24. **Sockets de F4 fuera del hilo principal.** `DeviceLinkManager.start()` se lanza desde
    `AppContainer` en un `CoroutineScope(Dispatchers.IO)` para no abrir red en `Application.onCreate`.
25. **Ajustes con sub-pantallas.** `SettingsPane { ROOT, PROVIDERS, HOME, DEVICES }` conserva la
    pestaña Ajustes y evita sumar pestañas nuevas; las tres pantallas comparten el mismo ViewModel.

