package com.sealion.retrohub.data.controller

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class BluetoothPairState { NONE, PAIRING, PAIRED }

data class BluetoothPadCandidate(
    val address: String,
    val name: String,
    val pairState: BluetoothPairState,
    val looksLikeGamepad: Boolean,
)

data class BluetoothPairingUiState(
    val isSupported: Boolean = true,
    val isBluetoothOn: Boolean = true,
    val isScanning: Boolean = false,
    val devices: List<BluetoothPadCandidate> = emptyList(),
    val message: String? = null,
)

/**
 * Pairs a Bluetooth gamepad with THIS device (the BYD head unit) straight from the app,
 * bypassing the DiLink settings screen that only offers phone pairing.
 *
 * Once bonded, the Android Bluetooth stack connects the HID profile on its own and the pad
 * shows up as a regular InputDevice (picked up by [GamepadDetector]). Whether that happens
 * depends on the head unit's Bluetooth stack having HID host enabled, which this app
 * cannot change.
 */
class BluetoothGamepadPairer(context: Context) {

    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _state = MutableStateFlow(BluetoothPairingUiState(isSupported = adapter != null))
    val state: StateFlow<BluetoothPairingUiState> = _state.asStateFlow()

    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND,
                BluetoothDevice.ACTION_NAME_CHANGED -> {
                    deviceFrom(intent)?.let(::upsert)
                }

                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = deviceFrom(intent) ?: return
                    val bondState = intent.getIntExtra(
                        BluetoothDevice.EXTRA_BOND_STATE,
                        BluetoothDevice.BOND_NONE,
                    )
                    val previous = intent.getIntExtra(
                        BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,
                        BluetoothDevice.BOND_NONE,
                    )
                    upsert(device)
                    when {
                        bondState == BluetoothDevice.BOND_BONDED -> {
                            connectHidBestEffort(device)
                            setMessage("페어링 완료! 패드 버튼을 눌러 인식되는지 확인하세요.")
                        }

                        bondState == BluetoothDevice.BOND_NONE &&
                            previous == BluetoothDevice.BOND_BONDING -> {
                            setMessage("페어링 실패 — 패드를 다시 페어링 모드로 두고 재시도하세요.")
                        }
                    }
                }

                BluetoothAdapter.ACTION_DISCOVERY_STARTED ->
                    _state.update { it.copy(isScanning = true) }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED ->
                    _state.update { current ->
                        current.copy(
                            isScanning = false,
                            message = current.message ?: if (current.devices.none { it.pairState == BluetoothPairState.NONE }) {
                                "새 기기를 찾지 못했습니다. 패드가 페어링 모드(LED 빠르게 깜빡임)인지, 차량 위치 서비스가 켜져 있는지 확인하세요."
                            } else {
                                null
                            },
                        )
                    }

                BluetoothAdapter.ACTION_STATE_CHANGED -> refreshAdapterState()
            }
        }
    }

    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasPermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Registers broadcast listeners and loads already-paired devices. Call once permissions are granted. */
    fun start() {
        if (adapter == null || receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
        refreshAdapterState()
        loadBondedDevices()
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        runCatching { adapter?.cancelDiscovery() }
        _state.update { it.copy(isScanning = false) }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        val bt = adapter ?: return
        if (!hasPermissions()) {
            setMessage("블루투스 권한이 필요합니다.")
            return
        }
        start()
        if (!bt.isEnabled) {
            _state.update { it.copy(isBluetoothOn = false, message = "차량 블루투스가 꺼져 있습니다. 먼저 켜 주세요.") }
            return
        }
        // Drop stale unpaired results so the list only shows pads that are advertising right now.
        _state.update { current ->
            current.copy(
                devices = current.devices.filter { it.pairState != BluetoothPairState.NONE },
                message = null,
            )
        }
        loadBondedDevices()
        val started = runCatching {
            if (bt.isDiscovering) bt.cancelDiscovery()
            bt.startDiscovery()
        }.getOrDefault(false)
        if (started) {
            _state.update { it.copy(isScanning = true) }
        } else {
            setMessage("검색을 시작하지 못했습니다. 차량 블루투스 설정을 확인하세요.")
        }
    }

    @SuppressLint("MissingPermission")
    fun pair(address: String) {
        val bt = adapter ?: return
        if (!hasPermissions()) {
            setMessage("블루투스 권한이 필요합니다.")
            return
        }
        val device = runCatching { bt.getRemoteDevice(address) }.getOrNull() ?: return
        runCatching { bt.cancelDiscovery() }
        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            // Already paired: just nudge the HID profile to reconnect.
            connectHidBestEffort(device)
            setMessage("이미 페어링된 기기입니다. 재연결을 시도했습니다 — 패드 전원을 켜 주세요.")
            return
        }
        val started = runCatching { device.createBond() }.getOrDefault(false)
        if (started) {
            upsert(device, forcedState = BluetoothPairState.PAIRING)
            setMessage("페어링 중... 차량 화면에 확인 창이 뜨면 승인하세요.")
        } else {
            setMessage("페어링을 시작하지 못했습니다. 패드를 페어링 모드로 두고 다시 검색하세요.")
        }
    }

    /**
     * Opens the stock Android Bluetooth settings screen, which on some DiLink firmwares still
     * allows pairing input devices even though BYD's own settings UI hides it.
     */
    fun openSystemBluetoothSettings(context: Context): Boolean {
        val candidates = listOf(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
            Intent().setComponent(
                ComponentName("com.android.settings", "com.android.settings.bluetooth.BluetoothSettings"),
            ),
            Intent().setComponent(
                ComponentName("com.android.settings", "com.android.settings.Settings\$BluetoothSettingsActivity"),
            ),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        setMessage("이 차량 펌웨어에서는 시스템 블루투스 설정 화면을 열 수 없습니다.")
        return false
    }

    private fun refreshAdapterState() {
        val enabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        _state.update { it.copy(isBluetoothOn = enabled) }
    }

    @SuppressLint("MissingPermission")
    private fun loadBondedDevices() {
        if (!hasPermissions()) return
        runCatching { adapter?.bondedDevices.orEmpty() }
            .getOrDefault(emptySet())
            .forEach { upsert(it) }
    }

    @SuppressLint("MissingPermission")
    private fun upsert(device: BluetoothDevice, forcedState: BluetoothPairState? = null) {
        val address = device.address ?: return
        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
        val bond = runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)
        val pairState = forcedState ?: when (bond) {
            BluetoothDevice.BOND_BONDED -> BluetoothPairState.PAIRED
            BluetoothDevice.BOND_BONDING -> BluetoothPairState.PAIRING
            else -> BluetoothPairState.NONE
        }
        val likelyPad = looksLikeGamepad(device, name)
        // Unnamed, unpaired devices are almost always beacons / TVs / earbuds: hide them.
        if (name == null && pairState == BluetoothPairState.NONE && !likelyPad) return

        _state.update { current ->
            val existing = current.devices.firstOrNull { it.address == address }
            val entry = BluetoothPadCandidate(
                address = address,
                name = name ?: existing?.name ?: address,
                pairState = pairState,
                looksLikeGamepad = likelyPad || existing?.looksLikeGamepad == true,
            )
            val merged = current.devices.filter { it.address != address } + entry
            current.copy(
                devices = merged.sortedWith(
                    compareByDescending<BluetoothPadCandidate> { it.looksLikeGamepad }
                        .thenByDescending { it.pairState != BluetoothPairState.NONE }
                        .thenBy { it.name.lowercase() },
                ),
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun looksLikeGamepad(device: BluetoothDevice, name: String?): Boolean {
        val btClass = runCatching { device.bluetoothClass }.getOrNull()
        if (btClass != null && btClass.majorDeviceClass == BluetoothClass.Device.Major.PERIPHERAL) {
            // Minor class bits 0x08 = gamepad, 0x04 = joystick (keyboards/mice use bits 0x40/0x80).
            val minor = btClass.deviceClass and 0x3C
            if (minor == 0x08 || minor == 0x04) return true
        }
        val lower = name?.lowercase() ?: return false
        return GAMEPAD_NAME_HINTS.any { it in lower }
    }

    /**
     * Bonding normally triggers the HID connection automatically. As a fallback, ask the
     * (hidden) HID host profile to connect explicitly; silently ignored where not permitted.
     */
    @SuppressLint("MissingPermission")
    private fun connectHidBestEffort(device: BluetoothDevice) {
        val bt = adapter ?: return
        runCatching {
            bt.getProfileProxy(
                appContext,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        runCatching {
                            proxy.javaClass
                                .getMethod("connect", BluetoothDevice::class.java)
                                .invoke(proxy, device)
                        }
                        runCatching { bt.closeProfileProxy(profile, proxy) }
                    }

                    override fun onServiceDisconnected(profile: Int) = Unit
                },
                PROFILE_HID_HOST,
            )
        }
    }

    private fun deviceFrom(intent: Intent): BluetoothDevice? =
        IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)

    private fun setMessage(message: String) {
        _state.update { it.copy(message = message) }
    }

    private companion object {
        /** BluetoothProfile.HID_HOST (hidden constant before API 33). */
        const val PROFILE_HID_HOST = 4

        val GAMEPAD_NAME_HINTS = listOf(
            "controller", "gamepad", "game pad", "joystick", "joy-con", "joycon",
            "xbox", "dualsense", "dualshock", "wireless controller", "pro controller",
            "8bitdo", "gamesir", "ipega", "flydigi", "betop", "gulikit", "stadia",
            "luna", "shield", "steelseries", "nimbus", "razer", "backbone", "kishi",
            "패드", "조이",
        )
    }
}
