package com.sealion.retrohub.data.server

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PhoneBridgeSessionState(
    val isBackgroundModeEnabled: Boolean = false,
    val isAccessibilityServiceRunning: Boolean = false,
    val savedCarAddress: String = "",
    val showLiveInput: Boolean = false,
    val lastPressedLabel: String = "대기 중",
)

/**
 * Persistent singleton holding the smartphone -> BYD Sealion 7 WebSocket client,
 * auto-reconnect loop, and background bridge state so pairing stays alive across
 * Activity lifecycle changes, screen-off, and switching to other apps.
 */
object PhoneBridgeManager {

    private const val PREFS_NAME = "sealion_phone_bridge"
    private const val KEY_LAST_CAR_ADDR = "last_car_addr"
    private const val KEY_SHOW_LIVE_INPUT = "show_live_input"

    val client = WifiGamepadClient()

    private val _sessionState = MutableStateFlow(PhoneBridgeSessionState())
    val sessionState: StateFlow<PhoneBridgeSessionState> = _sessionState.asStateFlow()

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var autoReconnectJob: Job? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    var isActivityInForeground: Boolean = false

    @Volatile
    var isEditingAddress: Boolean = false

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_LAST_CAR_ADDR, "").orEmpty()
        val showLive = prefs.getBoolean(KEY_SHOW_LIVE_INPUT, false)
        _sessionState.update {
            it.copy(
                savedCarAddress = saved,
                showLiveInput = showLive,
            )
        }
    }

    fun saveCarAddress(address: String) {
        val trimmed = address.trim()
        _sessionState.update { it.copy(savedCarAddress = trimmed) }
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(KEY_LAST_CAR_ADDR, trimmed)
            ?.apply()
    }

    fun setShowLiveInput(show: Boolean) {
        _sessionState.update { it.copy(showLiveInput = show) }
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putBoolean(KEY_SHOW_LIVE_INPUT, show)
            ?.apply()
    }

    fun recordPressedLabel(label: String) {
        if (_sessionState.value.showLiveInput) {
            _sessionState.update { it.copy(lastPressedLabel = label) }
        }
    }

    fun setAccessibilityServiceRunning(running: Boolean) {
        _sessionState.update { it.copy(isAccessibilityServiceRunning = running) }
    }

    fun setBackgroundModeEnabled(enabled: Boolean) {
        _sessionState.update { it.copy(isBackgroundModeEnabled = enabled) }
        if (enabled) {
            ensureAutoReconnectLoop()
        } else if (!isActivityInForeground) {
            stopSession()
        }
    }

    /**
     * Returns true when the AccessibilityService should intercept & consume hardware
     * gamepad KeyEvents in the background (i.e. background bridge is ON and
     * PhoneControllerActivity is not currently in the foreground).
     */
    fun shouldInterceptInBackground(): Boolean {
        return _sessionState.value.isBackgroundModeEnabled && !isActivityInForeground
    }

    fun startAutoDiscoveryAndConnect() {
        ensureAutoReconnectLoop()
        managerScope.launch {
            if (client.state.value.isConnected || client.state.value.isConnecting) return@launch
            discoverAndConnectOnce()
        }
    }

    fun triggerManualDiscovery(onFound: ((String) -> Unit)? = null) {
        managerScope.launch {
            val saved = _sessionState.value.savedCarAddress
            val found = client.discoverCarServer(preferredAddress = saved.ifBlank { null })
            if (found != null) {
                saveCarAddress(found.addressText)
                onFound?.invoke(found.addressText)
                client.connect(found.host, found.port)
            }
        }
    }

    fun connectFromAddressText(raw: String) {
        val cleaned = raw.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
        val parts = cleaned.split(":")
        val host = parts.getOrNull(0)?.trim().orEmpty()
        val port = parts.getOrNull(1)?.toIntOrNull() ?: WifiGamepadServer.DEFAULT_PORT
        if (host.isNotBlank()) {
            saveCarAddress("$host:$port")
            client.connect(host, port)
        }
        ensureAutoReconnectLoop()
    }

    /**
     * Parses a QR code payload (sealionhub://pair?host=...&port=...&ips=... OR http://ip:port OR ip:port),
     * tests all candidate IPs in parallel if multiple are provided, and connects immediately.
     */
    fun connectFromQrPayload(
        rawPayload: String,
        onResolvedAddress: ((String) -> Unit)? = null,
    ): Boolean {
        val candidates = parseQrCandidates(rawPayload)
        if (candidates.isEmpty()) return false

        ensureAutoReconnectLoop()
        managerScope.launch {
            val chosen = if (candidates.size == 1) {
                candidates.first()
            } else {
                findFirstReachableCandidate(candidates) ?: candidates.first()
            }
            val addrText = "${chosen.first}:${chosen.second}"
            saveCarAddress(addrText)
            onResolvedAddress?.invoke(addrText)
            client.connect(chosen.first, chosen.second)
        }
        return true
    }

    private fun parseQrCandidates(raw: String): List<Pair<String, Int>> {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return emptyList()

        val result = linkedSetOf<Pair<String, Int>>()

        if (trimmed.startsWith("sealionhub://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            runCatching {
                val uri = Uri.parse(trimmed)
                val queryPort = uri.getQueryParameter("port")?.toIntOrNull()
                val uriPort = if (uri.port > 0) uri.port else null
                val port = (queryPort ?: uriPort ?: WifiGamepadServer.DEFAULT_PORT).coerceIn(1, 65535)

                val primaryHost = uri.getQueryParameter("host")?.trim()
                    ?: uri.host?.takeIf { !it.equals("pair", ignoreCase = true) }?.trim()
                if (!primaryHost.isNullOrBlank()) {
                    result += primaryHost to port
                }

                uri.getQueryParameter("ips")
                    ?.split(",")
                    ?.map { it.trim() }
                    ?.filter { it.isNotBlank() }
                    ?.forEach { ip ->
                        result += ip to port
                    }
            }
        } else {
            val cleaned = trimmed.substringBefore("/")
            val parts = cleaned.split(":")
            val host = parts.getOrNull(0)?.trim().orEmpty()
            val port = (parts.getOrNull(1)?.toIntOrNull() ?: WifiGamepadServer.DEFAULT_PORT).coerceIn(1, 65535)
            if (host.isNotBlank()) {
                result += host to port
            }
        }

        return result.toList()
    }

    private suspend fun findFirstReachableCandidate(
        candidates: List<Pair<String, Int>>,
    ): Pair<String, Int>? = coroutineScope {
        val winner = CompletableDeferred<Pair<String, Int>?>()
        val jobs = candidates.map { pair ->
            launch(Dispatchers.IO) {
                if (client.probePingEndpoint(pair.first, pair.second)) {
                    winner.complete(pair)
                }
            }
        }
        launch {
            jobs.forEach { it.join() }
            winner.complete(null)
        }
        val res = winner.await()
        coroutineContext.cancelChildren()
        res
    }

    fun ensureAutoReconnectLoop() {
        if (autoReconnectJob?.isActive == true) return
        autoReconnectJob = managerScope.launch {
            while (isActive) {
                val shouldStayConnected = isActivityInForeground || _sessionState.value.isBackgroundModeEnabled
                if (!shouldStayConnected) {
                    break
                }
                val st = client.state.value
                if (!st.isConnected && !st.isConnecting && !st.isDiscovering && !isEditingAddress) {
                    discoverAndConnectOnce()
                }
                delay(3500)
            }
        }
    }

    private suspend fun discoverAndConnectOnce() {
        val saved = _sessionState.value.savedCarAddress
        val discovered = client.discoverCarServer(preferredAddress = saved.ifBlank { null })
        if (discovered != null) {
            saveCarAddress(discovered.addressText)
            client.connect(discovered.host, discovered.port)
        } else if (saved.isNotBlank()) {
            val cleaned = saved.trim()
                .removePrefix("http://")
                .removePrefix("https://")
                .substringBefore("/")
            val parts = cleaned.split(":")
            val host = parts.getOrNull(0)?.trim().orEmpty()
            val port = parts.getOrNull(1)?.toIntOrNull() ?: WifiGamepadServer.DEFAULT_PORT
            if (host.isNotBlank()) {
                client.connect(host, port)
            }
        }
    }

    fun stopSession() {
        autoReconnectJob?.cancel()
        autoReconnectJob = null
        _sessionState.update { it.copy(isBackgroundModeEnabled = false) }
        client.disconnect()
    }

    fun sendKey(keyCode: Int, isDown: Boolean) {
        client.sendKey(keyCode, isDown)
    }

    fun sendMotion(source: Int, x: Float, y: Float) {
        client.sendMotion(source, x, y)
    }
}
