package com.sealion.retrohub

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sealion.retrohub.data.controller.ConnectedGamepadInfo
import com.sealion.retrohub.data.controller.ControllerSettingsRepository
import com.sealion.retrohub.data.controller.GamepadBridgeAccessibilityService
import com.sealion.retrohub.data.controller.GamepadDetector
import com.sealion.retrohub.data.controller.GamepadKeyNormalizer
import com.sealion.retrohub.data.server.PhoneBridgeManager
import com.sealion.retrohub.data.server.PhoneBridgeService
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
import kotlin.math.abs

/**
 * Native Android Smartphone Controller Bridge Activity.
 *
 * Supports two seamless usage styles:
 *  1) Daily Phone (Background Bridge Mode): Uses PhoneBridgeService + AccessibilityService
 *     so pairing stays alive continuously and gamepad buttons forward to BYD Sealion 7 even
 *     while using KakaoTalk/YouTube or with the screen off.
 *  2) Spare Phone / Analog-Stick Mode (OLED Black-Screen Lock): Dims the display to pure black
 *     with minimal brightness while capturing 100% of KeyEvents + MotionEvents (analog sticks & HAT D-pad).
 */
class PhoneControllerActivity : ComponentActivity() {

    private var inputManager: InputManager? = null

    private var connectedPads by mutableStateOf<List<ConnectedGamepadInfo>>(emptyList())
    private var carAddressInput by mutableStateOf("")
    private var stickToDpad by mutableStateOf(true)
    private var isBlackScreenMode by mutableStateOf(false)
    private var isAccessibilityEnabledInSettings by mutableStateOf(false)

