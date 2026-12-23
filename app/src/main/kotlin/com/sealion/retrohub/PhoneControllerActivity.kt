package com.sealion.retrohub

import android.content.Context
import android.content.Intent
import android.hardware.input.InputManager
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sealion.retrohub.data.controller.ConnectedGamepadInfo
import com.sealion.retrohub.data.controller.ControllerSettingsRepository
import com.sealion.retrohub.data.controller.GamepadDetector
import com.sealion.retrohub.data.server.WifiGamepadClient
import com.sealion.retrohub.data.server.WifiGamepadServer
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.ErrorCoral
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.FocusCyanSoft
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SealionRetroHubTheme
import com.sealion.retrohub.ui.theme.SuccessMint
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Native Android Smartphone Controller Bridge Activity.
 *
 * Install Sealion Retro Hub on your Android phone, pair any Bluetooth/USB controller to the phone,
 * and open this screen. All gamepad KeyEvents & MotionEvents are captured natively (never triggering
 * Android system navigation or Back) and streamed over local WebSocket to BYD Sealion 7 at ~5ms latency.
 */
class PhoneControllerActivity : ComponentActivity() {

    private val client = WifiGamepadClient()
    private var inputManager: InputManager? = null

    private var connectedPads by mutableStateOf<List<ConnectedGamepadInfo>>(emptyList())
    private var carAddressInput by mutableStateOf("")
    private var stickToDpad by mutableStateOf(true)
    private var lastPressedLabel by mutableStateOf("컨트롤러 버튼을 눌러 테스트해 보세요")
    private var isEditingAddress by mutableStateOf(false)

    private val hatState = mutableMapOf(
        KeyEvent.KEYCODE_DPAD_UP to false,
        KeyEvent.KEYCODE_DPAD_DOWN to false,
        KeyEvent.KEYCODE_DPAD_LEFT to false,
        KeyEvent.KEYCODE_DPAD_RIGHT to false,
    )
    private var prevL2 = false
    private var prevR2 = false

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshPads()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshPads()
        override fun onInputDeviceChanged(deviceId: Int) = refreshPads()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        carAddressInput = prefs.getString(KEY_LAST_CAR_ADDR, "").orEmpty()

        inputManager = getSystemService(Context.INPUT_SERVICE) as? InputManager
        refreshPads()
        inputManager?.registerInputDeviceListener(inputDeviceListener, null)

