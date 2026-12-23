package com.sealion.retrohub.data.server

import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

data class DiscoveredCarServer(
    val host: String,
    val port: Int,
) {
    val addressText: String get() = "$host:$port"
}

data class PhoneBridgeClientState(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val isDiscovering: Boolean = false,
    val targetAddress: String = "",
    val playerPort: Int = 0,
    val pingMs: Int? = null,
    val statusMessage: String = "씨라이언 7을 찾는 중...",
)

/**
 * Ultra-low-latency native RFC 6455 WebSocket client that forwards Android hardware
 * Bluetooth/USB gamepad KeyEvents and MotionEvents directly to BYD Sealion 7's WifiGamepadServer.
 *
 * Completely bypasses mobile browser HTTPS/Gamepad API restrictions and prevents Android
 * from hijacking controller D-Pad/Back/A/B keys to navigate the phone UI.
 */
class WifiGamepadClient {

    private val _state = MutableStateFlow(PhoneBridgeClientState())
    val state: StateFlow<PhoneBridgeClientState> = _state.asStateFlow()

    private val random = SecureRandom()
    private var scope: CoroutineScope? = null
    private var socket: Socket? = null
    private var outputStream: OutputStream? = null
    private var sendScope: CoroutineScope? = null

    @Volatile
    private var pingSentAtNanos: Long = 0L

    @Volatile
    private var currentPlayerPort: Int = 0

    @Volatile
    private var currentPadName: String = "Android 블루투스 패드"

    fun setPlayerPort(port: Int) {
        val clamped = port.coerceIn(0, 3)
        currentPlayerPort = clamped
        _state.update { it.copy(playerPort = clamped) }
        sendHello()
    }

    fun updateGamepadName(name: String) {
        currentPadName = name.ifBlank { "Android 블루투스 패드" }
        sendHello()
    }