    private val hatState = mutableMapOf(
        KeyEvent.KEYCODE_DPAD_UP to false,
        KeyEvent.KEYCODE_DPAD_DOWN to false,
        KeyEvent.KEYCODE_DPAD_LEFT to false,
        KeyEvent.KEYCODE_DPAD_RIGHT to false,
    )
    private var prevL2 = false
    private var prevR2 = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // Start foreground service regardless; notification simply becomes visible when granted.
        PhoneBridgeService.start(this)
    }

    private val qrScannerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val qrPayload = result.data?.getStringExtra(QrScannerActivity.EXTRA_QR_CONTENT).orEmpty()
            if (qrPayload.isNotBlank()) {
                PhoneBridgeManager.isEditingAddress = false
                PhoneBridgeManager.connectFromQrPayload(qrPayload) { resolved ->
                    runOnUiThread { carAddressInput = resolved }
                }
            }
        }
    }

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshPads()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshPads()
        override fun onInputDeviceChanged(deviceId: Int) = refreshPads()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Never run the car server on the smartphone acting as a controller client.
        WifiGamepadServer.stop()

        PhoneBridgeManager.init(this)
        carAddressInput = PhoneBridgeManager.sessionState.value.savedCarAddress

        // If launched via sealionhub://pair?... QR deep link, pair immediately!
        val launchedWithDeepLink = handlePairingDeepLink(intent)

        inputManager = getSystemService(Context.INPUT_SERVICE) as? InputManager
        refreshPads()
        inputManager?.registerInputDeviceListener(inputDeviceListener, null)

        setContent {
            SealionRetroHubTheme {
                val bridgeState by PhoneBridgeManager.client.state.collectAsStateWithLifecycle()
                val sessionState by PhoneBridgeManager.sessionState.collectAsStateWithLifecycle()

                // Keep text box synced when auto-discovery finds a new car address
                LaunchedEffect(sessionState.savedCarAddress) {
                    if (!PhoneBridgeManager.isEditingAddress && sessionState.savedCarAddress.isNotBlank()) {
                        carAddressInput = sessionState.savedCarAddress
                    }
                }

                // Start persistent auto-discovery + auto-reconnect on open (unless deep link already triggered connect)
                LaunchedEffect(Unit) {
                    if (!launchedWithDeepLink) {
                        PhoneBridgeManager.startAutoDiscoveryAndConnect()
                    }
                }

                if (isBlackScreenMode) {
                    BlackScreenLockOverlay(
                        isConnected = bridgeState.isConnected,
                        targetAddress = bridgeState.targetAddress,
                        playerPort = bridgeState.playerPort,
                        pingMs = bridgeState.pingMs,
                        onUnlock = { setBlackScreen(false) },
                    )
                } else {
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
                                        text = "📱 스마트폰 발신 모드 (컨트롤러 중계)",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "차량 [수신 모드] QR 스캔 → 8BitDo·M9-HD 즉시 연결",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }
                            }

                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SurfaceBorder),
                                modifier = Modifier.clickable {
                                    if (sessionState.isBackgroundModeEnabled) {
                                        // Keep background bridge running and simply return to home/previous screen
                                        moveTaskToBack(true)
                                    } else {
                                        finish()
                                    }
                                },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "닫기",
                                        tint = ErrorCoral,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = if (sessionState.isBackgroundModeEnabled) "숨기기" else "나가기",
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
                                        modifier = Modifier.weight(1f),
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
                                            text = if (bridgeState.isUdpActive) {
                                                "${bridgeState.pingMs}ms · UDP 고속"
                                            } else {
                                                "${bridgeState.pingMs}ms"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = PrimaryCyan,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }

                                // Primary one-tap QR Scanner button (most reliable pairing method!)
                                ActionChipButton(
                                    label = "📷 씨라이언 7 QR 스캔해서 바로 연결 (추천)",
                                    icon = Icons.Rounded.QrCodeScanner,
                                    accent = SuccessMint,
                                    onClick = {
                                        PhoneBridgeManager.isEditingAddress = false
                                        qrScannerLauncher.launch(QrScannerActivity.createIntent(this@PhoneControllerActivity))
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                // Car IP + Auto-discover + Connect
                                OutlinedTextField(
                                    value = carAddressInput,
                                    onValueChange = {
                                        PhoneBridgeManager.isEditingAddress = true
                                        carAddressInput = it
                                    },
                                    label = { Text("씨라이언 7 주소 (자동 검색됨 · 예: 192.168.43.128:8090)") },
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
                                            PhoneBridgeManager.isEditingAddress = false
                                            PhoneBridgeManager.triggerManualDiscovery { addr ->
                                                carAddressInput = addr
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    ActionChipButton(
                                        label = if (bridgeState.isConnected) "다시 연결" else "수동 연결",
                                        icon = Icons.Rounded.Link,
                                        accent = SuccessMint,
                                        onClick = {
                                            PhoneBridgeManager.isEditingAddress = false
                                            PhoneBridgeManager.connectFromAddressText(carAddressInput)
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        // Background Persistent Bridge & OLED Black-Screen Card
                        val a11yActive = sessionState.isAccessibilityServiceRunning || isAccessibilityEnabledInSettings
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(
                                1.5.dp,
                                if (sessionState.isBackgroundModeEnabled) SuccessMint else SurfaceBorder,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "백그라운드 유지 · 화면 절전 모드",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PrimaryCyan,
                                    fontWeight = FontWeight.Bold,
                                )

                                // Background persistent connection toggle
                                Surface(
                                    color = BackgroundDark,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (sessionState.isBackgroundModeEnabled) SuccessMint else SurfaceBorder,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "백그라운드 페어링 지속 (다른 앱 사용 가능)",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = TextPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = if (sessionState.isBackgroundModeEnabled) {
                                                    "앱을 내려도 차량 연결이 자동 유지·재연결됩니다."
                                                } else {
                                                    "켜면 홈으로 나가 다른 앱을 쓰거나 화면을 꺼도 연결이 유지됩니다."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary,
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Switch(
                                            checked = sessionState.isBackgroundModeEnabled,
                                            onCheckedChange = { enable ->
                                                if (enable) {
                                                    enableBackgroundService()
                                                } else {
                                                    PhoneBridgeService.stop(this@PhoneControllerActivity)
                                                    PhoneBridgeManager.setBackgroundModeEnabled(false)
                                                }
                                            },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = BackgroundDark,
                                                checkedTrackColor = SuccessMint,
                                            ),
                                        )
                                    }
                                }

                                // Accessibility Service status & one-tap setup button
                                Surface(
                                    color = if (a11yActive) SuccessMint.copy(alpha = 0.12f) else BackgroundDark,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (a11yActive) SuccessMint else Color(0xFFFFA726),
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.AccessibilityNew,
                                                contentDescription = null,
                                                tint = if (a11yActive) SuccessMint else Color(0xFFFFA726),
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Text(
                                                text = if (a11yActive) {
                                                    "접근성 백그라운드 키 중계: 활성됨"
                                                } else {
                                                    "접근성 백그라운드 키 중계: 꺼짐 (다른 앱 사용 시 켜기)"
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (a11yActive) SuccessMint else TextPrimary,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        Text(
                                            text = if (a11yActive) {
                                                "이제 홈으로 나가 카톡·유튜브를 쓰셔도 게임패드 버튼이 다른 앱을 건드리지 않고 씨라이언 7로만 전송됩니다."
                                            } else {
                                                "설정 → 설치된 앱 → '씨라이언 7 무선 패드 백그라운드 중계'를 켜면 폰으로 다른 앱을 쓰면서 패드를 중계할 수 있습니다."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                        )
                                        if (!a11yActive) {
                                            ActionChipButton(
                                                label = "접근성 설정 열기",
                                                icon = Icons.Rounded.AccessibilityNew,
                                                accent = Color(0xFFFFA726),
                                                onClick = { openAccessibilitySettings() },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }

                                // OLED Black-screen power saving lock mode (great for spare phone / analog sticks)
                                ActionChipButton(
                                    label = "OLED 절전 블랙스크린 모드 (공폰 · 스틱 추천)",
                                    icon = Icons.Rounded.DarkMode,
                                    accent = PrimaryCyan,
                                    onClick = { setBlackScreen(true) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "※ 블랙스크린 모드는 화면을 완전히 어둡게 잠그고 아날로그 스틱·모든 버튼을 100% 중계합니다. 차에 공폰을 두고 쓰거나 스틱 게임에 최적입니다.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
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
                                                .clickable { PhoneBridgeManager.client.setPlayerPort(port) },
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

                        // Paired Physical Gamepad Status (Live input display is OFF by default)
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

                                // Optional live input indicator toggle (OFF by default to keep screen clean)
                                Surface(
                                    color = BackgroundDark,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, SurfaceBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            PhoneBridgeManager.setShowLiveInput(!sessionState.showLiveInput)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (sessionState.showLiveInput) {
                                                "실시간 입력 표시: ${sessionState.lastPressedLabel}"
                                            } else {
                                                "실시간 키 입력 표시: OFF (탭하여 테스트 켜기)"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (sessionState.showLiveInput) FocusCyan else TextSecondary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePairingDeepLink(intent)
    }

    private fun handlePairingDeepLink(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme.equals("sealionhub", ignoreCase = true) &&
            data.host.equals("pair", ignoreCase = true)
        ) {
            PhoneBridgeManager.isEditingAddress = false
            return PhoneBridgeManager.connectFromQrPayload(data.toString()) { resolved ->
                runOnUiThread { carAddressInput = resolved }
            }
        }
        return false
    }

    override fun onResume() {
        super.onResume()
        PhoneBridgeManager.isActivityInForeground = true
        isAccessibilityEnabledInSettings = isAccessibilityServiceEnabled()
        refreshPads()
        PhoneBridgeManager.ensureAutoReconnectLoop()
    }

    override fun onPause() {
        PhoneBridgeManager.isActivityInForeground = false
        super.onPause()
    }

    override fun onDestroy() {
        PhoneBridgeManager.isActivityInForeground = false
        inputManager?.unregisterInputDeviceListener(inputDeviceListener)
        // Keep the connection alive if Background Bridge Mode is active!
        if (!PhoneBridgeManager.sessionState.value.isBackgroundModeEnabled) {
            PhoneBridgeManager.stopSession()
        }
        super.onDestroy()
    }

    private fun enableBackgroundService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        PhoneBridgeService.start(this)
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, GamepadBridgeAccessibilityService::class.java)
            .flattenToString()
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun setBlackScreen(enabled: Boolean) {
        isBlackScreenMode = enabled
        val params = window.attributes
        params.screenBrightness = if (enabled) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = params
    }

    private fun refreshPads() {
        val pads = GamepadDetector.getConnectedGamepads(this)
        connectedPads = pads
        val firstName = pads.firstOrNull()?.name
        if (!firstName.isNullOrBlank()) {
            PhoneBridgeManager.client.updateGamepadName(firstName)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val fromController = GamepadKeyNormalizer.isFromExternalController(event.device)

        // Never intercept soft keyboard typing while user is editing the IP text box
        if (PhoneBridgeManager.isEditingAddress && !fromController) {
            return super.dispatchKeyEvent(event)
        }

        // Allow volume buttons normally
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event)
        }

        val normalizedCode = GamepadKeyNormalizer.normalizeGamepadKeyCode(code, fromController)
        if (normalizedCode != null) {
            if (event.repeatCount == 0) {
                val isDown = event.action == KeyEvent.ACTION_DOWN
                PhoneBridgeManager.sendKey(normalizedCode, isDown)
                if (isDown) {
                    PhoneBridgeManager.recordPressedLabel(
                        "${ControllerSettingsRepository.formatKeyCodeName(normalizedCode)} 눌림",
                    )
                }
            }
            return true // Consumed: prevents Android from navigating the phone or pressing Back!
        }

        // If any other unknown button came from an external gamepad, still consume it
        if (fromController) {
            return true
        }

        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!GamepadKeyNormalizer.isFromExternalController(event.device)) {
            return super.dispatchGenericMotionEvent(event)
        }

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val lx = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_X))
        val ly = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_Y))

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
            PhoneBridgeManager.sendKey(KeyEvent.KEYCODE_BUTTON_L2, l2Now)
        }
        val r2Now = rTrigger > 0.45f
        if (r2Now != prevR2) {
            prevR2 = r2Now
            PhoneBridgeManager.sendKey(KeyEvent.KEYCODE_BUTTON_R2, r2Now)
        }

        PhoneBridgeManager.sendMotion(WifiGamepadServer.MOTION_SOURCE_ANALOG_LEFT, lx, ly)
        if (rx != 0f || ry != 0f) {
            PhoneBridgeManager.sendMotion(WifiGamepadServer.MOTION_SOURCE_ANALOG_RIGHT, rx, ry)
        }
        return true
    }

    private fun updateHatKey(keyCode: Int, pressed: Boolean) {
        if (hatState[keyCode] != pressed) {
            hatState[keyCode] = pressed
            PhoneBridgeManager.sendKey(keyCode, pressed)
            if (pressed) {
                PhoneBridgeManager.recordPressedLabel(
                    "${ControllerSettingsRepository.formatKeyCodeName(keyCode)} 이동",
                )
            }
        }
    }

    private fun applyDeadzone(v: Float): Float = if (abs(v) < 0.18f) 0f else v.coerceIn(-1f, 1f)

    companion object {
        fun createIntent(context: Context): Intent =
            Intent(context, PhoneControllerActivity::class.java)
    }
}

@Composable
private fun BlackScreenLockOverlay(
    isConnected: Boolean,
    targetAddress: String,
    playerPort: Int,
    pingMs: Int?,
    onUnlock: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onUnlock() })
            }
            .padding(24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PhonelinkLock,
                contentDescription = null,
                tint = if (isConnected) SuccessMint.copy(alpha = 0.45f) else Color(0xFFFFA726).copy(alpha = 0.45f),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (isConnected) {
                    "연결됨 (${playerPort + 1}P · ${pingMs ?: "-"}ms · $targetAddress) · 화면 2번 탭하여 해제"
                } else {
                    "씨라이언 7 자동 연결 대기 중 · 화면 2번 탭하여 해제"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.28f),
            )
        }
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
