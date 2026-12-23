package com.sealion.retrohub

import android.content.Context
import android.content.Intent
import android.hardware.input.InputManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sealion.retrohub.data.controller.ConnectedGamepadInfo
import com.sealion.retrohub.data.controller.ControllerConfig
import com.sealion.retrohub.data.controller.ControllerSettingsRepository
import com.sealion.retrohub.data.controller.GamepadDetector
import com.sealion.retrohub.data.controller.GamepadPortManager
import com.sealion.retrohub.data.controller.InputDeviceDiagnostic
import com.sealion.retrohub.data.controller.RetroButton
import com.sealion.retrohub.data.controller.UsbDeviceDiagnostic
import com.sealion.retrohub.data.controller.UsbGamepadInputListener
import com.sealion.retrohub.data.controller.UsbGamepadManager
import com.sealion.retrohub.data.controller.VirtualPadMode
import com.sealion.retrohub.data.model.ConsoleType
import com.sealion.retrohub.data.model.RomGame
import com.sealion.retrohub.data.save.SaveSlotInfo
import com.sealion.retrohub.data.save.SaveStateManager
import com.sealion.retrohub.data.scanner.RomStoragePaths
import com.sealion.retrohub.data.server.RemoteGamepadInputListener
import com.sealion.retrohub.data.server.WifiGamepadServer
import com.sealion.retrohub.ui.components.ControllerSettingsDialog
import com.sealion.retrohub.ui.components.SaveStateDialog
import com.sealion.retrohub.ui.components.WirelessGamepadDialog
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SealionRetroHubTheme
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.ShaderConfig
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

class GamePlayActivity : ComponentActivity() {

    private var retroView: GLRetroView? = null
    private lateinit var saveManager: SaveStateManager

    private lateinit var controllerRepo: ControllerSettingsRepository
    private val portManager = GamepadPortManager()
    private var inputManager: InputManager? = null

    private var controllerConfig by mutableStateOf(ControllerConfig())
    private var connectedGamepads by mutableStateOf<List<ConnectedGamepadInfo>>(emptyList())
    private var manualHideOverride by mutableStateOf<Boolean?>(null)
    private var showControllerDialog by mutableStateOf(false)
    private var showWirelessDialog by mutableStateOf(false)
    private var showDisplayAdjustPanel by mutableStateOf(false)
    private var showSaveDialog by mutableStateOf(false)
    private var saveSlots by mutableStateOf<List<SaveSlotInfo>>(emptyList())
    private var capturingButton by mutableStateOf<RetroButton?>(null)
    private var usbDevices by mutableStateOf<List<UsbDeviceDiagnostic>>(emptyList())
    private var inputDiagnostics by mutableStateOf<List<InputDeviceDiagnostic>>(emptyList())

    private val remoteInputListener = object : RemoteGamepadInputListener {
        override fun onRemoteKeyEvent(port: Int, keyCode: Int, action: Int) {
            if (showControllerDialog || showDisplayAdjustPanel || showSaveDialog || showWirelessDialog) return
            val mapped = controllerConfig.resolveRetroKeyCode(keyCode) ?: keyCode
            retroView?.sendKeyEvent(action, mapped, port)
        }

        override fun onRemoteMotionEvent(port: Int, source: Int, x: Float, y: Float) {
            if (showControllerDialog || showDisplayAdjustPanel || showSaveDialog || showWirelessDialog) return
            val retroSource = when (source) {
                WifiGamepadServer.MOTION_SOURCE_DPAD -> GLRetroView.MOTION_SOURCE_DPAD
                WifiGamepadServer.MOTION_SOURCE_ANALOG_RIGHT -> GLRetroView.MOTION_SOURCE_ANALOG_RIGHT
                else -> GLRetroView.MOTION_SOURCE_ANALOG_LEFT
            }
            retroView?.sendMotionEvent(retroSource, x, y, port)
        }
    }