    fun connect(host: String, port: Int) {
        disconnect()
        val cleanHost = host.trim()
        val cleanPort = port.coerceIn(1, 65535)
        if (cleanHost.isBlank()) {
            _state.update { it.copy(statusMessage = "차량 IP 주소를 입력해 주세요.") }
            return
        }

        val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = clientScope
        sendScope = clientScope

        _state.update {
            it.copy(
                isConnected = false,
                isConnecting = true,
                targetAddress = "$cleanHost:$cleanPort",
                pingMs = null,
                statusMessage = "$cleanHost:$cleanPort 연결 중...",
            )
        }

        clientScope.launch {
            try {
                val sock = Socket()
                sock.connect(InetSocketAddress(cleanHost, cleanPort), 4000)
                sock.tcpNoDelay = true
                sock.soTimeout = 0
                socket = sock

                val input = BufferedInputStream(sock.getInputStream(), 16 * 1024)
                val output = sock.getOutputStream()
                outputStream = output

                performClientHandshake(cleanHost, cleanPort, input, output)

                _state.update {
                    it.copy(
                        isConnected = true,
                        isConnecting = false,
                        statusMessage = "씨라이언 7 연결됨 ($cleanHost:$cleanPort)",
                    )
                }

                sendHello()

                // Periodic ping loop
                launch {
                    while (isActive && sock.isConnected && !sock.isClosed) {
                        pingSentAtNanos = System.nanoTime()
                        sendTextFrameInternal("P")
                        delay(2500)
                    }
                }

                // Read loop
                readServerFrames(input)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isConnected = false,
                        isConnecting = false,
                        pingMs = null,
                        statusMessage = "연결 실패: ${e.localizedMessage ?: "차량 서버를 확인해 주세요"}",
                    )
                }
            } finally {
                runCatching { socket?.close() }
                socket = null
                outputStream = null
                _state.update { it.copy(isConnected = false, isConnecting = false) }
            }
        }
    }

    fun disconnect() {
        runCatching { socket?.close() }
        socket = null
        outputStream = null
        scope?.cancel()
        scope = null
        sendScope = null
        _state.update {
            it.copy(
                isConnected = false,
                isConnecting = false,
                pingMs = null,
            )
        }
    }

    fun sendHello() {
        sendTextFrame("H:$currentPlayerPort:1:$currentPadName")
    }

    fun sendKey(keyCode: Int, isDown: Boolean) {
        sendTextFrame("K:$currentPlayerPort:$keyCode:${if (isDown) 0 else 1}")
    }

    fun sendMotion(source: Int, x: Float, y: Float) {
        val msg = "M:$currentPlayerPort:$source:${"%.3f".format(x)}:${"%.3f".format(y)}"
        sendTextFrame(msg)
    }

    private fun sendTextFrame(text: String) {
        val targetScope = sendScope ?: return
        targetScope.launch {
            sendTextFrameInternal(text)
        }
    }

    private fun sendTextFrameInternal(text: String) {
        val out = outputStream ?: return
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        val mask = ByteArray(4)
        random.nextBytes(mask)

        synchronized(out) {
            runCatching {
                out.write(0x81) // FIN + text frame
                when {
                    payload.size < 126 -> out.write(0x80 or payload.size)
                    payload.size <= 0xFFFF -> {
                        out.write(0x80 or 126)
                        out.write((payload.size shr 8) and 0xFF)
                        out.write(payload.size and 0xFF)
                    }
                    else -> return
                }
                out.write(mask)
                val masked = ByteArray(payload.size)
                for (i in payload.indices) {
                    masked[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                }
                out.write(masked)
                out.flush()
            }
        }
    }

    private fun performClientHandshake(
        host: String,
        port: Int,
        input: InputStream,
        output: OutputStream,
    ) {
        val keyBytes = ByteArray(16)
        random.nextBytes(keyBytes)
        val wsKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP)

        val req = buildString {
            append("GET /ws HTTP/1.1\r\n")
            append("Host: $host:$port\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: $wsKey\r\n")
            append("Sec-WebSocket-Version: 13\r\n\r\n")
        }
        output.write(req.toByteArray(StandardCharsets.US_ASCII))
        output.flush()

        val statusLine = readAsciiLine(input) ?: throw EOFException("No HTTP response")
        if (!statusLine.contains("101")) {
            throw IllegalStateException("WebSocket handshake rejected: $statusLine")
        }
        while (true) {
            val line = readAsciiLine(input) ?: break
            if (line.isEmpty()) break
        }
    }

    private fun readServerFrames(input: InputStream) {
        while (true) {
            val b0 = input.read()
            if (b0 == -1) break
            val b1 = input.read()
            if (b1 == -1) break

            val opcode = b0 and 0x0F
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) {
                val hi = input.read()
                val lo = input.read()
                if (hi == -1 || lo == -1) break
                len = ((hi shl 8) or lo).toLong()
            } else if (len == 127L) {
                var v = 0L
                for (i in 0 until 8) {
                    val c = input.read()
                    if (c == -1) return
                    v = (v shl 8) or (c.toLong() and 0xFF)
                }
                len = v
            }
            if (len > 32_768) break
            val payload = ByteArray(len.toInt())
            if (payload.isNotEmpty()) {
                readFully(input, payload)
            }

            if (opcode == 0x8) break
            if (opcode == 0x1) {
                val msg = String(payload, StandardCharsets.UTF_8)
                if (msg == "Q" && pingSentAtNanos > 0L) {
                    val rtt = ((System.nanoTime() - pingSentAtNanos) / 1_000_000L).toInt().coerceAtLeast(1)
                    _state.update { it.copy(pingMs = rtt) }
                } else if (msg.startsWith("A:")) {
                    val assigned = msg.removePrefix("A:").toIntOrNull()
                    if (assigned != null) {
                        currentPlayerPort = assigned.coerceIn(0, 3)
                        _state.update { it.copy(playerPort = currentPlayerPort) }
                    }
                }
            }
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val n = input.read(buffer, offset, buffer.size - offset)
            if (n == -1) throw EOFException()
            offset += n
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
            if (b == '\n'.code) {
                val bytes = buf.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.ISO_8859_1)
            }
            buf.write(b)
            prev = b
        }
    }

    /**
     * Automatically finds the BYD Sealion 7 WifiGamepadServer on the current hotspot/Wi-Fi
     * using BOTH UDP broadcast discovery and fast parallel /24 subnet probing.
     */
    suspend fun discoverCarServer(): DiscoveredCarServer? = withContext(Dispatchers.IO) {
        _state.update { it.copy(isDiscovering = true, statusMessage = "같은 Wi-Fi / 핫스팟에서 씨라이언 7 자동 검색 중...") }
        try {
            val localIps = findLocalIpv4Addresses()

            // 1) Quick UDP beacon listen (2.2s) - fastest path, the car broadcasts its real port
            val udpHit = listenForUdpBeacon(timeoutMs = 2200, localIps = localIps)
            if (udpHit != null) return@withContext udpHit

            // 2) Parallel /24 subnet scan.
            //    IMPORTANT: the car server may bind any port in 8090..8099 (it picks the first free one),
            //    so probing only 8090 silently missed every server that fell back to 8091+.
            //    Scan DEFAULT_PORT first for speed, then fallback to 8091..MAX_PORT, returning immediately on first hit.
            val subnets = findLocalSubnets()
            for (prefix in subnets) {
                val foundDefault = scanSubnetForPorts(prefix, listOf(WifiGamepadServer.DEFAULT_PORT), localIps)
                if (foundDefault != null) return@withContext foundDefault
            }
            val fallbackPorts = ((WifiGamepadServer.DEFAULT_PORT + 1)..WifiGamepadServer.MAX_PORT).toList()
            for (prefix in subnets) {
                val foundFallback = scanSubnetForPorts(prefix, fallbackPorts, localIps)
                if (foundFallback != null) return@withContext foundFallback
            }
            null
        } finally {
            _state.update { it.copy(isDiscovering = false) }
        }
    }

    private fun listenForUdpBeacon(timeoutMs: Int, localIps: Set<String>): DiscoveredCarServer? {
        var sock: DatagramSocket? = null
        return try {
            sock = DatagramSocket(WifiGamepadServer.DISCOVERY_UDP_PORT).apply {
                reuseAddress = true
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(256)
            while (true) {
                val remaining = (deadline - System.currentTimeMillis()).toInt()
                if (remaining <= 0) return null
                sock.soTimeout = remaining
                val packet = DatagramPacket(buf, buf.size)
                sock.receive(packet)
                val msg = String(packet.data, 0, packet.length, StandardCharsets.UTF_8).trim()
                if (msg.startsWith(WifiGamepadServer.DISCOVERY_PREFIX)) {
                    val host = packet.address.hostAddress ?: continue
                    // Ignore our own device's UDP beacon so the phone never self-connects
                    if (host in localIps || host == "127.0.0.1") continue
                    val port = msg.removePrefix(WifiGamepadServer.DISCOVERY_PREFIX).toIntOrNull()
                        ?: WifiGamepadServer.DEFAULT_PORT
                    return DiscoveredCarServer(host = host, port = port)
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { sock?.close() }
        }
    }

    private suspend fun scanSubnetForPorts(
        prefix: String,
        ports: List<Int>,
        localIps: Set<String>,
    ): DiscoveredCarServer? = coroutineScope {
        val found = CompletableDeferred<DiscoveredCarServer?>()
        val semaphore = Semaphore(64)
        val jobs = (1..254).map { lastOctet ->
            launch(Dispatchers.IO) {
                val ip = "$prefix.$lastOctet"
                if (ip in localIps) return@launch
                semaphore.withPermit {
                    for (port in ports) {
                        if (!isActive || found.isCompleted) return@withPermit
                        if (probePingEndpoint(ip, port)) {
                            found.complete(DiscoveredCarServer(host = ip, port = port))
                            return@withPermit
                        }
                    }
                }
            }
        }
        launch {
            jobs.forEach { it.join() }
            found.complete(null)
        }
        val result = found.await()
        coroutineContext.cancelChildren()
        result
    }

    private fun probePingEndpoint(ip: String, port: Int): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("http://$ip:$port/ping").openConnection() as HttpURLConnection).apply {
                connectTimeout = 220
                readTimeout = 250
                requestMethod = "GET"
            }
            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }.trim()
                body == "SEALION_RETRO_HUB"
            } else {
                false
            }
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun findLocalSubnets(): List<String> {
        val prefixes = linkedSetOf<String>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val parts = ip.split(".")
                        if (parts.size == 4 && (ip.startsWith("192.168.") || ip.startsWith("172.") || ip.startsWith("10."))) {
                            prefixes += "${parts[0]}.${parts[1]}.${parts[2]}"
                        }
                    }
                }
            }
        }
        // Always include standard Android hotspot subnet as fallback
        prefixes += "192.168.43"
        return prefixes.toList()
    }

    private fun findLocalIpv4Addresses(): Set<String> {
        val ips = mutableSetOf<String>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { ips += it }
                    }
                }
            }
        }
        return ips
    }

    companion object {
        /** Matches WifiGamepadServer.bindAvailablePort(), which scans 8090..8099. */
        val SERVER_PORT_RANGE = (WifiGamepadServer.DEFAULT_PORT..WifiGamepadServer.MAX_PORT)
    }
}
