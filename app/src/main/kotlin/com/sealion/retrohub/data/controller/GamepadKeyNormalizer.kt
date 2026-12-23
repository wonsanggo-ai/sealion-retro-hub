package com.sealion.retrohub.data.controller

import android.view.InputDevice
import android.view.KeyEvent

/**
 * Shared external gamepad detection & key normalization used by both
 * PhoneControllerActivity (foreground, KeyEvent + MotionEvent) and
 * GamepadBridgeAccessibilityService (background, KeyEvent).
 *
 * Supports standard Bluetooth/USB controllers as well as 8BitDo Zero 2, M9-HD,
 * and generic HID controllers that enumerate as SOURCE_KEYBOARD on Android.
 */
object GamepadKeyNormalizer {

    fun isFromExternalController(device: InputDevice?): Boolean {
        if (device == null || device.isVirtual) return false
        val src = device.sources
        if ((src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) return true
        if ((src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) return true
        if ((src and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD) return true

        if (!device.isExternal) return false

        // Many Bluetooth controllers (8BitDo Zero 2, M9-HD, Sony, generic HID pads) enumerate as
        // SOURCE_KEYBOARD-only on Android. Check gamepad key capability or known controller names.
        val hasGamepadKeys = device.hasKeys(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_1,
        ).any { it }
        if (hasGamepadKeys) return true

        val lowerName = device.name.orEmpty().lowercase()
        return lowerName.contains("8bitdo") ||
            lowerName.contains("zero 2") ||
            lowerName.contains("m9-hd") ||
            lowerName.contains("m9 hd") ||
            lowerName.contains("gamepad") ||
            lowerName.contains("wireless controller") ||
            lowerName.contains("pro controller")
    }

    fun normalizeGamepadKeyCode(code: Int, fromController: Boolean): Int? = when (code) {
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

        // Generic HID Bluetooth controllers (including some M9-HD / iPega modes)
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
}
