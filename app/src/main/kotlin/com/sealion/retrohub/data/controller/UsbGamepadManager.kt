package com.sealion.retrohub.data.controller

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

enum class UsbGamepadProtocol(val label: String) {
    XINPUT_360("XInput (Xbox 360 / 2.4GHz)"),
    XINPUT_ONE("Xbox One (GIP)"),
    GENERIC_HID("USB HID (D-Input)"),
    UNKNOWN("기타 USB 장치"),
}

data class UsbDeviceDiagnostic(
    val deviceId: Int,
    val displayName: String,
    val vendorId: Int,
    val productId: Int,
    val protocol: UsbGamepadProtocol,
    val hasPermission: Boolean,
    val isConnectedDirect: Boolean,
    val isGamepadCandidate: Boolean,
) {
    val vidPidHex: String
        get() = "%04X:%04X".format(vendorId, productId)
}

data class UsbDirectGamepadInfo(
    val deviceId: Int,
    val name: String,
    val protocol: UsbGamepadProtocol,
    val playerPort: Int,
)

interface UsbGamepadInputListener {
    fun onUsbKeyEvent(port: Int, keyCode: Int, action: Int)
    fun onUsbMotionEvent(port: Int, source: Int, x: Float, y: Float)
}

/**
 * Direct Android USB Host API (UsbManager) reader for BYD Sealion 7 head units
 * whose Android kernel lacks xpad / hid-playstation / generic gamepad drivers.
 *
 * Reads raw Interrupt-IN packets for XInput (Xbox 360 / Xbox One / 8BitDo / 2.4GHz dongles)
 * and standard USB HID (D-Input) controllers directly in user space.
 */
object UsbGamepadManager {

    private const val ACTION_USB_PERMISSION = "com.sealion.retrohub.USB_GAMEPAD_PERMISSION"
    private const val MAX_PLAYERS = 4

    const val MOTION_SOURCE_ANALOG_LEFT = 1
    const val MOTION_SOURCE_ANALOG_RIGHT = 2

    private val _connectedDirectPads = MutableStateFlow<List<UsbDirectGamepadInfo>>(emptyList())
    val connectedDirectPads: StateFlow<List<UsbDirectGamepadInfo>> = _connectedDirectPads.asStateFlow()

    private val _lastStatusMessage = MutableStateFlow<String?>(null)
    val lastStatusMessage: StateFlow<String?> = _lastStatusMessage.asStateFlow()

    @Volatile
    var inputListener: UsbGamepadInputListener? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeSessions = ConcurrentHashMap<Int, ActiveUsbSession>()

    @Volatile
    private var receiverRegistered = false
    private var appContext: Context? = null