    private val usbDirectInputListener = object : UsbGamepadInputListener {
        override fun onUsbKeyEvent(port: Int, keyCode: Int, action: Int) {
            if (showControllerDialog || showDisplayAdjustPanel || showSaveDialog || showWirelessDialog) return
            val mapped = controllerConfig.resolveRetroKeyCode(keyCode) ?: keyCode
            retroView?.sendKeyEvent(action, mapped, port)
        }

        override fun onUsbMotionEvent(port: Int, source: Int, x: Float, y: Float) {
            if (showControllerDialog || showDisplayAdjustPanel || showSaveDialog || showWirelessDialog) return
            val retroSource = when (source) {
                UsbGamepadManager.MOTION_SOURCE_ANALOG_RIGHT -> GLRetroView.MOTION_SOURCE_ANALOG_RIGHT
                else -> GLRetroView.MOTION_SOURCE_ANALOG_LEFT
            }
            retroView?.sendMotionEvent(retroSource, x, y, port)
        }
    }

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshConnectedGamepads()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshConnectedGamepads()
        override fun onInputDeviceChanged(deviceId: Int) = refreshConnectedGamepads()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Intentionally NOT calling enableEdgeToEdge() so BYD DiLink top status bar
        // and bottom climate dock do not overlap the game viewport.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        controllerRepo = ControllerSettingsRepository(this)
        controllerConfig = controllerRepo.loadConfig()
        inputManager = getSystemService(Context.INPUT_SERVICE) as? InputManager
        refreshConnectedGamepads()
        inputManager?.registerInputDeviceListener(inputDeviceListener, null)

        val romPath = intent.getStringExtra(EXTRA_ROM_PATH).orEmpty()
        val gameTitle = intent.getStringExtra(EXTRA_GAME_TITLE).orEmpty()
        val consoleName = intent.getStringExtra(EXTRA_CONSOLE_NAME).orEmpty()
        val consoleType = ConsoleType.entries.firstOrNull { it.name == consoleName }