        setContent {
            SealionRetroHubTheme {
                val bridgeState by client.state.collectAsStateWithLifecycle()
                val uiScope = rememberCoroutineScope()

                // Auto-discover BYD Sealion 7 immediately on open
                LaunchedEffect(Unit) {
                    val discovered = client.discoverCarServer()
                    if (discovered != null) {
                        carAddressInput = discovered.addressText
                        saveLastAddress(discovered.addressText)
                        client.connect(discovered.host, discovered.port)
                    } else if (carAddressInput.isNotBlank()) {
                        connectFromAddressText(carAddressInput)
                    }
                }

                // Auto-retry: if the connection drops or the first attempt failed,
                // keep retrying (re-discovering first) so the phone reconnects on its own
                // instead of leaving the user stuck at "연결 실패".
                LaunchedEffect(bridgeState.isConnected) {
                    if (bridgeState.isConnected) return@LaunchedEffect
                    while (true) {
                        kotlinx.coroutines.delay(4000)
                        if (isEditingAddress || client.state.value.isConnected || client.state.value.isConnecting) {
                            continue
                        }
                        val discovered = client.discoverCarServer()
                        if (discovered != null) {
                            carAddressInput = discovered.addressText
                            saveLastAddress(discovered.addressText)
                            client.connect(discovered.host, discovered.port)
                        } else if (carAddressInput.isNotBlank()) {
                            connectFromAddressText(carAddressInput)
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BackgroundDark)
                        .safeDrawingPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .background(FocusCyanSoft, RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SportsEsports,
                                    contentDescription = null,
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = "스마트폰 네이티브 패드 모드",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "폰 블루투스 패드 → 씨라이언 7 직결 중계",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }

                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SurfaceBorder),
                            modifier = Modifier.clickable { finish() },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "나가기",
                                    tint = ErrorCoral,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "나가기",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary,
                                )
                            }
                        }
                    }

                    // Connection Status Card
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.5.dp,
                            if (bridgeState.isConnected) SuccessMint else PrimaryCyan,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .background(
                                                if (bridgeState.isConnected) SuccessMint else Color(0xFFFFA726),
                                                CircleShape,
                                            ),
                                    )
                                    Text(
                                        text = bridgeState.statusMessage,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (bridgeState.isConnected) SuccessMint else TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                if (bridgeState.isDiscovering || bridgeState.isConnecting) {
                                    CircularProgressIndicator(
                                        color = PrimaryCyan,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                } else if (bridgeState.pingMs != null) {
                                    Text(
                                        text = "${bridgeState.pingMs}ms",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = PrimaryCyan,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }

                            // Car IP + Auto-discover + Connect
                            OutlinedTextField(
                                value = carAddressInput,
                                onValueChange = {
                                    isEditingAddress = true
                                    carAddressInput = it
                                },
                                label = { Text("씨라이언 7 주소 (예: 192.168.43.128:8090)") },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = PrimaryCyan,
                                    unfocusedBorderColor = SurfaceBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                    focusedLabelColor = PrimaryCyan,
                                    unfocusedLabelColor = TextSecondary,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ActionChipButton(
                                    label = "차량 자동 찾기",
                                    icon = Icons.Rounded.Search,
                                    accent = PrimaryCyan,
                                    onClick = {
                                        isEditingAddress = false
                                        uiScope.launch {
                                            val found = client.discoverCarServer()
                                            if (found != null) {
                                                carAddressInput = found.addressText
                                                saveLastAddress(found.addressText)
                                                client.connect(found.host, found.port)
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                ActionChipButton(
                                    label = if (bridgeState.isConnected) "다시 연결" else "수동 연결",
                                    icon = Icons.Rounded.Link,
                                    accent = SuccessMint,
                                    onClick = {
                                        isEditingAddress = false
                                        saveLastAddress(carAddressInput)
                                        connectFromAddressText(carAddressInput)
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    // Player Port & Stick-to-Dpad Options
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SurfaceBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "플레이어 번호 선택",
                                style = MaterialTheme.typography.titleMedium,
                                color = PrimaryCyan,
                                fontWeight = FontWeight.Bold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                (0..3).forEach { port ->
                                    val selected = bridgeState.playerPort == port
                                    Surface(
                                        color = if (selected) PrimaryCyan else BackgroundDark,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, if (selected) PrimaryCyan else SurfaceBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { client.setPlayerPort(port) },
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 10.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "${port + 1}P",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (selected) BackgroundDark else TextPrimary,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            }

                            Surface(
                                color = if (stickToDpad) FocusCyanSoft else BackgroundDark,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (stickToDpad) PrimaryCyan else SurfaceBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { stickToDpad = !stickToDpad },
                            ) {
                                Text(
                                    text = if (stickToDpad) {
                                        "왼쪽 아날로그 스틱 → 십자키 자동 변환: ON"
                                    } else {
                                        "왼쪽 아날로그 스틱 → 십자키 자동 변환: OFF"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }

                    // Paired Physical Gamepad Live Status
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (connectedPads.isNotEmpty()) SuccessMint else SurfaceBorder,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (connectedPads.isNotEmpty()) {
                                    "🎮 페어링된 컨트롤러 감지됨 (${connectedPads.size}개)"
                                } else {
                                    "🎮 스마트폰에 블루투스 컨트롤러를 연결해 주세요"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = if (connectedPads.isNotEmpty()) SuccessMint else TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            connectedPads.forEach { pad ->
                                Text(
                                    text = "• ${pad.name}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextPrimary,
                                )
                            }
                            Surface(
                                color = BackgroundDark,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SurfaceBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "실시간 입력: $lastPressedLabel",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = FocusCyan,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                            Text(
                                text = "※ 이 화면이 켜져 있는 동안 컨트롤러 버튼은 스마트폰을 조작하지 않고 씨라이언 7로만 전송됩니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        inputManager?.unregisterInputDeviceListener(inputDeviceListener)
        client.disconnect()
        super.onDestroy()
    }

    private fun refreshPads() {
        val pads = GamepadDetector.getConnectedGamepads(this)
        connectedPads = pads
        val firstName = pads.firstOrNull()?.name
        if (!firstName.isNullOrBlank()) {
            client.updateGamepadName(firstName)
        }
    }

    private fun saveLastAddress(addr: String) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_CAR_ADDR, addr.trim())
            .apply()
    }

    private fun connectFromAddressText(raw: String) {
        val cleaned = raw.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
        val parts = cleaned.split(":")
        val host = parts.getOrNull(0)?.trim().orEmpty()
        val port = parts.getOrNull(1)?.toIntOrNull() ?: 8090
        client.connect(host, port)
    }

    private fun isFromExternalController(device: InputDevice?): Boolean {
        if (device == null || device.isVirtual) return false
        val src = device.sources
        if ((src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) return true
        if ((src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) return true
        if ((src and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD) return true

        // Many Bluetooth controllers (8BitDo, Sony, generic HID pads) enumerate as
        // SOURCE_KEYBOARD-only on Android. They still expose gamepad buttons via hasKeys(),
        // so treat those as controllers too - otherwise their key events leak to the phone UI
        // and the bridge never forwards anything.
        if (!device.isExternal) return false
        return device.hasKeys(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_1,
        ).any { it }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val fromController = isFromExternalController(event.device)

        // Never intercept soft keyboard typing while user is editing the IP text box
        if (isEditingAddress && !fromController) {
            return super.dispatchKeyEvent(event)
        }

        // Allow volume buttons normally
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event)
        }

        val normalizedCode = normalizeGamepadKeyCode(code, fromController)
        if (normalizedCode != null) {
            if (event.repeatCount == 0) {
                val isDown = event.action == KeyEvent.ACTION_DOWN
                client.sendKey(normalizedCode, isDown)
                if (isDown) {
                    lastPressedLabel = "${ControllerSettingsRepository.formatKeyCodeName(normalizedCode)} 눌림"
                }
            }
            return true // Consumed: prevents Android from navigating the phone or pressing Back!
        }

        // If any other unknown button came from an external gamepad, still consume it so it never manipulates the phone
        if (fromController) {
            return true
        }

        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!isFromExternalController(event.device)) {
            return super.dispatchGenericMotionEvent(event)
        }

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val lx = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_X))
        val ly = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_Y))

        // Right stick: modern pads report AXIS_RX/AXIS_RY, older ones use AXIS_Z/AXIS_RZ.
        // Prefer RX/RY and fall back to Z/RZ when RX/RY are absent, so both kinds work.
        var rawRx = event.getAxisValue(MotionEvent.AXIS_RX)
        var rawRy = event.getAxisValue(MotionEvent.AXIS_RY)
        if (rawRx == 0f && rawRy == 0f) {
            rawRx = event.getAxisValue(MotionEvent.AXIS_Z)
            rawRy = event.getAxisValue(MotionEvent.AXIS_RZ)
        }
        val rx = applyDeadzone(rawRx)
        val ry = applyDeadzone(rawRy)

        val up = hatY < -0.5f || (stickToDpad && ly < -0.45f)
        val down = hatY > 0.5f || (stickToDpad && ly > 0.45f)
        val left = hatX < -0.5f || (stickToDpad && lx < -0.45f)
        val right = hatX > 0.5f || (stickToDpad && lx > 0.45f)

        updateHatKey(KeyEvent.KEYCODE_DPAD_UP, up)
        updateHatKey(KeyEvent.KEYCODE_DPAD_DOWN, down)
        updateHatKey(KeyEvent.KEYCODE_DPAD_LEFT, left)
        updateHatKey(KeyEvent.KEYCODE_DPAD_RIGHT, right)

        // Analog triggers -> L2 / R2
        val lTrigger = maxOf(
            event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_BRAKE),
        )
        val rTrigger = maxOf(
            event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_GAS),
        )
        val l2Now = lTrigger > 0.45f
        if (l2Now != prevL2) {
            prevL2 = l2Now
            client.sendKey(KeyEvent.KEYCODE_BUTTON_L2, l2Now)
        }
        val r2Now = rTrigger > 0.45f
        if (r2Now != prevR2) {
            prevR2 = r2Now
            client.sendKey(KeyEvent.KEYCODE_BUTTON_R2, r2Now)
        }

        client.sendMotion(WifiGamepadServer.MOTION_SOURCE_ANALOG_LEFT, lx, ly)
        if (rx != 0f || ry != 0f) {
            client.sendMotion(WifiGamepadServer.MOTION_SOURCE_ANALOG_RIGHT, rx, ry)
        }
        return true
    }

    private fun updateHatKey(keyCode: Int, pressed: Boolean) {
        if (hatState[keyCode] != pressed) {
            hatState[keyCode] = pressed
            client.sendKey(keyCode, pressed)
            if (pressed) {
                lastPressedLabel = "${ControllerSettingsRepository.formatKeyCodeName(keyCode)} 이동"
            }
        }
    }

    private fun applyDeadzone(v: Float): Float = if (abs(v) < 0.18f) 0f else v.coerceIn(-1f, 1f)

    private fun normalizeGamepadKeyCode(code: Int, fromController: Boolean): Int? = when (code) {
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_X,
        KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_L1,
        KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_L2,
        KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_SELECT,
        KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_BUTTON_THUMBL,
        KeyEvent.KEYCODE_BUTTON_THUMBR -> code

        // Generic HID Bluetooth controllers that report numbered BUTTON_1..BUTTON_10
        KeyEvent.KEYCODE_BUTTON_1 -> KeyEvent.KEYCODE_BUTTON_A
        KeyEvent.KEYCODE_BUTTON_2 -> KeyEvent.KEYCODE_BUTTON_B
        KeyEvent.KEYCODE_BUTTON_3 -> KeyEvent.KEYCODE_BUTTON_X
        KeyEvent.KEYCODE_BUTTON_4 -> KeyEvent.KEYCODE_BUTTON_Y
        KeyEvent.KEYCODE_BUTTON_5 -> KeyEvent.KEYCODE_BUTTON_L1
        KeyEvent.KEYCODE_BUTTON_6 -> KeyEvent.KEYCODE_BUTTON_R1
        KeyEvent.KEYCODE_BUTTON_7 -> KeyEvent.KEYCODE_BUTTON_L2
        KeyEvent.KEYCODE_BUTTON_8 -> KeyEvent.KEYCODE_BUTTON_R2
        KeyEvent.KEYCODE_BUTTON_9 -> KeyEvent.KEYCODE_BUTTON_SELECT
        KeyEvent.KEYCODE_BUTTON_10 -> KeyEvent.KEYCODE_BUTTON_START

        // Many Bluetooth controllers map Confirm/Enter to DPAD_CENTER or ENTER, and B to BACK on Android
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER -> if (fromController) KeyEvent.KEYCODE_BUTTON_A else null
        KeyEvent.KEYCODE_BACK -> if (fromController) KeyEvent.KEYCODE_BUTTON_B else null
        else -> null
    }

    companion object {
        private const val PREFS_NAME = "sealion_phone_bridge"
        private const val KEY_LAST_CAR_ADDR = "last_car_addr"

        fun createIntent(context: Context): Intent =
            Intent(context, PhoneControllerActivity::class.java)
    }
}

@Composable
private fun ActionChipButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.5.dp, accent),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
