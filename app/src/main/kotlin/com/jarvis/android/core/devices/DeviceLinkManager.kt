package com.jarvis.android.core.devices

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.android.MainActivity
import com.jarvis.android.core.voice.VoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Conexión real entre dispositivos en la misma red local.
 *
 * - Descubrimiento por UDP broadcast en el puerto 47830.
 * - Emparejamiento por TCP con un código de 6 dígitos.
 * - Después del emparejamiento, los mensajes viajan cifrados con AES-256-GCM.
 * - El servidor TCP escucha en el puerto 47831 (o uno efímero si está ocupado).
 *
 * Esto no es Internet: no hay relé, nube ni servidor externo. Los dos equipos
 * tienen que estar en la misma red y la app abierta. No se simula nada.
 */
class DeviceLinkManager(
    context: Context,
    private val store: DeviceLinkStore,
    private val voice: VoiceController,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val gson = Gson()
    private val discovered = ConcurrentHashMap<String, DiscoveredDevice>()

    @Volatile
    private var running = false

    @Volatile
    private var pairingCode: String? = null

    @Volatile
    private var serverPort: Int = DeviceLinkStore.DEFAULT_PORT

    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null

    val localId: String get() = store.localId

    var localName: String
        get() = store.localName
        set(value) { store.localName = value }

    @Synchronized
    fun start() {
        if (running) return
        val server = tryBind(DeviceLinkStore.DEFAULT_PORT)
            ?: tryBind(0)
            ?: return
        running = true
        serverSocket = server
        serverPort = server.localPort
        ensureNotificationChannel()
        scope.launch { acceptLoop(server) }
        startUdpListener()
    }

    @Synchronized
    fun stop() {
        running = false
        pairingCode = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { udpSocket?.close() }
        udpSocket = null
    }

    fun beginPairing(): String? {
        start()
        if (!running) return null
        val code = Random.nextInt(100_000, 1_000_000).toString()
        pairingCode = code
        return code
    }

    fun endPairing() {
        pairingCode = null
    }

    fun currentPairingCode(): String? = pairingCode

    fun pairedDevices(): List<PairedDevice> = store.pairedDevices()

    fun discoveredDevices(): List<DiscoveredDevice> {
        val cutoff = System.currentTimeMillis() - DISCOVERY_TTL_MS
        return discovered.values
            .filter { it.id != store.localId && it.lastSeenAt >= cutoff }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.host }))
    }

    suspend fun discover(timeoutMs: Long = 2_500L): List<DiscoveredDevice> =
        withContext(Dispatchers.IO) {
            start()
            sendDiscoveryBroadcast()
            delay(timeoutMs.coerceIn(300L, 8_000L))
            discoveredDevices()
        }

    suspend fun pair(device: DiscoveredDevice, code: String): DevicePairResult =
        withContext(Dispatchers.IO) {
            val cleanCode = code.trim()
            if (cleanCode.length != 6 || cleanCode.any { !it.isDigit() }) {
                return@withContext DevicePairResult.Failure("El código debe tener 6 dígitos.")
            }
            if (device.id == store.localId) {
                return@withContext DevicePairResult.Failure("No podés emparejar este mismo dispositivo.")
            }
            start()
            if (!running) {
                return@withContext DevicePairResult.Failure(
                    "No pude abrir el puerto de emparejamiento en este dispositivo.",
                )
            }

            val request = JsonObject().apply {
                addProperty("type", "pair")
                addProperty("id", store.localId)
                addProperty("name", store.localName)
                addProperty("port", serverPort)
                addProperty("code", cleanCode)
            }

            runCatching {
                Socket().use { socket ->
                    socket.connect(
                        InetSocketAddress(device.host, device.port),
                        CONNECT_TIMEOUT_MS,
                    )
                    socket.soTimeout = READ_TIMEOUT_MS
                    val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
                    val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                    writer.write(gson.toJson(request))
                    writer.newLine()
                    writer.flush()

                    val rawLine = reader.readLine() ?: return@use PairReply(
                        false,
                        "El otro dispositivo cerró la conexión.",
                        null,
                        null,
                        null,
                    )
                    val line = rawLine.take(MAX_LINE_CHARS)
                    val response = runCatching { JsonParser.parseString(line).asJsonObject }
                        .getOrNull()
                        ?: return@use PairReply(false, "Respuesta inválida del otro dispositivo.", null, null, null)

                    val ok = response.boolean("ok", false)
                    val message = response.string("message").ifBlank {
                        if (ok) "Emparejado." else "El otro dispositivo rechazó el emparejamiento."
                    }
                    if (!ok) return@use PairReply(false, message, null, null, null)

                    val secret = response.string("secret")
                    if (secret.isBlank()) {
                        return@use PairReply(false, "El otro dispositivo no envió el secreto.", null, null, null)
                    }
                    val other = runCatching { response.getAsJsonObject("device") }.getOrNull()
                    PairReply(
                        ok = true,
                        message = message,
                        secret = secret,
                        otherId = other?.string("id")?.ifBlank { device.id },
                        otherName = other?.string("name")?.ifBlank { device.name },
                    )
                }
            }.fold(
                onSuccess = { reply ->
                    if (!reply.ok) return@withContext DevicePairResult.Failure(reply.message)
                    val otherId = reply.otherId.orEmpty()
                    if (otherId.isBlank()) {
                        return@withContext DevicePairResult.Failure("El otro dispositivo no envió su ID.")
                    }
                    if (!store.setSecret(otherId, reply.secret.orEmpty())) {
                        return@withContext DevicePairResult.Failure(
                            "No pude guardar el secreto cifrado en este dispositivo.",
                        )
                    }
                    val now = System.currentTimeMillis()
                    val paired = PairedDevice(
                        id = otherId,
                        name = reply.otherName.orEmpty().ifBlank { device.name },
                        host = device.host,
                        port = device.port,
                        pairedAt = now,
                        lastSeenAt = now,
                    )
                    store.upsert(paired)
                    DevicePairResult.Success(paired)
                },
                onFailure = { error ->
                    DevicePairResult.Failure(
                        "No pude emparejar: ${error.message ?: error::class.java.simpleName}",
                    )
                },
            )
        }

    suspend fun pairManual(host: String, port: Int, code: String): DevicePairResult {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) return DevicePairResult.Failure("Falta la IP o el host.")
        return pair(
            DiscoveredDevice(
                id = "manual-$cleanHost-$port",
                name = cleanHost,
                host = cleanHost,
                port = port.coerceIn(1, 65_535),
                pairing = true,
                lastSeenAt = System.currentTimeMillis(),
            ),
            code,
        )
    }

    suspend fun send(
        deviceId: String,
        text: String,
        kind: String = "notify",
    ): DeviceSendResult = withContext(Dispatchers.IO) {
        val cleanText = text.trim().take(MAX_TEXT_CHARS)
        if (cleanText.isBlank()) return@withContext DeviceSendResult.Failure("El mensaje está vacío.")
        val device = store.pairedDevices().firstOrNull { it.id == deviceId }
            ?: return@withContext DeviceSendResult.Failure("Ese dispositivo ya no está emparejado.")
        val secret = store.secretFor(deviceId)
            ?: return@withContext DeviceSendResult.Failure(
                "Falta el secreto de ese dispositivo. Volvé a emparejarlo.",
            )

        val plain = JsonObject().apply {
            addProperty("kind", kind)
            addProperty("text", cleanText)
            addProperty("at", System.currentTimeMillis())
        }.toString()
        val request = JsonObject().apply {
            addProperty("type", "msg")
            addProperty("from", store.localId)
            addProperty("name", store.localName)
            addProperty("payload", DeviceCrypto.encrypt(secret, plain))
        }

        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(device.host, device.port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = READ_TIMEOUT_MS
                val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
                val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                writer.write(gson.toJson(request))
                writer.newLine()
                writer.flush()

                val rawLine = reader.readLine() ?: return@use true
                val response = runCatching {
                    JsonParser.parseString(rawLine.take(MAX_LINE_CHARS)).asJsonObject
                }.getOrNull()
                response == null || response.boolean("ok", true)
            }
        }.fold(
            onSuccess = { ok ->
                if (!ok) {
                    DeviceSendResult.Failure("El otro dispositivo rechazó el mensaje.")
                } else {
                    store.touch(deviceId)
                    DeviceSendResult.Success("Mensaje enviado a ${device.name}.")
                }
            },
            onFailure = { error ->
                DeviceSendResult.Failure(
                    "No pude enviar: ${error.message ?: error::class.java.simpleName}",
                )
            },
        )
    }

    fun removeDevice(id: String) {
        store.remove(id)
        discovered.remove(id)
    }

    private fun tryBind(port: Int): ServerSocket? {
        val socket = ServerSocket()
        return try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port))
            socket
        } catch (t: Throwable) {
            runCatching { socket.close() }
            null
        }
    }

    private fun startUdpListener() {
        val socket = runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(DISCOVERY_PORT))
            }
        }.getOrNull() ?: return
        udpSocket = socket
        scope.launch { udpLoop(socket) }
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running) {
            val socket = try {
                server.accept()
            } catch (t: Throwable) {
                if (!running) break
                continue
            }
            scope.launch { handleSocket(socket) }
        }
    }

    private fun handleSocket(socket: Socket) {
        socket.use {
            it.soTimeout = READ_TIMEOUT_MS
            val reader = it.getInputStream().bufferedReader(Charsets.UTF_8)
            val writer = it.getOutputStream().bufferedWriter(Charsets.UTF_8)
            val rawLine = reader.readLine() ?: return@use
            if (rawLine.length > MAX_LINE_CHARS) return@use
            val request = runCatching { JsonParser.parseString(rawLine).asJsonObject }
                .getOrNull() ?: return@use

            val response = when (request.string("type")) {
                "pair" -> handlePair(request, it.inetAddress.hostAddress.orEmpty())
                "msg" -> handleMessage(request)
                "ping" -> JsonObject().apply {
                    addProperty("type", "ack")
                    addProperty("ok", true)
                }
                else -> ack(false, "Tipo desconocido.")
            }
            writer.write(gson.toJson(response))
            writer.newLine()
            writer.flush()
        }
    }

    @Synchronized
    private fun handlePair(request: JsonObject, remoteHost: String): JsonObject {
        val expected = pairingCode
        if (expected == null) {
            return pairedResponse(false, "El emparejamiento está cerrado en este dispositivo.", null)
        }
        val received = request.string("code").trim()
        if (received != expected) {
            pairFailures += 1
            if (pairFailures >= MAX_PAIR_FAILURES) {
                pairingCode = null
                pairFailures = 0
                return pairedResponse(false, "Demasiados intentos. Generá un código nuevo.", null)
            }
            return pairedResponse(false, "Código incorrecto.", null)
        }
        pairFailures = 0

        val otherId = request.string("id").trim()
        if (otherId.isBlank() || otherId == store.localId) {
            return pairedResponse(false, "Identificador de dispositivo inválido.", null)
        }
        val otherName = request.string("name").ifBlank { "Dispositivo" }
        val otherPort = request.int("port", DeviceLinkStore.DEFAULT_PORT).coerceIn(1, 65_535)
        val secret = DeviceCrypto.randomSecret()
        if (!store.setSecret(otherId, secret)) {
            return pairedResponse(false, "No pude guardar el secreto cifrado.", null)
        }
        val now = System.currentTimeMillis()
        store.upsert(
            PairedDevice(
                id = otherId,
                name = otherName,
                host = remoteHost.ifBlank { "0.0.0.0" },
                port = otherPort,
                pairedAt = now,
                lastSeenAt = now,
            ),
        )
        return pairedResponse(true, "Emparejado.", secret)
    }

    private fun pairedResponse(ok: Boolean, message: String, secret: String?): JsonObject {
        val device = JsonObject().apply {
            addProperty("id", store.localId)
            addProperty("name", store.localName)
            addProperty("port", serverPort)
        }
        return JsonObject().apply {
            addProperty("type", "paired")
            addProperty("ok", ok)
            addProperty("message", message)
            secret?.let { addProperty("secret", it) }
            add("device", device)
        }
    }

    private fun handleMessage(request: JsonObject): JsonObject {
        val from = request.string("from").trim()
        if (from.isBlank()) return ack(false, "Falta el dispositivo de origen.")
        val secret = store.secretFor(from)
            ?: return ack(false, "Ese dispositivo no está emparejado.")
        val plain = DeviceCrypto.decrypt(secret, request.string("payload"))
            ?: return ack(false, "No pude descifrar el mensaje.")
        val payload = runCatching { JsonParser.parseString(plain).asJsonObject }.getOrNull()
            ?: return ack(false, "Mensaje inválido.")
        val text = payload.string("text").take(MAX_TEXT_CHARS)
        if (text.isBlank()) return ack(false, "Mensaje vacío.")
        val kind = payload.string("kind").ifBlank { "notify" }
        val deviceName = store.pairedDevices().firstOrNull { it.id == from }?.name ?: "Dispositivo"
        store.touch(from)

        mainHandler.post {
            when (kind) {
                "say" -> {
                    voice.speak(text)
                    notifyIncoming(deviceName, text)
                }
                "chat" -> {
                    voice.speak(text)
                    notifyIncoming(deviceName, text)
                }
                else -> notifyIncoming(deviceName, text)
            }
        }
        return ack(true, "Recibido.")
    }

    private fun ack(ok: Boolean, message: String): JsonObject = JsonObject().apply {
        addProperty("type", "ack")
        addProperty("ok", ok)
        addProperty("message", message)
    }

    private fun sendDiscoveryBroadcast() {
        if (!running) return
        val bytes = buildDiscovery("discover").toByteArray(Charsets.UTF_8)
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                broadcastAddresses().forEach { address ->
                    socket.send(DatagramPacket(bytes, bytes.size, address, DISCOVERY_PORT))
                }
            }
        }
    }

    private fun buildDiscovery(type: String): String = JsonObject().apply {
        addProperty("type", type)
        addProperty("id", store.localId)
        addProperty("name", store.localName)
        addProperty("port", serverPort)
        addProperty("pairing", pairingCode != null)
    }.toString()

    private fun udpLoop(socket: DatagramSocket) {
        val buffer = ByteArray(MAX_DATAGRAM_BYTES)
        while (running) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (t: Throwable) {
                if (!running) break
                continue
            }
            val raw = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
            if (raw.length > MAX_LINE_CHARS) continue
            val obj = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: continue
            val type = obj.string("type")
            if (type != "discover" && type != "announce") continue
            val id = obj.string("id").trim()
            if (id.isBlank() || id == store.localId) continue
            val host = packet.address?.hostAddress.orEmpty()
            if (host.isBlank()) continue
            val port = obj.int("port", DeviceLinkStore.DEFAULT_PORT).coerceIn(1, 65_535)
            discovered[id] = DiscoveredDevice(
                id = id,
                name = obj.string("name").ifBlank { id },
                host = host,
                port = port,
                pairing = obj.boolean("pairing", false),
                lastSeenAt = System.currentTimeMillis(),
            )
            if (type == "discover") {
                val reply = buildDiscovery("announce").toByteArray(Charsets.UTF_8)
                runCatching {
                    socket.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                }
            }
        }
    }

    private fun broadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        runCatching { result += InetAddress.getByName("255.255.255.255") }
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val network = interfaces.nextElement()
                if (!network.isUp || network.isLoopback) continue
                network.interfaceAddresses.forEach { item ->
                    item.broadcast?.let { result += it }
                }
            }
        }
        return result.toList()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Mensajes de dispositivos",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Mensajes que llegan desde otros dispositivos emparejados en la red local."
        }
        manager.createNotificationChannel(channel)
    }

    private fun notifyIncoming(deviceName: String, text: String) {
        ensureNotificationChannel()
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Jarvis · $deviceName")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            NotificationManagerCompat.from(appContext)
                .notify((System.currentTimeMillis() and 0xFFFFFF).toInt(), notification)
        }
    }

    private fun JsonObject.string(name: String): String = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    }.getOrDefault("")

    private fun JsonObject.int(name: String, default: Int): Int = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asInt ?: default
    }.getOrDefault(default)

    private fun JsonObject.boolean(name: String, default: Boolean): Boolean = runCatching {
        get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: default
    }.getOrDefault(default)

    private data class PairReply(
        val ok: Boolean,
        val message: String,
        val secret: String?,
        val otherId: String?,
        val otherName: String?,
    )

    companion object {
        const val DISCOVERY_PORT = 47_830

        private const val CHANNEL_ID = "jarvis_devices"
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val MAX_LINE_CHARS = 64 * 1024
        private const val MAX_DATAGRAM_BYTES = 4 * 1024
        private const val MAX_TEXT_CHARS = 1_500
        private const val DISCOVERY_TTL_MS = 30_000L
        private const val MAX_PAIR_FAILURES = 5
    }

    private var pairFailures: Int = 0
}