        if (romPath.isBlank() || consoleType == null) {
            Toast.makeText(this, "실행할 게임 정보가 올바르지 않습니다.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val coreFile = File(applicationInfo.nativeLibraryDir, "lib${consoleType.coreFileName}")
        if (!coreFile.exists()) {
            Toast.makeText(this, "내장 코어를 찾을 수 없습니다: ${coreFile.name}", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val biosDir = RomStoragePaths.biosDir(this)
        val savesDir = RomStoragePaths.savesDir(this)
        saveManager = SaveStateManager(this, romPath)
        saveSlots = saveManager.listSlots()

        val data = GLRetroViewData(this).apply {
            coreFilePath = coreFile.absolutePath
            gameFilePath = romPath
            systemDirectory = biosDir.absolutePath
            savesDirectory = savesDir.absolutePath
            shader = ShaderConfig.Default
            preferLowLatencyAudio = true
        }

        val createdRetroView = GLRetroView(this, data)
        lifecycle.addObserver(createdRetroView)
        retroView = createdRetroView

        setContent {
            SealionRetroHubTheme {
                val wifiServerState by WifiGamepadServer.state.collectAsStateWithLifecycle()
                val usbDirectPads by UsbGamepadManager.connectedDirectPads.collectAsStateWithLifecycle()
                val usbStatusMessage by UsbGamepadManager.lastStatusMessage.collectAsStateWithLifecycle()

                val totalConnectedPads = connectedGamepads.size +
                    wifiServerState.connectedClients.size +
                    usbDirectPads.size
                val defaultShowPad = when (controllerConfig.virtualPadMode) {
                    VirtualPadMode.AUTO -> totalConnectedPads == 0
                    VirtualPadMode.ALWAYS_OFF -> false
                    VirtualPadMode.ALWAYS_ON -> true
                }
                val showTouchPad = manualHideOverride ?: defaultShowPad
                var showHudExpanded by remember { mutableStateOf(true) }

                // Auto-collapse top HUD bar after 4s so it never blocks the top of the game screen
                LaunchedEffect(showHudExpanded, showDisplayAdjustPanel, showControllerDialog, showSaveDialog, showWirelessDialog) {
                    if (showHudExpanded && !showDisplayAdjustPanel && !showControllerDialog && !showSaveDialog && !showWirelessDialog) {
                        delay(4000)
                        showHudExpanded = false
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .systemBarsPadding(),
                ) {
                    // Game viewport framed safely inside system bars + user top/bottom margins + scale
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = controllerConfig.topMarginDp.dp,
                                bottom = controllerConfig.bottomMarginDp.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val scaleFraction = (controllerConfig.screenScalePercent / 100f).coerceIn(0.7f, 1f)
                        AndroidView(
                            factory = { createdRetroView },
                            modifier = Modifier.fillMaxSize(scaleFraction),
                        )
                    }

                    // Top floating HUD bar (auto-hides to a compact corner menu button)
                    if (showHudExpanded) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .align(Alignment.TopCenter),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = SurfaceDark.copy(alpha = 0.78f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SurfaceBorder.copy(alpha = 0.7f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = consoleType.badgeLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PrimaryCyan,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = gameTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (totalConnectedPads >= 1) {
                                        Text(
                                            text = "· ${totalConnectedPads}P 연결됨",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color(0xFF10B981),
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HudActionChip(
                                    icon = Icons.Rounded.AspectRatio,
                                    label = "화면 맞춤",
                                    onClick = { showDisplayAdjustPanel = !showDisplayAdjustPanel },
                                )
                                HudActionChip(
                                    icon = Icons.Rounded.Save,
                                    label = "빠른 저장",
                                    onClick = { performSaveToSlot(SaveStateManager.QUICK_SAVE_SLOT_ID) },
                                )
                                HudActionChip(
                                    icon = Icons.Rounded.Restore,
                                    label = "세이브 슬롯",
                                    onClick = {
                                        saveSlots = saveManager.listSlots()
                                        showSaveDialog = true
                                    },
                                )
                                HudActionChip(
                                    icon = Icons.Rounded.Gamepad,
                                    label = if (showTouchPad) "패드 숨김" else "패드 표시",
                                    onClick = { manualHideOverride = !showTouchPad },
                                )
                                HudActionChip(
                                    icon = Icons.Rounded.PhonelinkSetup,
                                    label = if (wifiServerState.connectedClients.isNotEmpty() || usbDirectPads.isNotEmpty()) {
                                        "무선·USB (${wifiServerState.connectedClients.size + usbDirectPads.size}P)"
                                    } else {
                                        "무선·USB 패드"
                                    },
                                    tint = if (wifiServerState.connectedClients.isNotEmpty() || usbDirectPads.isNotEmpty()) {
                                        Color(0xFF10B981)
                                    } else {
                                        PrimaryCyan
                                    },
                                    onClick = {
                                        if (!WifiGamepadServer.state.value.isRunning) {
                                            WifiGamepadServer.start()
                                        }
                                        refreshUsbDiagnostics()
                                        showWirelessDialog = true
                                    },
                                )
                                HudActionChip(
                                    icon = Icons.Rounded.Tune,
                                    label = "키맵핑",
                                    onClick = { showControllerDialog = true },
                                )
                                HudActionChip(
                                    icon = Icons.Rounded.Close,
                                    label = "종료",
                                    tint = Color(0xFFFF5A5F),
                                    onClick = { finish() },
                                )
                            }
                        }
                    } else {
                        Surface(
                            color = SurfaceDark.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SurfaceBorder.copy(alpha = 0.55f)),
                            onClick = { showHudExpanded = true },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Menu,
                                    contentDescription = "메뉴 열기",
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "메뉴",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                )
                            }
                        }
                    }

                    // Live Screen Framing / Safe-Area Adjustment Overlay
                    if (showDisplayAdjustPanel) {
                        DisplaySafeAreaOverlay(
                            topMarginDp = controllerConfig.topMarginDp,
                            bottomMarginDp = controllerConfig.bottomMarginDp,
                            scalePercent = controllerConfig.screenScalePercent,
                            onUpdate = { topDp, bottomDp, scale ->
                                controllerConfig = controllerRepo.saveDisplayMargins(topDp, bottomDp, scale)
                            },
                            onClose = { showDisplayAdjustPanel = false },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(16.dp),
                        )
                    }

                    // Semi-transparent virtual touch controller
                    if (showTouchPad && !showDisplayAdjustPanel) {
                        TouchControllerOverlay(
                            onKey = { action, keyCode ->
                                retroView?.sendKeyEvent(action, keyCode, 0)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 18.dp, vertical = 18.dp),
                        )
                    }

                    if (showSaveDialog) {
                        SaveStateDialog(
                            gameTitle = gameTitle,
                            slots = saveSlots,
                            onSaveToSlot = { slotId ->
                                performSaveToSlot(slotId)
                                saveSlots = saveManager.listSlots()
                            },
                            onLoadFromSlot = { slotId ->
                                performLoadFromSlot(slotId)
                                showSaveDialog = false
                            },
                            onDeleteSlot = { slotId ->
                                saveManager.deleteSlot(slotId)
                                saveSlots = saveManager.listSlots()
                            },
                            onDismiss = { showSaveDialog = false },
                        )
                    }

                    if (showWirelessDialog) {
                        WirelessGamepadDialog(
                            serverState = wifiServerState,
                            usbDevices = usbDevices,
                            inputDiagnostics = inputDiagnostics,
                            usbStatusMessage = usbStatusMessage,
                            onStartWifiServer = { WifiGamepadServer.start() },
                            onStopWifiServer = { WifiGamepadServer.stop() },
                            onRefreshUsb = { refreshUsbDiagnostics() },
                            onConnectUsbDevice = { deviceId ->
                                UsbGamepadManager.requestPermissionAndConnect(this@GamePlayActivity, deviceId)
                                refreshUsbDiagnostics()
                            },
                            onDisconnectUsbDevice = { deviceId ->
                                UsbGamepadManager.disconnectDevice(deviceId)
                                refreshUsbDiagnostics()
                            },
                            onDismiss = { showWirelessDialog = false },
                        )
                    }

                    if (showControllerDialog) {
                        ControllerSettingsDialog(
                            config = controllerConfig,
                            connectedGamepads = connectedGamepads,
                            capturingButton = capturingButton,
                            onStartCapture = { button -> capturingButton = button },
                            onCancelCapture = { capturingButton = null },
                            onKeyCaptured = { button, physicalKeyCode ->
                                controllerConfig = controllerRepo.saveKeyMapping(button, physicalKeyCode)
                                capturingButton = null
                            },
                            onSelectVirtualPadMode = { mode ->
                                controllerConfig = controllerRepo.saveVirtualPadMode(mode)
                                manualHideOverride = null
                            },
                            onResetDefaults = {
                                controllerConfig = controllerRepo.resetDefaults()
                                manualHideOverride = null
                                capturingButton = null
                            },
                            onSwapPlayers = {
                                connectedGamepads = portManager.swapPlayer1And2(
                                    GamepadDetector.getConnectedGamepads(this@GamePlayActivity)
                                )
                            },
                            onDismiss = {
                                capturingButton = null
                                showControllerDialog = false
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        UsbGamepadManager.ensureInitialized(this)
        WifiGamepadServer.inputListener = remoteInputListener
        UsbGamepadManager.inputListener = usbDirectInputListener
    }

    override fun onPause() {
        if (WifiGamepadServer.inputListener === remoteInputListener) {
            WifiGamepadServer.inputListener = null
        }
        if (UsbGamepadManager.inputListener === usbDirectInputListener) {
            UsbGamepadManager.inputListener = null
        }
        // Automatically save current game state when exiting or parking/switching apps
        performAutoSaveSilently()
        super.onPause()
    }

    override fun onDestroy() {
        inputManager?.unregisterInputDeviceListener(inputDeviceListener)
        super.onDestroy()
    }

    private fun refreshConnectedGamepads() {
        connectedGamepads = portManager.syncWithConnected(
            GamepadDetector.getConnectedGamepads(this)
        )
    }

    private fun refreshUsbDiagnostics() {
        usbDevices = UsbGamepadManager.scanUsbDevices(this)
        inputDiagnostics = GamepadDetector.getInputDiagnostics(this)
    }

    private fun performAutoSaveSilently() {
        if (!::saveManager.isInitialized) return
        runCatching {
            val state = retroView?.serializeState()
            if (state != null && state.isNotEmpty()) {
                saveManager.saveSlot(SaveStateManager.AUTO_SLOT_ID, state)
            }
        }
    }

    private fun performSaveToSlot(slotId: Int) {
        runCatching {
            val state = retroView?.serializeState()
            if (state != null && state.isNotEmpty() && saveManager.saveSlot(slotId, state)) {
                val label = if (slotId == SaveStateManager.AUTO_SLOT_ID) "자동 저장" else "슬롯 $slotId"
                Toast.makeText(this, "$label 에 영구 저장되었습니다.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "상태 저장 실패", Toast.LENGTH_SHORT).show()
            }
        }.onFailure {
            Toast.makeText(this, "상태 저장 실패", Toast.LENGTH_SHORT).show()
        }
    }

    private fun performLoadFromSlot(slotId: Int) {
        val saved = saveManager.loadSlot(slotId)
        if (saved == null) {
            Toast.makeText(this, "해당 슬롯에 저장된 데이터가 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            retroView?.unserializeState(saved)
            val label = if (slotId == SaveStateManager.AUTO_SLOT_ID) "자동 저장" else "슬롯 $slotId"
            Toast.makeText(this, "$label 에서 이어하기 완료!", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "불러오기 실패", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode

        val targetCapture = capturingButton
        if (showControllerDialog && targetCapture != null) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (code == KeyEvent.KEYCODE_BACK) {
                    capturingButton = null
                } else if (code != KeyEvent.KEYCODE_UNKNOWN) {
                    controllerConfig = controllerRepo.saveKeyMapping(targetCapture, code)
                    capturingButton = null
                }
            }
            return true
        }

        if (showControllerDialog || showDisplayAdjustPanel || showSaveDialog || showWirelessDialog) {
            return super.dispatchKeyEvent(event)
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            return super.dispatchKeyEvent(event)
        }

        val port = portManager.resolvePort(event.deviceId)

        val mappedRetroCode = controllerConfig.resolveRetroKeyCode(code)
        if (mappedRetroCode != null) {
            retroView?.sendKeyEvent(event.action, mappedRetroCode, port)
            return true
        }

        if (code in FALLBACK_GAMEPAD_KEYCODES) {
            retroView?.sendKeyEvent(event.action, code, port)
            return true
        }

        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (showControllerDialog || showDisplayAdjustPanel || showSaveDialog || showWirelessDialog) {
            return super.dispatchGenericMotionEvent(event)
        }
        val rv = retroView ?: return super.dispatchGenericMotionEvent(event)
        val port = portManager.resolvePort(event.deviceId)
        rv.sendMotionEvent(
            GLRetroView.MOTION_SOURCE_DPAD,
            event.getAxisValue(MotionEvent.AXIS_HAT_X),
            event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            port,
        )
        rv.sendMotionEvent(
            GLRetroView.MOTION_SOURCE_ANALOG_LEFT,
            event.getAxisValue(MotionEvent.AXIS_X),
            event.getAxisValue(MotionEvent.AXIS_Y),
            port,
        )
        rv.sendMotionEvent(
            GLRetroView.MOTION_SOURCE_ANALOG_RIGHT,
            event.getAxisValue(MotionEvent.AXIS_Z),
            event.getAxisValue(MotionEvent.AXIS_RZ),
            port,
        )
        return true
    }

    companion object {
        private const val EXTRA_ROM_PATH = "extra_rom_path"
        private const val EXTRA_GAME_TITLE = "extra_game_title"
        private const val EXTRA_CONSOLE_NAME = "extra_console_name"

        private val FALLBACK_GAMEPAD_KEYCODES = setOf(
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_THUMBR,
        )

        fun createIntent(context: Context, game: RomGame): Intent =
            Intent(context, GamePlayActivity::class.java).apply {
                putExtra(EXTRA_ROM_PATH, game.romPath)
                putExtra(EXTRA_GAME_TITLE, game.title)
                putExtra(EXTRA_CONSOLE_NAME, game.consoleType.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
    }
}

@Composable
private fun DisplaySafeAreaOverlay(
    topMarginDp: Int,
    bottomMarginDp: Int,
    scalePercent: Int,
    onUpdate: (topDp: Int, bottomDp: Int, scalePercent: Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = SurfaceDark.copy(alpha = 0.92f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.5.dp, PrimaryCyan),
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "차량 화면 맞춤 (실시간 반영 · 자동 저장)",
                    style = MaterialTheme.typography.titleMedium,
                    color = PrimaryCyan,
                    fontWeight = FontWeight.Bold,
                )
                HudActionChip(
                    icon = Icons.Rounded.Close,
                    label = "완료",
                    onClick = onClose,
                )
            }

            // Quick presets for BYD DiLink top/bottom bars
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PresetChip("기본 (0)", modifier = Modifier.weight(1f)) {
                    onUpdate(0, 0, 100)
                }
                PresetChip("BYD 추천", modifier = Modifier.weight(1f)) {
                    onUpdate(40, 72, 100)
                }
                PresetChip("넓은 여백", modifier = Modifier.weight(1f)) {
                    onUpdate(64, 104, 100)
                }
                PresetChip("85% 축소", modifier = Modifier.weight(1f)) {
                    onUpdate(24, 48, 85)
                }
            }

            MarginSliderRow(
                label = "상단 여백 (상태바 회피): ${topMarginDp}dp",
                value = topMarginDp.toFloat(),
                range = 0f..160f,
                onValueChange = { onUpdate(it.roundToInt(), bottomMarginDp, scalePercent) },
            )
            MarginSliderRow(
                label = "하단 여백 (공조바 회피): ${bottomMarginDp}dp",
                value = bottomMarginDp.toFloat(),
                range = 0f..200f,
                onValueChange = { onUpdate(topMarginDp, it.roundToInt(), scalePercent) },
            )
            MarginSliderRow(
                label = "화면 크기: ${scalePercent}%",
                value = scalePercent.toFloat(),
                range = 70f..100f,
                onValueChange = { onUpdate(topMarginDp, bottomMarginDp, it.roundToInt()) },
            )
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, SurfaceBorder),
        onClick = onClick,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MarginSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = PrimaryCyan,
                activeTrackColor = PrimaryCyan,
                inactiveTrackColor = SurfaceElevated,
            ),
        )
    }
}

@Composable
private fun HudActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = PrimaryCyan,
) {
    Surface(
        color = SurfaceDark.copy(alpha = 0.82f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, SurfaceBorder.copy(alpha = 0.8f)),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
            )
        }
    }
}

@Composable
private fun TouchControllerOverlay(
    onKey: (action: Int, keyCode: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PadButton(label = "▲", size = 54.dp, keyCode = KeyEvent.KEYCODE_DPAD_UP, onKey = onKey)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PadButton(label = "◀", size = 54.dp, keyCode = KeyEvent.KEYCODE_DPAD_LEFT, onKey = onKey)
                Spacer(modifier = Modifier.width(46.dp))
                PadButton(label = "▶", size = 54.dp, keyCode = KeyEvent.KEYCODE_DPAD_RIGHT, onKey = onKey)
            }
            PadButton(label = "▼", size = 54.dp, keyCode = KeyEvent.KEYCODE_DPAD_DOWN, onKey = onKey)
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PillPadButton(label = "COIN / SEL", keyCode = KeyEvent.KEYCODE_BUTTON_SELECT, onKey = onKey)
            PillPadButton(label = "START", keyCode = KeyEvent.KEYCODE_BUTTON_START, onKey = onKey)
        }

        Column(
            modifier = Modifier.align(Alignment.BottomEnd),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PillPadButton(label = "L", keyCode = KeyEvent.KEYCODE_BUTTON_L1, onKey = onKey)
                PillPadButton(label = "R", keyCode = KeyEvent.KEYCODE_BUTTON_R1, onKey = onKey)
            }
            PadButton(label = "X", size = 54.dp, keyCode = KeyEvent.KEYCODE_BUTTON_X, accent = Color(0xFF38BDF8), onKey = onKey)
            Row(horizontalArrangement = Arrangement.spacedBy(42.dp)) {
                PadButton(label = "Y", size = 54.dp, keyCode = KeyEvent.KEYCODE_BUTTON_Y, accent = Color(0xFF10B981), onKey = onKey)
                PadButton(label = "A", size = 54.dp, keyCode = KeyEvent.KEYCODE_BUTTON_A, accent = Color(0xFFFF5A5F), onKey = onKey)
            }
            PadButton(label = "B", size = 54.dp, keyCode = KeyEvent.KEYCODE_BUTTON_B, accent = Color(0xFFFFB703), onKey = onKey)
        }
    }
}

