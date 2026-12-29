package com.sealion.retrohub.data.server

import android.util.Base64
import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class RemoteGamepadClient(
    val clientId: Int,
    val name: String,
    val playerPort: Int, // 0 = 1P, 1 = 2P, 2 = 3P, 3 = 4P
    val hasBluetoothPad: Boolean = false,
)

data class WifiGamepadServerState(
    val isRunning: Boolean = false,
    val port: Int = 0,
    val urls: List<String> = emptyList(),
    val connectedClients: List<RemoteGamepadClient> = emptyList(),
    val error: String? = null,
)

interface RemoteGamepadInputListener {
    fun onRemoteKeyEvent(port: Int, keyCode: Int, action: Int)
    fun onRemoteMotionEvent(port: Int, source: Int, x: Float, y: Float)
}

/**
 * Zero-dependency local HTTP + RFC 6455 WebSocket server that turns any smartphone browser
 * into an ultra-low-latency wireless controller AND Bluetooth/USB gamepad bridge for BYD Sealion 7.
 *
 * Singleton so phone connections remain alive across launcher <-> gameplay transitions.
 */
object WifiGamepadServer {

    private const val WS_MAGIC_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    private const val MAX_PLAYERS = 4
    const val DISCOVERY_UDP_PORT = 8099
    const val DISCOVERY_PROBE_UDP_PORT = 8098
    const val DISCOVERY_PROBE_MESSAGE = "SEALION_DISCOVER_PROBE"
    const val DISCOVERY_PREFIX = "SEALION_RETRO_HUB:"
    const val DEFAULT_PORT = 8090
    const val MAX_PORT = 8099

    private const val WS_IDLE_TIMEOUT_MS = 20_000
    private const val UDP_WATCHDOG_INTERVAL_MS = 500L
    private const val UDP_SILENCE_TIMEOUT_NANOS = 1_500_000_000L

    const val MOTION_SOURCE_DPAD = 0
    const val MOTION_SOURCE_ANALOG_LEFT = 1
    const val MOTION_SOURCE_ANALOG_RIGHT = 2

    private val _state = MutableStateFlow(WifiGamepadServerState())
    val state: StateFlow<WifiGamepadServerState> = _state.asStateFlow()

    @Volatile
    var inputListener: RemoteGamepadInputListener? = null

    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null
    private var beaconJob: Job? = null

    private val clientIdCounter = AtomicInteger(1)
    private val clients = ConcurrentHashMap<Int, RemoteGamepadClient>()
    private val clientSockets = ConcurrentHashMap<Int, Socket>()

    /** Per-client input state shared by the WebSocket path and the low-latency UDP path. */
    private class ClientInput(val state: RemoteInputState, val token: Int) {
        @Volatile
        var udpActive: Boolean = false

        @Volatile
        var lastUdpAtNanos: Long = 0L
    }

    private val clientInputs = ConcurrentHashMap<Int, ClientInput>()
    private val tokenRandom = SecureRandom()
    private var udpInputSocket: DatagramSocket? = null

