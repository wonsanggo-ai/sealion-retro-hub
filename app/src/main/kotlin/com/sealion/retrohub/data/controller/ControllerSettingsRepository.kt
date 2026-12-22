package com.sealion.retrohub.data.controller

import android.content.Context
import android.view.KeyEvent

enum class VirtualPadMode(val label: String, val description: String) {
    AUTO("자동 (패드 연결 시 숨김)", "게임패드가 연결되면 가상패드를 자동으로 숨깁니다."),
    ALWAYS_OFF("항상 숨김", "가상패드를 표시하지 않고 화면을 넓게 사용합니다."),
    ALWAYS_ON("항상 표시", "게임패드 연결 여부와 상관없이 가상패드를 표시합니다."),
}

enum class RetroButton(
    val displayName: String,
    val defaultKeyCode: Int,
) {
    UP("방향키 위 (↑)", KeyEvent.KEYCODE_DPAD_UP),
    DOWN("방향키 아래 (↓)", KeyEvent.KEYCODE_DPAD_DOWN),
    LEFT("방향키 왼쪽 (←)", KeyEvent.KEYCODE_DPAD_LEFT),
    RIGHT("방향키 오른쪽 (→)", KeyEvent.KEYCODE_DPAD_RIGHT),
    A("A 버튼 (공격/확인)", KeyEvent.KEYCODE_BUTTON_A),
    B("B 버튼 (점프/취소)", KeyEvent.KEYCODE_BUTTON_B),
    X("X 버튼", KeyEvent.KEYCODE_BUTTON_X),
    Y("Y 버튼", KeyEvent.KEYCODE_BUTTON_Y),
    L1("L1 버튼", KeyEvent.KEYCODE_BUTTON_L1),
    R1("R1 버튼", KeyEvent.KEYCODE_BUTTON_R1),
    SELECT("COIN / SELECT", KeyEvent.KEYCODE_BUTTON_SELECT),
    START("START (시작)", KeyEvent.KEYCODE_BUTTON_START),
}

data class ControllerConfig(
    val virtualPadMode: VirtualPadMode = VirtualPadMode.AUTO,
    /** Maps logical RetroButton -> physical Android KeyEvent.keyCode */
    val keyMappings: Map<RetroButton, Int> = RetroButton.entries.associateWith { it.defaultKeyCode },
    /** Extra top/bottom inset padding in dp to avoid BYD DiLink top/bottom system overlays */
    val topMarginDp: Int = 0,
    val bottomMarginDp: Int = 0,
    /** Screen scale percentage (70..100) for quick framing inside car display */
    val screenScalePercent: Int = 100,
) {
    /**
     * Resolves a physical Android KeyEvent.keyCode into the target Libretro KeyEvent.keyCode.
     * Returns null if this key is not mapped to any RetroButton.
     */
    fun resolveRetroKeyCode(physicalKeyCode: Int): Int? {
        val matched = keyMappings.entries.firstOrNull { it.value == physicalKeyCode }?.key
        return matched?.defaultKeyCode
    }
}

class ControllerSettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(): ControllerConfig {
        val modeName = prefs.getString(KEY_VIRTUAL_PAD_MODE, VirtualPadMode.AUTO.name)
        val mode = VirtualPadMode.entries.firstOrNull { it.name == modeName } ?: VirtualPadMode.AUTO

        val mappings = RetroButton.entries.associateWith { button ->
            prefs.getInt(mappingKey(button), button.defaultKeyCode)
        }
        val topMarginDp = prefs.getInt(KEY_TOP_MARGIN_DP, 0).coerceIn(0, 160)
        val bottomMarginDp = prefs.getInt(KEY_BOTTOM_MARGIN_DP, 0).coerceIn(0, 200)
        val screenScalePercent = prefs.getInt(KEY_SCREEN_SCALE_PERCENT, 100).coerceIn(70, 100)
        return ControllerConfig(
            virtualPadMode = mode,
            keyMappings = mappings,
            topMarginDp = topMarginDp,
            bottomMarginDp = bottomMarginDp,
            screenScalePercent = screenScalePercent,
        )
    }

    fun saveDisplayMargins(topDp: Int, bottomDp: Int, scalePercent: Int): ControllerConfig {
        prefs.edit()
            .putInt(KEY_TOP_MARGIN_DP, topDp.coerceIn(0, 160))
            .putInt(KEY_BOTTOM_MARGIN_DP, bottomDp.coerceIn(0, 200))
            .putInt(KEY_SCREEN_SCALE_PERCENT, scalePercent.coerceIn(70, 100))
            .apply()
        return loadConfig()
    }

    fun saveVirtualPadMode(mode: VirtualPadMode): ControllerConfig {
        prefs.edit().putString(KEY_VIRTUAL_PAD_MODE, mode.name).apply()
        return loadConfig()
    }

    fun saveKeyMapping(button: RetroButton, physicalKeyCode: Int): ControllerConfig {
        prefs.edit().apply {
            // If another button was previously bound to this same physical key, restore that other button to avoid duplicates
            val current = loadConfig().keyMappings
            current.forEach { (existingButton, existingCode) ->
                if (existingButton != button && existingCode == physicalKeyCode) {
                    putInt(mappingKey(existingButton), existingButton.defaultKeyCode)
                }
            }
            putInt(mappingKey(button), physicalKeyCode)
        }.apply()
        return loadConfig()
    }

    fun resetDefaults(): ControllerConfig {
        prefs.edit().clear().apply()
        return loadConfig()
    }

    private fun mappingKey(button: RetroButton) = "map_${button.name}"

    companion object {
        private const val PREFS_NAME = "sealion_controller_settings"
        private const val KEY_VIRTUAL_PAD_MODE = "virtual_pad_mode"
        private const val KEY_TOP_MARGIN_DP = "display_top_margin_dp"
        private const val KEY_BOTTOM_MARGIN_DP = "display_bottom_margin_dp"
        private const val KEY_SCREEN_SCALE_PERCENT = "display_screen_scale_percent"

        fun formatKeyCodeName(keyCode: Int): String {
            val raw = KeyEvent.keyCodeToString(keyCode)
            return raw
                .removePrefix("KEYCODE_")
                .replace("BUTTON_", "")
                .replace("DPAD_", "DPAD ")
        }
    }
}
