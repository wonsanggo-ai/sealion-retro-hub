package com.sealion.retrohub

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.hardware.input.InputManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.sealion.retrohub.data.controller.ConnectedGamepadInfo
import com.sealion.retrohub.data.controller.ControllerConfig
import com.sealion.retrohub.data.controller.ControllerSettingsRepository
import com.sealion.retrohub.data.controller.GamepadDetector
import com.sealion.retrohub.data.controller.RetroButton
import com.sealion.retrohub.data.controller.VirtualPadMode
import com.sealion.retrohub.data.model.ConsoleType
import com.sealion.retrohub.data.model.RomGame
import com.sealion.retrohub.data.scanner.BundledRomExtractor
import com.sealion.retrohub.data.scanner.RomScanner
import com.sealion.retrohub.ui.components.ControllerSettingsDialog
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SealionRetroHubTheme
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.TextPrimary
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.ShaderConfig
import java.io.File

class GamePlayActivity : ComponentActivity() {

    private var retroView: GLRetroView? = null
    private var quickSaveBytes: ByteArray? = null

    private lateinit var controllerRepo: ControllerSettingsRepository
    private var inputManager: InputManager? = null

    private var controllerConfig by mutableStateOf(ControllerConfig())
    private var connectedGamepads by mutableStateOf<List<ConnectedGamepadInfo>>(emptyList())
    private var manualHideOverride by mutableStateOf<Boolean?>(null)
    private var showControllerDialog by mutableStateOf(false)
    private var capturingButton by mutableStateOf<RetroButton?>(null)

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshConnectedGamepads()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshConnectedGamepads()
        override fun onInputDeviceChanged(deviceId: Int) = refreshConnectedGamepads()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
        )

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

        val biosDir = File(RomScanner.DEFAULT_ROMS_ROOT, BundledRomExtractor.BIOS_DIR_NAME).apply { mkdirs() }
        val savesDir = File(RomScanner.DEFAULT_ROMS_ROOT, BundledRomExtractor.SAVES_DIR_NAME).apply { mkdirs() }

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
                val defaultShowPad = when (controllerConfig.virtualPadMode) {
                    VirtualPadMode.AUTO -> connectedGamepads.isEmpty()
                    VirtualPadMode.ALWAYS_OFF -> false
                    VirtualPadMode.ALWAYS_ON -> true
                }
                val showTouchPad = manualHideOverride ?: defaultShowPad

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                ) {
                    // Fullscreen built-in Libretro OpenGL view
                    AndroidView(
                        factory = { createdRetroView },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Top floating HUD bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .safeDrawingPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .align(Alignment.TopCenter),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = SurfaceDark.copy(alpha = 0.72f),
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
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HudActionChip(
                                icon = Icons.Rounded.Save,
                                label = "저장",
                                onClick = { performQuickSave() },
                            )
                            HudActionChip(
                                icon = Icons.Rounded.Restore,
                                label = "불러오기",
                                onClick = { performQuickLoad() },
                            )
                            HudActionChip(
                                icon = Icons.Rounded.Gamepad,
                                label = if (showTouchPad) "패드 숨김" else "패드 표시",
                                onClick = { manualHideOverride = !showTouchPad },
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

                    // Semi-transparent virtual touch controller
                    if (showTouchPad) {
                        TouchControllerOverlay(
                            onKey = { action, keyCode ->
                                retroView?.sendKeyEvent(action, keyCode, 0)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .safeDrawingPadding()
                                .padding(horizontal = 18.dp, vertical = 18.dp),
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

    override fun onDestroy() {
        inputManager?.unregisterInputDeviceListener(inputDeviceListener)
        super.onDestroy()
    }

    private fun refreshConnectedGamepads() {
        connectedGamepads = GamepadDetector.getConnectedGamepads(this)
    }

    private fun performQuickSave() {
        runCatching {
            val state = retroView?.serializeState()
            if (state != null && state.isNotEmpty()) {
                quickSaveBytes = state
                Toast.makeText(this, "현재 상태를 저장했습니다.", Toast.LENGTH_SHORT).show()
            }
        }.onFailure {
            Toast.makeText(this, "상태 저장 실패", Toast.LENGTH_SHORT).show()
        }
    }

    private fun performQuickLoad() {
        val saved = quickSaveBytes
        if (saved == null) {
            Toast.makeText(this, "저장된 상태가 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            retroView?.unserializeState(saved)
            Toast.makeText(this, "저장된 상태를 불러왔습니다.", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "불러오기 실패", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode

        // When capturing a key inside ControllerSettingsDialog, bind it directly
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

        if (showControllerDialog) {
            return super.dispatchKeyEvent(event)
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            return super.dispatchKeyEvent(event)
        }

        val mappedRetroCode = controllerConfig.resolveRetroKeyCode(code)
        if (mappedRetroCode != null) {
            retroView?.sendKeyEvent(event.action, mappedRetroCode, 0)
            return true
        }

        if (code in FALLBACK_GAMEPAD_KEYCODES) {
            retroView?.sendKeyEvent(event.action, code, 0)
            return true
        }

        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (showControllerDialog) return super.dispatchGenericMotionEvent(event)
        val rv = retroView ?: return super.dispatchGenericMotionEvent(event)
        rv.sendMotionEvent(
            GLRetroView.MOTION_SOURCE_DPAD,
            event.getAxisValue(MotionEvent.AXIS_HAT_X),
            event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            0,
        )
        rv.sendMotionEvent(
            GLRetroView.MOTION_SOURCE_ANALOG_LEFT,
            event.getAxisValue(MotionEvent.AXIS_X),
            event.getAxisValue(MotionEvent.AXIS_Y),
            0,
        )
        rv.sendMotionEvent(
            GLRetroView.MOTION_SOURCE_ANALOG_RIGHT,
            event.getAxisValue(MotionEvent.AXIS_Z),
            event.getAxisValue(MotionEvent.AXIS_RZ),
            0,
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
private fun HudActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = PrimaryCyan,
) {
    Surface(
        color = SurfaceDark.copy(alpha = 0.78f),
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
        // Left D-Pad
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

        // Center COIN (Select) & START
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PillPadButton(label = "COIN / SEL", keyCode = KeyEvent.KEYCODE_BUTTON_SELECT, onKey = onKey)
            PillPadButton(label = "START", keyCode = KeyEvent.KEYCODE_BUTTON_START, onKey = onKey)
        }

        // Right Action Buttons (A/B/X/Y + L/R)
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