    @Synchronized
    fun start(): Result<WifiGamepadServerState> {
        val existing = serverSocket
        if (existing != null && !existing.isClosed && _state.value.isRunning) {
            // Refresh local IP list in case hotspot/Wi-Fi changed
            val urls = buildUrls(existing.localPort)
            _state.update { it.copy(urls = urls, error = null) }
            return Result.success(_state.value)
        }

        stop()
        val socket = bindAvailablePort()
            ?: run {
                val err = "무선 패드 서버 포트를 열 수 없습니다."
                _state.update { it.copy(isRunning = false, error = err) }
                return Result.failure(IllegalStateException(err))
            }

        serverSocket = socket
        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = serverScope

        val port = socket.localPort
        val urls = buildUrls(port)
        _state.value = WifiGamepadServerState(
            isRunning = true,
            port = port,
            urls = urls,
            connectedClients = emptyList(),
            error = null,
        )

        acceptJob = serverScope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    handleConnection(client)
                }
            }
        }

        startUdpInput(serverScope, port)

        beaconJob = serverScope.launch {
            val payload = "$DISCOVERY_PREFIX$port".toByteArray(StandardCharsets.UTF_8)
            val udpSocket = runCatching {
                DatagramSocket().apply { broadcast = true }
            }.getOrNull()
            try {
                while (isActive && !socket.isClosed && udpSocket != null) {
                    // Send to every active Wi-Fi/Hotspot interface's directed broadcast address
                    // (e.g. 192.168.43.255, 192.168.215.255) PLUS 255.255.255.255 fallback.
                    // Sending only to 255.255.255.255 often routes out cellular (rmnet) on BYD cars.
                    val targets = findBroadcastAddresses()
                    for (targetAddr in targets) {
                        runCatching {
                            val packet = DatagramPacket(payload, payload.size, targetAddr, DISCOVERY_UDP_PORT)
                            udpSocket.send(packet)
                        }
                    }
                    kotlinx.coroutines.delay(1200)
                }
            } finally {
                runCatching { udpSocket?.close() }
            }
        }

        // Also listen for direct UDP discovery probes from phones (works even when
        // client->host broadcast is restricted on some Android hotspots).
        serverScope.launch {
            val probeSocket = runCatching {
                DatagramSocket(DISCOVERY_PROBE_UDP_PORT).apply { reuseAddress = true }
            }.getOrNull() ?: return@launch
            val replyPayload = "$DISCOVERY_PREFIX$port".toByteArray(StandardCharsets.UTF_8)
            val buf = ByteArray(128)
            try {
                while (isActive && !socket.isClosed) {
                    val packet = DatagramPacket(buf, buf.size)
                    runCatching { probeSocket.receive(packet) }.onFailure { break }
                    val msg = String(packet.data, 0, packet.length, StandardCharsets.UTF_8).trim()
                    if (msg == DISCOVERY_PROBE_MESSAGE) {
                        runCatching {
                            val reply = DatagramPacket(
                                replyPayload,
                                replyPayload.size,
                                packet.address,
                                packet.port,
                            )
                            probeSocket.send(reply)
                        }
                    }
                }
            } finally {
                runCatching { probeSocket.close() }
            }
        }

        return Result.success(_state.value)
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        beaconJob?.cancel()
        beaconJob = null
        scope?.cancel()
        scope = null
        runCatching { udpInputSocket?.close() }
        udpInputSocket = null
        clientSockets.values.forEach { runCatching { it.close() } }
        clientSockets.clear()
        clientInputs.values.forEach { it.state.releaseAll() }
        clientInputs.clear()
        clients.clear()
        _state.value = WifiGamepadServerState()
    }

    /**
     * Low-latency input channel: the phone app sends full-state snapshots to the UDP port with
     * the same number as the TCP server port. Optional — when the bind fails, clients simply
     * keep using the WebSocket.
     */
    private fun startUdpInput(serverScope: CoroutineScope, port: Int) {
        val udp = runCatching { DatagramSocket(port) }.getOrNull() ?: return
        udpInputSocket = udp

        serverScope.launch {
            val buffer = ByteArray(256)
            val packet = DatagramPacket(buffer, buffer.size)
            while (isActive && !udp.isClosed) {
                packet.length = buffer.size
                if (runCatching { udp.receive(packet) }.isFailure) {
                    if (udp.isClosed) break else continue
                }
                val snapshot = GamepadUdpProtocol.decodeSnapshot(buffer, packet.length) ?: continue
                val input = clientInputs[snapshot.clientId] ?: continue
                if (input.token != snapshot.token) continue

                input.lastUdpAtNanos = System.nanoTime()
                input.udpActive = true
                input.state.applySnapshot(snapshot)

                val ack = GamepadUdpProtocol.encodeAck(snapshot.seq)
                runCatching { udp.send(DatagramPacket(ack, ack.size, packet.address, packet.port)) }
            }
        }

        // Watchdog: a phone that was streaming over UDP and went silent has lost its link.
        serverScope.launch {
            while (isActive && !udp.isClosed) {
                delay(UDP_WATCHDOG_INTERVAL_MS)
                val now = System.nanoTime()
                clientInputs.values.forEach { input ->
                    if (input.udpActive && now - input.lastUdpAtNanos > UDP_SILENCE_TIMEOUT_NANOS) {
                        input.udpActive = false
                        input.state.releaseAll()
                    }
                }
            }
        }
    }

    private fun bindAvailablePort(): ServerSocket? {
        for (port in DEFAULT_PORT..MAX_PORT) {
            val socket = runCatching {
                ServerSocket(port).apply { reuseAddress = true }
            }.getOrNull()
            if (socket != null) return socket
        }
        return runCatching { ServerSocket(0) }.getOrNull()
    }

    private fun handleConnection(socket: Socket) {
        var registeredClientId: Int? = null
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 30_000
            val input = BufferedInputStream(socket.getInputStream(), 16 * 1024)
            val output = socket.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore("?")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] =
                        line.substring(idx + 1).trim()
                }
            }

            val upgrade = headers["upgrade"]?.lowercase()
            if (method == "GET" && path == "/ws" && upgrade == "websocket") {
                val wsKey = headers["sec-websocket-key"]
                if (wsKey.isNullOrBlank()) {
                    writeHttpResponse(output, 400, "Bad Request", "text/plain", "Missing WebSocket key".toByteArray())
                    return
                }
                performWebSocketHandshake(output, wsKey)
                // Controllers ping every 2.5s; a silent socket means the phone dropped off Wi-Fi.
                socket.soTimeout = WS_IDLE_TIMEOUT_MS

                val clientId = clientIdCounter.getAndIncrement()
                registeredClientId = clientId
                val assignedPort = pickFreePort()
                val initialClient = RemoteGamepadClient(
                    clientId = clientId,
                    name = "스마트폰 ${assignedPort + 1}P",
                    playerPort = assignedPort,
                    hasBluetoothPad = false,
                )
                clients[clientId] = initialClient
                clientSockets[clientId] = socket
                val token = tokenRandom.nextInt()
                clientInputs[clientId] = ClientInput(
                    state = RemoteInputState(
                        emitKey = { port, keyCode, action ->
                            inputListener?.onRemoteKeyEvent(port, keyCode, action)
                        },
                        emitMotion = { port, source, x, y ->
                            inputListener?.onRemoteMotionEvent(port, source, x, y)
                        },
                    ),
                    token = token,
                )
                publishClients()

                // Notify client of its auto-assigned port
                sendWsTextFrame(output, "A:$assignedPort")
                // Offer the UDP fast path (ignored by browsers and older phone app versions)
                if (udpInputSocket != null) {
                    sendWsTextFrame(output, "U:$clientId:$token")
                }

                runWebSocketLoop(clientId, input, output)
            } else if (method == "GET" && path == "/ping") {
                writeHttpResponse(
                    output = output,
                    statusCode = 200,
                    statusText = "OK",
                    contentType = "text/plain; charset=utf-8",
                    body = "SEALION_RETRO_HUB".toByteArray(StandardCharsets.UTF_8),
                )
            } else if (method == "GET" && (path == "/" || path == "/index.html")) {
                writeHttpResponse(
                    output = output,
                    statusCode = 200,
                    statusText = "OK",
                    contentType = "text/html; charset=utf-8",
                    body = CONTROLLER_WEB_HTML.toByteArray(StandardCharsets.UTF_8),
                )
            } else {
                writeHttpResponse(output, 404, "Not Found", "text/plain; charset=utf-8", "Not Found".toByteArray())
            }
        } catch (_: Exception) {
            // Client disconnected or network reset
        } finally {
            if (registeredClientId != null) {
                // Never leave a button held down after the phone disconnects
                clientInputs.remove(registeredClientId)?.state?.releaseAll()
                clients.remove(registeredClientId)
                clientSockets.remove(registeredClientId)
                publishClients()
            }
            runCatching { socket.close() }
        }
    }

    private fun performWebSocketHandshake(output: OutputStream, key: String) {
        val sha1 = MessageDigest.getInstance("SHA-1")
            .digest((key + WS_MAGIC_GUID).toByteArray(StandardCharsets.US_ASCII))
        val accept = Base64.encodeToString(sha1, Base64.NO_WRAP)
        val response = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: $accept\r\n")
            append("\r\n")
        }
        output.write(response.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }

    private fun runWebSocketLoop(clientId: Int, input: InputStream, output: OutputStream) {
        while (true) {
            val b0 = input.read()
            if (b0 == -1) break
            val b1 = input.read()
            if (b1 == -1) break

            val opcode = b0 and 0x0F
            val isMasked = (b1 and 0x80) != 0
            var payloadLen = (b1 and 0x7F).toLong()

            if (payloadLen == 126L) {
                val hi = input.read()
                val lo = input.read()
                if (hi == -1 || lo == -1) break
                payloadLen = ((hi shl 8) or lo).toLong()
            } else if (payloadLen == 127L) {
                var len = 0L
                for (i in 0 until 8) {
                    val v = input.read()
                    if (v == -1) return
                    len = (len shl 8) or (v.toLong() and 0xFF)
                }
                payloadLen = len
            }

            if (payloadLen > 65_536) break // Sanity cap

            val maskKey = if (isMasked) {
                ByteArray(4).also { readFully(input, it) }
            } else {
                null
            }

            val payload = ByteArray(payloadLen.toInt())
            if (payload.isNotEmpty()) {
                readFully(input, payload)
                if (maskKey != null) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
                    }
                }
            }

            when (opcode) {
                0x8 -> { // Close
                    runCatching { sendWsFrame(output, 0x8, ByteArray(0)) }
                    break
                }
                0x9 -> { // Ping -> Pong
                    runCatching { sendWsFrame(output, 0xA, payload) }
                }
                0x1 -> { // Text frame
                    val message = String(payload, StandardCharsets.UTF_8)
                    handleProtocolMessage(clientId, message, output)
                }
            }
        }
    }

    private fun handleProtocolMessage(clientId: Int, raw: String, output: OutputStream) {
        if (raw == "P") {
            runCatching { sendWsTextFrame(output, "Q") }
            return
        }

        val parts = raw.split(":")
        when (parts.firstOrNull()) {
            // H:<port>:<btFlag>:<name>
            "H" -> {
                val requestedPort = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, MAX_PLAYERS - 1)
                    ?: clients[clientId]?.playerPort
                    ?: 0
                val hasBt = parts.getOrNull(2) == "1"
                val name = parts.drop(3).joinToString(":").trim().ifBlank {
                    if (hasBt) "블루투스 패드 (${requestedPort + 1}P)" else "스마트폰 패드 (${requestedPort + 1}P)"
                }
                clients[clientId] = RemoteGamepadClient(
                    clientId = clientId,
                    name = name.take(36),
                    playerPort = requestedPort,
                    hasBluetoothPad = hasBt,
                )
                publishClients()
                runCatching { sendWsTextFrame(output, "A:$requestedPort") }
            }

            // K:<port>:<keyCode>:<action>  (action: 0=DOWN, 1=UP)
            "K" -> {
                val port = (parts.getOrNull(1)?.toIntOrNull() ?: clients[clientId]?.playerPort ?: 0)
                    .coerceIn(0, MAX_PLAYERS - 1)
                val keyCode = parts.getOrNull(2)?.toIntOrNull() ?: return
                val action = parts.getOrNull(3)?.toIntOrNull() ?: return
                val input = clientInputs[clientId]
                if (input != null) {
                    input.state.applyKey(port, keyCode, isDown = action == 0)
                } else {
                    val androidAction = if (action == 0) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                    inputListener?.onRemoteKeyEvent(port, keyCode, androidAction)
                }
            }

            // M:<port>:<source>:<x>:<y>
            "M" -> {
                val port = (parts.getOrNull(1)?.toIntOrNull() ?: clients[clientId]?.playerPort ?: 0)
                    .coerceIn(0, MAX_PLAYERS - 1)
                val source = parts.getOrNull(2)?.toIntOrNull() ?: return
                val x = parts.getOrNull(3)?.toFloatOrNull()?.coerceIn(-1f, 1f) ?: return
                val y = parts.getOrNull(4)?.toFloatOrNull()?.coerceIn(-1f, 1f) ?: return
                val input = clientInputs[clientId]
                if (input != null) {
                    input.state.applyMotion(port, source, x, y)
                } else {
                    inputListener?.onRemoteMotionEvent(port, source, x, y)
                }
            }
        }
    }

    private fun pickFreePort(): Int {
        val used = clients.values.map { it.playerPort }.toSet()
        for (p in 0 until MAX_PLAYERS) {
            if (p !in used) return p
        }
        return 0
    }

    private fun publishClients() {
        val sorted = clients.values.sortedBy { it.playerPort }
        _state.update { it.copy(connectedClients = sorted) }
    }

    private fun sendWsTextFrame(output: OutputStream, text: String) {
        sendWsFrame(output, 0x1, text.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendWsFrame(output: OutputStream, opcode: Int, payload: ByteArray) {
        synchronized(output) {
            output.write(0x80 or (opcode and 0x0F))
            when {
                payload.size < 126 -> output.write(payload.size)
                payload.size <= 0xFFFF -> {
                    output.write(126)
                    output.write((payload.size shr 8) and 0xFF)
                    output.write(payload.size and 0xFF)
                }
                else -> {
                    output.write(127)
                    val len = payload.size.toLong()
                    for (i in 7 downTo 0) {
                        output.write(((len shr (i * 8)) and 0xFF).toInt())
                    }
                }
            }
            if (payload.isNotEmpty()) {
                output.write(payload)
            }
            output.flush()
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read == -1) throw EOFException("Unexpected EOF in WebSocket frame")
            offset += read
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
            }
            if (b == '\n'.code) {
                val bytes = buf.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.ISO_8859_1)
            }
            buf.write(b)
            prev = b
        }
    }

    private fun writeHttpResponse(
        output: OutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        body: ByteArray,
    ) {
        val header = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun buildUrls(port: Int): List<String> {
        val ips = findLocalIpv4Addresses()
        return if (ips.isNotEmpty()) {
            ips.map { "http://$it:$port" }
        } else {
            listOf("http://127.0.0.1:$port")
        }
    }

    private fun findLocalIpv4Addresses(): List<String> {
        val wifiIps = mutableListOf<String>()
        val otherLanIps = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                if (isExcludedInterface(name)) continue
                val isWifi = isWifiOrHotspotInterface(name)
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (isPrivateIpv4(ip)) {
                            if (isWifi) wifiIps += ip else otherLanIps += ip
                        }
                    }
                }
            }
        }
        // Always prioritize Wi-Fi / Hotspot IPs so BYD cellular/internal interfaces don't pollute QR/URL
        val prioritized = if (wifiIps.isNotEmpty()) wifiIps else otherLanIps
        return prioritized.distinct()
    }

    private fun findBroadcastAddresses(): List<InetAddress> {
        val targets = linkedSetOf<InetAddress>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                if (isExcludedInterface(name)) continue
                if (!isWifiOrHotspotInterface(name) && !name.startsWith("eth")) continue
                for (ifaceAddr in iface.interfaceAddresses) {
                    val addr = ifaceAddr.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (!isPrivateIpv4(ip)) continue
                        val bcast = ifaceAddr.broadcast
                        if (bcast != null) {
                            targets += bcast
                        } else {
                            // Fallback /24 directed broadcast
                            val parts = ip.split(".")
                            if (parts.size == 4) {
                                runCatching {
                                    targets += InetAddress.getByName("${parts[0]}.${parts[1]}.${parts[2]}.255")
                                }
                            }
                        }
                    }
                }
            }
        }
        runCatching { targets += InetAddress.getByName("255.255.255.255") }
        return targets.toList()
    }

    internal fun isWifiOrHotspotInterface(lowerName: String): Boolean {
        return lowerName.startsWith("wlan") ||
            lowerName.startsWith("swlan") ||
            lowerName.startsWith("ap") ||
            lowerName.startsWith("softap") ||
            lowerName.startsWith("wifi") ||
            lowerName.startsWith("p2p")
    }

    internal fun isExcludedInterface(lowerName: String): Boolean {
        return lowerName.startsWith("rmnet") ||
            lowerName.startsWith("r_rmnet") ||
            lowerName.startsWith("v4-rmnet") ||
            lowerName.startsWith("ccmni") ||
            lowerName.startsWith("pdp") ||
            lowerName.startsWith("wwan") ||
            lowerName.startsWith("tun") ||
            lowerName.startsWith("tap") ||
            lowerName.startsWith("ppp") ||
            lowerName.startsWith("dummy") ||
            lowerName.startsWith("clat") ||
            lowerName.startsWith("ims") ||
            lowerName.startsWith("epdg") ||
            lowerName.startsWith("sit") ||
            lowerName.startsWith("ip6tnl") ||
            lowerName == "lo"
    }

    internal fun isPrivateIpv4(ip: String): Boolean {
        return ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")
    }

    private val CONTROLLER_WEB_HTML = """
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no, viewport-fit=cover">
<title>Sealion 7 무선 게임패드</title>
<style>
  * { box-sizing: border-box; -webkit-user-select: none; user-select: none; -webkit-touch-callout: none; }
  html, body {
    margin: 0; padding: 0; width: 100%; height: 100%; overflow: hidden;
    background: #070B12; color: #F1F5F9;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    touch-action: none;
  }
  .app { display: flex; flex-direction: column; width: 100%; height: 100%; padding: env(safe-area-inset-top) 10px env(safe-area-inset-bottom) 10px; }
  .topbar {
    display: flex; align-items: center; justify-content: space-between; gap: 8px;
    padding: 6px 8px; background: #101826; border: 1px solid #223047; border-radius: 12px;
    flex-shrink: 0;
  }
  .status-group { display: flex; align-items: center; gap: 8px; min-width: 0; }
  .dot { width: 10px; height: 10px; border-radius: 50%; background: #EF4444; flex-shrink: 0; }
  .dot.ok { background: #10B981; box-shadow: 0 0 8px #10B981; }
  .title { font-size: 13px; font-weight: 700; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .ping { font-size: 11px; color: #38BDF8; font-weight: 700; }
  .controls { display: flex; align-items: center; gap: 5px; flex-wrap: nowrap; }
  .chip {
    border: 1px solid #2A3A52; background: #182334; color: #CBD5E1;
    border-radius: 8px; padding: 5px 8px; font-size: 12px; font-weight: 700; cursor: pointer;
  }
  .chip.active { background: #00D2FF; color: #070B12; border-color: #00D2FF; }
  .bt-banner {
    margin-top: 6px; padding: 6px 10px; border-radius: 10px;
    background: #0F2922; border: 1px solid #10B981; color: #A7F3D0;
    font-size: 12px; font-weight: 600; display: none; align-items: center; justify-content: space-between;
  }
  .bt-banner.show { display: flex; }
  .pad-area {
    flex: 1; display: flex; align-items: center; justify-content: space-between;
    padding: 8px 6px 6px; gap: 8px; min-height: 0;
  }
  .left-zone, .right-zone {
    display: flex; flex-direction: column; align-items: center; justify-content: space-between;
    height: 100%; max-height: 280px;
  }
  .shoulder-row { display: flex; gap: 10px; width: 100%; justify-content: center; }
  .shoulder {
    min-width: 78px; height: 38px; border-radius: 10px;
    background: #162030; border: 1.5px solid #334155; color: #E2E8F0;
    font-size: 14px; font-weight: 800; display: flex; align-items: center; justify-content: center;
  }
  .shoulder.on { background: #00D2FF; color: #070B12; border-color: #00D2FF; }

  /* Sliding 8-way D-Pad */
  .dpad-wrap {
    position: relative; width: 176px; height: 176px; border-radius: 50%;
    background: radial-gradient(circle, #141E2E 0%, #0D1420 100%);
    border: 2px solid #24344D; touch-action: none;
  }
  .dpad-cross-v, .dpad-cross-h {
    position: absolute; background: #1D2B40; border: 1.5px solid #334155; border-radius: 10px;
    pointer-events: none;
  }
  .dpad-cross-v { width: 54px; height: 152px; left: 59px; top: 10px; }
  .dpad-cross-h { width: 152px; height: 54px; left: 10px; top: 59px; }
  .dpad-lbl {
    position: absolute; font-size: 18px; font-weight: 900; color: #94A3B8;
    width: 44px; height: 44px; display: flex; align-items: center; justify-content: center;
    pointer-events: none; border-radius: 8px;
  }
  .dpad-lbl.on { color: #070B12; background: #00D2FF; }
  .dpad-up { left: 64px; top: 12px; }
  .dpad-down { left: 64px; bottom: 12px; }
  .dpad-left { left: 12px; top: 64px; }
  .dpad-right { right: 12px; top: 64px; }

  .center-zone {
    display: flex; flex-direction: column; align-items: center; justify-content: flex-end;
    gap: 10px; height: 100%; padding-bottom: 10px;
  }
  .meta-row { display: flex; gap: 10px; }
  .meta-btn {
    padding: 10px 14px; border-radius: 999px;
    background: #162030; border: 1.5px solid #38BDF8; color: #E2E8F0;
    font-size: 12px; font-weight: 800;
  }
  .meta-btn.on { background: #38BDF8; color: #070B12; }

  .abxy {
    position: relative; width: 184px; height: 184px;
  }
  .face {
    position: absolute; width: 62px; height: 62px; border-radius: 50%;
    display: flex; align-items: center; justify-content: center;
    font-size: 20px; font-weight: 900; color: #F8FAFC;
    background: #162030; border: 2px solid #475569;
  }
  .face.x { left: 61px; top: 0; border-color: #38BDF8; }
  .face.x.on { background: #38BDF8; color: #070B12; }
  .face.y { left: 0; top: 61px; border-color: #10B981; }
  .face.y.on { background: #10B981; color: #070B12; }
  .face.a { right: 0; top: 61px; border-color: #FF5A5F; }
  .face.a.on { background: #FF5A5F; color: #070B12; }
  .face.b { left: 61px; bottom: 0; border-color: #FFB703; }
  .face.b.on { background: #FFB703; color: #070B12; }

  .hint { font-size: 11px; color: #64748B; text-align: center; }
</style>
</head>
<body>
<div class="app">
  <div class="topbar">
    <div class="status-group">
      <div id="dot" class="dot"></div>
      <div id="statusText" class="title">차량 연결 중...</div>
      <div id="pingText" class="ping"></div>
    </div>
    <div class="controls">
      <button class="chip active" data-port="0">1P</button>
      <button class="chip" data-port="1">2P</button>
      <button class="chip" data-port="2">3P</button>
      <button class="chip" data-port="3">4P</button>
      <button id="fsBtn" class="chip">전체화면</button>
    </div>
  </div>

  <div id="btBanner" class="bt-banner">
    <span id="btName">🎮 블루투스 게임패드 중계 활성</span>
    <button id="stickDpadBtn" class="chip active" style="padding:3px 7px;font-size:11px;">스틱→십자키 ON</button>
  </div>
  <div id="httpWarn" class="bt-banner" style="background:#2A1F0B;border-color:#F59E0B;color:#FDE68A;">
    <span>⚠️ 크롬 HTTP 보안 제한으로 블루투스 패드가 안 잡히면 폰에도 같은 앱 설치 후 [폰 컨트롤러 모드]를 쓰세요!</span>
  </div>

  <div class="pad-area">
    <div class="left-zone">
      <div class="shoulder-row">
        <div class="shoulder" data-key="102">L1</div>
        <div class="shoulder" data-key="104">L2</div>
      </div>
      <div id="dpad" class="dpad-wrap">
        <div class="dpad-cross-v"></div>
        <div class="dpad-cross-h"></div>
        <div id="dl-19" class="dpad-lbl dpad-up">▲</div>
        <div id="dl-20" class="dpad-lbl dpad-down">▼</div>
        <div id="dl-21" class="dpad-lbl dpad-left">◀</div>
        <div id="dl-22" class="dpad-lbl dpad-right">▶</div>
      </div>
    </div>

    <div class="center-zone">
      <div class="hint">스마트폰에 블루투스 패드를 연결하면<br>자동으로 씨라이언 7에 중계됩니다</div>
      <div class="meta-row">
        <div class="meta-btn" data-key="109">COIN / SEL</div>
        <div class="meta-btn" data-key="108">START</div>
      </div>
    </div>

    <div class="right-zone">
      <div class="shoulder-row">
        <div class="shoulder" data-key="105">R2</div>
        <div class="shoulder" data-key="103">R1</div>
      </div>
      <div class="abxy">
        <div class="face x" data-key="99">X</div>
        <div class="face y" data-key="100">Y</div>
        <div class="face a" data-key="96">A</div>
        <div class="face b" data-key="97">B</div>
      </div>
    </div>
  </div>
</div>

<script>
(() => {
  let ws = null;
  let playerPort = 0;
  let stickToDpad = true;
  let activeBtName = null;
  let pingStart = 0;

  const dot = document.getElementById('dot');
  const statusText = document.getElementById('statusText');
  const pingText = document.getElementById('pingText');
  const btBanner = document.getElementById('btBanner');
  const btNameEl = document.getElementById('btName');
  const portBtns = document.querySelectorAll('[data-port]');

  function setPortUi(p) {
    playerPort = p;
    portBtns.forEach(b => b.classList.toggle('active', Number(b.dataset.port) === p));
  }

  function sendHello() {
    if (!ws || ws.readyState !== 1) return;
    const isBt = activeBtName ? '1' : '0';
    const label = activeBtName ? ('BT: ' + activeBtName) : ('스마트폰 ' + (playerPort + 1) + 'P');
    ws.send('H:' + playerPort + ':' + isBt + ':' + label);
  }

  function sendKey(keyCode, down) {
    if (!ws || ws.readyState !== 1) return;
    ws.send('K:' + playerPort + ':' + keyCode + ':' + (down ? 0 : 1));
  }

  function sendMotion(source, x, y) {
    if (!ws || ws.readyState !== 1) return;
    ws.send('M:' + playerPort + ':' + source + ':' + x.toFixed(3) + ':' + y.toFixed(3));
  }

  function connect() {
    const proto = location.protocol === 'https:' ? 'wss://' : 'ws://';
    ws = new WebSocket(proto + location.host + '/ws');
    ws.onopen = () => {
      dot.classList.add('ok');
      statusText.textContent = '씨라이언 7 연결됨 (' + (playerPort + 1) + 'P)';
      sendHello();
    };
    ws.onmessage = (ev) => {
      const msg = ev.data;
      if (msg === 'Q') {
        const rtt = Math.max(1, Math.round(performance.now() - pingStart));
        pingText.textContent = rtt + 'ms';
      } else if (msg.startsWith('A:')) {
        const assigned = parseInt(msg.slice(2), 10);
        if (!isNaN(assigned)) {
          setPortUi(assigned);
          statusText.textContent = '씨라이언 7 연결됨 (' + (assigned + 1) + 'P)';
        }
      }
    };
    ws.onclose = () => {
      dot.classList.remove('ok');
      statusText.textContent = '재연결 중...';
      pingText.textContent = '';
      setTimeout(connect, 1000);
    };
    ws.onerror = () => { try { ws.close(); } catch (_) {} };
  }
  connect();

  setInterval(() => {
    if (ws && ws.readyState === 1) {
      pingStart = performance.now();
      ws.send('P');
    }
  }, 2500);

  portBtns.forEach(btn => {
    btn.addEventListener('click', () => {
      setPortUi(Number(btn.dataset.port));
      statusText.textContent = '씨라이언 7 연결됨 (' + (playerPort + 1) + 'P)';
      sendHello();
    });
  });

  document.getElementById('fsBtn').addEventListener('click', () => {
    if (!document.fullscreenElement) {
      document.documentElement.requestFullscreen?.().catch(() => {});
    } else {
      document.exitFullscreen?.().catch(() => {});
    }
  });

  const stickBtn = document.getElementById('stickDpadBtn');
  stickBtn.addEventListener('click', () => {
    stickToDpad = !stickToDpad;
    stickBtn.classList.toggle('active', stickToDpad);
    stickBtn.textContent = stickToDpad ? '스틱→십자키 ON' : '스틱→십자키 OFF';
  });

  // Multi-touch discrete buttons
  const activePointers = new Map();
  document.querySelectorAll('[data-key]').forEach(el => {
    const keyCode = Number(el.dataset.key);
    el.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      el.setPointerCapture(e.pointerId);
      activePointers.set(e.pointerId, { el, keyCode });
      el.classList.add('on');
      if (navigator.vibrate) navigator.vibrate(10);
      sendKey(keyCode, true);
    });
    const release = (e) => {
      const entry = activePointers.get(e.pointerId);
      if (!entry) return;
      activePointers.delete(e.pointerId);
      entry.el.classList.remove('on');
      sendKey(entry.keyCode, false);
    };
    el.addEventListener('pointerup', release);
    el.addEventListener('pointercancel', release);
  });

  // Sliding 8-way D-Pad
  const dpad = document.getElementById('dpad');
  const dpadState = { 19: false, 20: false, 21: false, 22: false };
  let dpadPointerId = null;

  function applyDpad(up, down, left, right) {
    const next = { 19: up, 20: down, 21: left, 22: right };
    for (const k of [19, 20, 21, 22]) {
      if (dpadState[k] !== next[k]) {
        dpadState[k] = next[k];
        document.getElementById('dl-' + k).classList.toggle('on', next[k]);
        sendKey(k, next[k]);
      }
    }
  }

  function updateDpadFromPoint(clientX, clientY) {
    const rect = dpad.getBoundingClientRect();
    const dx = (clientX - (rect.left + rect.width / 2)) / (rect.width / 2);
    const dy = (clientY - (rect.top + rect.height / 2)) / (rect.height / 2);
    const dist = Math.hypot(dx, dy);
    if (dist < 0.22) {
      applyDpad(false, false, false, false);
      return;
    }
    const angle = Math.atan2(dy, dx) * 180 / Math.PI; // -180..180
    const right = angle > -67.5 && angle < 67.5;
    const down = angle > 22.5 && angle < 157.5;
    const left = angle > 112.5 || angle < -112.5;
    const up = angle > -157.5 && angle < -22.5;
    applyDpad(up, down, left, right);
  }

  dpad.addEventListener('pointerdown', (e) => {
    e.preventDefault();
    dpadPointerId = e.pointerId;
    dpad.setPointerCapture(e.pointerId);
    if (navigator.vibrate) navigator.vibrate(8);
    updateDpadFromPoint(e.clientX, e.clientY);
  });
  dpad.addEventListener('pointermove', (e) => {
    if (e.pointerId !== dpadPointerId) return;
    updateDpadFromPoint(e.clientX, e.clientY);
  });
  const releaseDpad = (e) => {
    if (e.pointerId !== dpadPointerId) return;
    dpadPointerId = null;
    applyDpad(false, false, false, false);
  };
  dpad.addEventListener('pointerup', releaseDpad);
  dpad.addEventListener('pointercancel', releaseDpad);

  // Show warning if browser blocks Gamepad API on non-HTTPS local IP
  if (!window.isSecureContext) {
    document.getElementById('httpWarn').classList.add('show');
  }

  // Prevent browser/Android keyboard focus hijacking for arrow/enter/gamepad keys
  const KEY_MAP = {
    ArrowUp: 19, ArrowDown: 20, ArrowLeft: 21, ArrowRight: 22,
    Enter: 96, ' ': 96, z: 96, Z: 96, x: 97, X: 97,
    a: 99, A: 99, s: 100, S: 100, Shift: 109,
  };
  window.addEventListener('keydown', (e) => {
    const code = KEY_MAP[e.key];
    if (code) { e.preventDefault(); sendKey(code, true); }
  }, { passive: false });
  window.addEventListener('keyup', (e) => {
    const code = KEY_MAP[e.key];
    if (code) { e.preventDefault(); sendKey(code, false); }
  }, { passive: false });

  // Automatic Bluetooth / USB Physical Gamepad Bridge (Web Gamepad API)
  const W3C_TO_ANDROID = {
    0: 96,   // A / Cross
    1: 97,   // B / Circle
    2: 99,   // X / Square
    3: 100,  // Y / Triangle
    4: 102,  // L1
    5: 103,  // R1
    6: 104,  // L2
    7: 105,  // R2
    8: 109,  // Select / Back / Share
    9: 108,  // Start / Options
    12: 19,  // D-Pad Up
    13: 20,  // D-Pad Down
    14: 21,  // D-Pad Left
    15: 22,  // D-Pad Right
  };

  const prevPadKeys = {};
  let prevLx = 0, prevLy = 0, prevRx = 0, prevRy = 0;

  function pollPhysicalGamepads() {
    const pads = navigator.getGamepads ? navigator.getGamepads() : [];
    let gp = null;
    for (let i = 0; i < pads.length; i++) {
      if (pads[i] && pads[i].connected) { gp = pads[i]; break; }
    }

    if (gp) {
      const cleanName = (gp.id || 'Bluetooth Controller').split('(')[0].trim().slice(0, 28);
      if (activeBtName !== cleanName) {
        activeBtName = cleanName;
        btNameEl.textContent = '🎮 블루투스 패드 연결됨: ' + cleanName;
        btBanner.classList.add('show');
        sendHello();
      }

      const desired = {};
      for (const [idxStr, keyCode] of Object.entries(W3C_TO_ANDROID)) {
        const b = gp.buttons[Number(idxStr)];
        desired[keyCode] = !!(b && (b.pressed || b.value > 0.5));
      }

      const deadzone = 0.2;
      const lx = Math.abs(gp.axes[0] || 0) > deadzone ? (gp.axes[0] || 0) : 0;
      const ly = Math.abs(gp.axes[1] || 0) > deadzone ? (gp.axes[1] || 0) : 0;
      const rx = Math.abs(gp.axes[2] || 0) > deadzone ? (gp.axes[2] || 0) : 0;
      const ry = Math.abs(gp.axes[3] || 0) > deadzone ? (gp.axes[3] || 0) : 0;

      if (stickToDpad) {
        if (ly < -0.45) desired[19] = true;
        if (ly > 0.45) desired[20] = true;
        if (lx < -0.45) desired[21] = true;
        if (lx > 0.45) desired[22] = true;
      }

      for (const keyCode of Object.values(W3C_TO_ANDROID)) {
        const now = !!desired[keyCode];
        if (!!prevPadKeys[keyCode] !== now) {
          prevPadKeys[keyCode] = now;
          sendKey(keyCode, now);
        }
      }

      if (Math.abs(lx - prevLx) > 0.04 || Math.abs(ly - prevLy) > 0.04 || (lx === 0 && prevLx !== 0) || (ly === 0 && prevLy !== 0)) {
        prevLx = lx; prevLy = ly;
        sendMotion(1, lx, ly);
      }
      if (Math.abs(rx - prevRx) > 0.04 || Math.abs(ry - prevRy) > 0.04 || (rx === 0 && prevRx !== 0) || (ry === 0 && prevRy !== 0)) {
        prevRx = rx; prevRy = ry;
        sendMotion(2, rx, ry);
      }
    } else if (activeBtName !== null) {
      activeBtName = null;
      btBanner.classList.remove('show');
      sendHello();
    }

    requestAnimationFrame(pollPhysicalGamepads);
  }
  requestAnimationFrame(pollPhysicalGamepads);
})();
</script>
</body>
</html>
""".trimIndent()
}