@Composable
private fun PadButton(
    label: String,
    size: Dp,
    keyCode: Int,
    onKey: (action: Int, keyCode: Int) -> Unit,
    accent: Color = PrimaryCyan,
) {
    var pressed by remember { mutableStateOf(false) }

    Surface(
        color = if (pressed) accent.copy(alpha = 0.55f) else BackgroundDark.copy(alpha = 0.48f),
        shape = CircleShape,
        border = BorderStroke(1.5.dp, accent.copy(alpha = if (pressed) 1f else 0.55f)),
        modifier = Modifier
            .size(size)
            .pointerInput(keyCode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onKey(KeyEvent.ACTION_DOWN, keyCode)
                    waitForUpOrCancellation()
                    pressed = false
                    onKey(KeyEvent.ACTION_UP, keyCode)
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
        }
    }
}

@Composable
private fun PillPadButton(
    label: String,
    keyCode: Int,
    onKey: (action: Int, keyCode: Int) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }

    Surface(
        color = if (pressed) PrimaryCyan.copy(alpha = 0.55f) else BackgroundDark.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.2.dp, PrimaryCyan.copy(alpha = if (pressed) 1f else 0.5f)),
        modifier = Modifier
            .height(40.dp)
            .pointerInput(keyCode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onKey(KeyEvent.ACTION_DOWN, keyCode)
                    waitForUpOrCancellation()
                    pressed = false
                    onKey(KeyEvent.ACTION_UP, keyCode)
                }
            },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
        }
    }
}