    private data class ActiveUsbSession(
        val info: UsbDirectGamepadInfo,
        val connection: UsbDeviceConnection,
        val usbInterface: UsbInterface,
        val job: Job,
    )

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        UsbManager.EXTRA_DEVICE,
                        UsbDevice::class.java,
                    )
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (device != null && granted) {
                        connectDirect(context, device)
                    } else {
                        _lastStatusMessage.value = "USB 권한이 거부되었습니다. 다시 시도해 주세요."
                    }
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        UsbManager.EXTRA_DEVICE,
                        UsbDevice::class.java,
                    )
                    if (device != null) {
                        disconnectDevice(device.deviceId)
                    }
                }
            }
        }
    }

    fun ensureInitialized(context: Context) {
        if (receiverRegistered) return
        synchronized(this) {
            if (receiverRegistered) return
            val app = context.applicationContext
            appContext = app
            val filter = IntentFilter().apply {
                addAction(ACTION_USB_PERMISSION)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            ContextCompat.registerReceiver(
                app,
                usbPermissionReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    fun scanUsbDevices(context: Context): List<UsbDeviceDiagnostic> {
        ensureInitialized(context)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return emptyList()

        return usbManager.deviceList.values.map { device ->
            val detected = detectGamepadInterface(device)
            val protocol = detected?.second ?: UsbGamepadProtocol.UNKNOWN
            val displayName = listOfNotNull(
                device.manufacturerName?.trim()?.takeIf { it.isNotBlank() },
                device.productName?.trim()?.takeIf { it.isNotBlank() },
            ).joinToString(" ").ifBlank { "USB 장치 (${device.deviceName})" }

            UsbDeviceDiagnostic(
                deviceId = device.deviceId,
                displayName = displayName,
                vendorId = device.vendorId,
                productId = device.productId,
                protocol = protocol,
                hasPermission = usbManager.hasPermission(device),
                isConnectedDirect = activeSessions.containsKey(device.deviceId),
                isGamepadCandidate = detected != null,
            )
        }.sortedByDescending { it.isGamepadCandidate }
    }

    fun requestPermissionAndConnect(context: Context, deviceId: Int) {
        ensureInitialized(context)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val device = usbManager.deviceList.values.firstOrNull { it.deviceId == deviceId } ?: return

        if (usbManager.hasPermission(device)) {
            connectDirect(context, device)
            return
        }

        val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(context, device.deviceId, intent, flags)
        _lastStatusMessage.value = "USB 권한 팝업을 승인해 주세요..."
        usbManager.requestPermission(device, pi)
    }

    fun disconnectDevice(deviceId: Int) {
        val session = activeSessions.remove(deviceId) ?: return
        session.job.cancel()
        runCatching { session.connection.releaseInterface(session.usbInterface) }
        runCatching { session.connection.close() }
        publishConnectedPads()
        _lastStatusMessage.value = "${session.info.name} USB 직결 해제됨"
    }

    fun disconnectAll() {
        activeSessions.keys.toList().forEach { disconnectDevice(it) }
    }

    private fun connectDirect(context: Context, device: UsbDevice) {
        disconnectDevice(device.deviceId)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val (iface, protocol) = detectGamepadInterface(device) ?: run {
            _lastStatusMessage.value = "지원되는 게임패드 USB 인터페이스를 찾지 못했습니다."
            return
        }

        val endpoints = findInterruptEndpoints(iface)
        val inEndpoint = endpoints.first ?: run {
            _lastStatusMessage.value = "USB 입력 엔드포인트를 찾지 못했습니다."
            return
        }
        val outEndpoint = endpoints.second

        val connection = usbManager.openDevice(device) ?: run {
            _lastStatusMessage.value = "USB 장치를 열 수 없습니다."
            return
        }

        if (!connection.claimInterface(iface, true)) {
            runCatching { connection.close() }
            _lastStatusMessage.value = "USB 인터페이스 점유 실패 (다른 앱/시스템이 사용 중일 수 있습니다)."
            return
        }

        // Send Xbox One GIP power-on init packet if needed
        if (protocol == UsbGamepadProtocol.XINPUT_ONE && outEndpoint != null) {
            val initPacket = byteArrayOf(0x05, 0x20, 0x00, 0x01, 0x00)
            runCatching { connection.bulkTransfer(outEndpoint, initPacket, initPacket.size, 200) }
        }

        val port = pickFreePort()
        val label = device.productName?.trim()?.takeIf { it.isNotBlank() } ?: "USB 패드"
        val info = UsbDirectGamepadInfo(
            deviceId = device.deviceId,
            name = "$label (USB 직결)",
            protocol = protocol,
            playerPort = port,
        )

        val readJob = scope.launch {
            runReadLoop(info, connection, inEndpoint)
        }

        activeSessions[device.deviceId] = ActiveUsbSession(
            info = info,
            connection = connection,
            usbInterface = iface,
            job = readJob,
        )
        publishConnectedPads()
        _lastStatusMessage.value = "${info.name} ${port + 1}P 직결 완료!"
    }

    private fun runReadLoop(
        info: UsbDirectGamepadInfo,
        connection: UsbDeviceConnection,
        inEndpoint: UsbEndpoint,
    ) {
        val packetSize = inEndpoint.maxPacketSize.coerceIn(8, 64)
        val buffer = ByteArray(packetSize)
        val prevKeys = mutableMapOf<Int, Boolean>()
        var prevLx = 0f
        var prevLy = 0f

        while (scope.isActive && activeSessions.containsKey(info.deviceId)) {
            val len = runCatching {
                connection.bulkTransfer(inEndpoint, buffer, buffer.size, 50)
            }.getOrDefault(-1)

            if (len <= 0) continue

            val parsed = when (info.protocol) {
                UsbGamepadProtocol.XINPUT_360 -> parseXInput360(buffer, len)
                UsbGamepadProtocol.XINPUT_ONE -> parseXboxOneGip(buffer, len)
                UsbGamepadProtocol.GENERIC_HID -> parseGenericHid(buffer, len)
                UsbGamepadProtocol.UNKNOWN -> null
            } ?: continue

            for ((keyCode, pressed) in parsed.keys) {
                if (prevKeys[keyCode] != pressed) {
                    prevKeys[keyCode] = pressed
                    val action = if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
                    inputListener?.onUsbKeyEvent(info.playerPort, keyCode, action)
                }
            }

            if (abs(parsed.lx - prevLx) > 0.05f || abs(parsed.ly - prevLy) > 0.05f) {
                prevLx = parsed.lx
                prevLy = parsed.ly
                inputListener?.onUsbMotionEvent(info.playerPort, MOTION_SOURCE_ANALOG_LEFT, prevLx, prevLy)
            }
        }
    }

    private data class ParsedUsbReport(
        val keys: Map<Int, Boolean>,
        val lx: Float,
        val ly: Float,
    )

    private fun parseXInput360(buf: ByteArray, len: Int): ParsedUsbReport? {
        if (len < 14) return null
        if ((buf[0].toInt() and 0xFF) != 0x00 || (buf[1].toInt() and 0xFF) != 0x14) return null

        val b0 = buf[2].toInt() and 0xFF
        val b1 = buf[3].toInt() and 0xFF
        val lt = buf[4].toInt() and 0xFF
        val rt = buf[5].toInt() and 0xFF

        val rawLx = ((buf[7].toInt() shl 8) or (buf[6].toInt() and 0xFF)).toShort().toInt()
        val rawLy = ((buf[9].toInt() shl 8) or (buf[8].toInt() and 0xFF)).toShort().toInt()
        val lx = applyDeadzone(rawLx / 32768f)
        // XInput Y is inverted (+up), Android/Libretro Y is +down
        val ly = applyDeadzone(-rawLy / 32768f)

        val keys = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to (((b0 and 0x01) != 0) || ly < -0.45f),
            KeyEvent.KEYCODE_DPAD_DOWN to (((b0 and 0x02) != 0) || ly > 0.45f),
            KeyEvent.KEYCODE_DPAD_LEFT to (((b0 and 0x04) != 0) || lx < -0.45f),
            KeyEvent.KEYCODE_DPAD_RIGHT to (((b0 and 0x08) != 0) || lx > 0.45f),
            KeyEvent.KEYCODE_BUTTON_START to ((b0 and 0x10) != 0),
            KeyEvent.KEYCODE_BUTTON_SELECT to ((b0 and 0x20) != 0),
            KeyEvent.KEYCODE_BUTTON_THUMBL to ((b0 and 0x40) != 0),
            KeyEvent.KEYCODE_BUTTON_THUMBR to ((b0 and 0x80) != 0),
            KeyEvent.KEYCODE_BUTTON_L1 to ((b1 and 0x01) != 0),
            KeyEvent.KEYCODE_BUTTON_R1 to ((b1 and 0x02) != 0),
            KeyEvent.KEYCODE_BUTTON_A to ((b1 and 0x10) != 0),
            KeyEvent.KEYCODE_BUTTON_B to ((b1 and 0x20) != 0),
            KeyEvent.KEYCODE_BUTTON_X to ((b1 and 0x40) != 0),
            KeyEvent.KEYCODE_BUTTON_Y to ((b1 and 0x80) != 0),
            KeyEvent.KEYCODE_BUTTON_L2 to (lt > 90),
            KeyEvent.KEYCODE_BUTTON_R2 to (rt > 90),
        )
        return ParsedUsbReport(keys = keys, lx = lx, ly = ly)
    }

    private fun parseXboxOneGip(buf: ByteArray, len: Int): ParsedUsbReport? {
        if (len < 14) return null
        if ((buf[0].toInt() and 0xFF) != 0x20) return null

        val b0 = buf[4].toInt() and 0xFF
        val b1 = buf[5].toInt() and 0xFF
        val rawLx = ((buf[11].toInt() shl 8) or (buf[10].toInt() and 0xFF)).toShort().toInt()
        val rawLy = ((buf[13].toInt() shl 8) or (buf[12].toInt() and 0xFF)).toShort().toInt()
        val lx = applyDeadzone(rawLx / 32768f)
        val ly = applyDeadzone(-rawLy / 32768f)

        val keys = mapOf(
            KeyEvent.KEYCODE_BUTTON_START to ((b0 and 0x04) != 0),
            KeyEvent.KEYCODE_BUTTON_SELECT to ((b0 and 0x08) != 0),
            KeyEvent.KEYCODE_BUTTON_A to ((b0 and 0x10) != 0),
            KeyEvent.KEYCODE_BUTTON_B to ((b0 and 0x20) != 0),
            KeyEvent.KEYCODE_BUTTON_X to ((b0 and 0x40) != 0),
            KeyEvent.KEYCODE_BUTTON_Y to ((b0 and 0x80) != 0),
            KeyEvent.KEYCODE_DPAD_UP to (((b1 and 0x01) != 0) || ly < -0.45f),
            KeyEvent.KEYCODE_DPAD_DOWN to (((b1 and 0x02) != 0) || ly > 0.45f),
            KeyEvent.KEYCODE_DPAD_LEFT to (((b1 and 0x04) != 0) || lx < -0.45f),
            KeyEvent.KEYCODE_DPAD_RIGHT to (((b1 and 0x08) != 0) || lx > 0.45f),
            KeyEvent.KEYCODE_BUTTON_L1 to ((b1 and 0x10) != 0),
            KeyEvent.KEYCODE_BUTTON_R1 to ((b1 and 0x20) != 0),
        )
        return ParsedUsbReport(keys = keys, lx = lx, ly = ly)
    }

    private fun parseGenericHid(buf: ByteArray, len: Int): ParsedUsbReport? {
        if (len < 7) return null
        // Standard 8-byte USB HID gamepad layout (DragonRise / Logitech D-Input / 8BitDo D-Input)
        val rawX = (buf[0].toInt() and 0xFF) - 128
        val rawY = (buf[1].toInt() and 0xFF) - 128
        val lx = applyDeadzone(rawX / 128f)
        val ly = applyDeadzone(rawY / 128f)

        val b5 = buf[5].toInt() and 0xFF
        val b6 = buf[6].toInt() and 0xFF
        val hat = b5 and 0x0F

        val hatUp = hat == 0 || hat == 1 || hat == 7
        val hatRight = hat == 1 || hat == 2 || hat == 3
        val hatDown = hat == 3 || hat == 4 || hat == 5
        val hatLeft = hat == 5 || hat == 6 || hat == 7

        val keys = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to (hatUp || ly < -0.45f),
            KeyEvent.KEYCODE_DPAD_DOWN to (hatDown || ly > 0.45f),
            KeyEvent.KEYCODE_DPAD_LEFT to (hatLeft || lx < -0.45f),
            KeyEvent.KEYCODE_DPAD_RIGHT to (hatRight || lx > 0.45f),
            KeyEvent.KEYCODE_BUTTON_Y to ((b5 and 0x10) != 0),
            KeyEvent.KEYCODE_BUTTON_B to ((b5 and 0x20) != 0),
            KeyEvent.KEYCODE_BUTTON_A to ((b5 and 0x40) != 0),
            KeyEvent.KEYCODE_BUTTON_X to ((b5 and 0x80) != 0),
            KeyEvent.KEYCODE_BUTTON_L1 to ((b6 and 0x01) != 0),
            KeyEvent.KEYCODE_BUTTON_R1 to ((b6 and 0x02) != 0),
            KeyEvent.KEYCODE_BUTTON_L2 to ((b6 and 0x04) != 0),
            KeyEvent.KEYCODE_BUTTON_R2 to ((b6 and 0x08) != 0),
            KeyEvent.KEYCODE_BUTTON_SELECT to ((b6 and 0x10) != 0),
            KeyEvent.KEYCODE_BUTTON_START to ((b6 and 0x20) != 0),
        )
        return ParsedUsbReport(keys = keys, lx = lx, ly = ly)
    }

    private fun applyDeadzone(v: Float): Float = if (abs(v) < 0.2f) 0f else v.coerceIn(-1f, 1f)

    private fun detectGamepadInterface(device: UsbDevice): Pair<UsbInterface, UsbGamepadProtocol>? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            val cls = iface.interfaceClass
            val sub = iface.interfaceSubclass
            val proto = iface.interfaceProtocol

            // XInput (Xbox 360 / 8BitDo / 2.4GHz XInput dongle)
            if (cls == UsbConstants.USB_CLASS_VENDOR_SPEC && sub == 93 && proto == 1) {
                return iface to UsbGamepadProtocol.XINPUT_360
            }
            // Xbox One GIP
            if (cls == UsbConstants.USB_CLASS_VENDOR_SPEC && sub == 71 && proto == 208) {
                return iface to UsbGamepadProtocol.XINPUT_ONE
            }
            // Generic USB HID (exclude standard mouse=2, keyboard=1 boot protocol if possible)
            if (cls == UsbConstants.USB_CLASS_HID && proto == 0) {
                return iface to UsbGamepadProtocol.GENERIC_HID
            }
        }
        return null
    }

    private fun findInterruptEndpoints(iface: UsbInterface): Pair<UsbEndpoint?, UsbEndpoint?> {
        var inEp: UsbEndpoint? = null
        var outEp: UsbEndpoint? = null
        for (i in 0 until iface.endpointCount) {
            val ep = iface.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_INT) {
                if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) {
                    inEp = ep
                } else if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) {
                    outEp = ep
                }
            }
        }
        return inEp to outEp
    }

    private fun pickFreePort(): Int {
        val used = activeSessions.values.map { it.info.playerPort }.toSet()
        for (p in 0 until MAX_PLAYERS) {
            if (p !in used) return p
        }
        return 0
    }

    private fun publishConnectedPads() {
        _connectedDirectPads.value = activeSessions.values
            .map { it.info }
            .sortedBy { it.playerPort }
    }
}
