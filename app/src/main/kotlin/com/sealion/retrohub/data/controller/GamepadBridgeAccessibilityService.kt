package com.sealion.retrohub.data.controller

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.sealion.retrohub.data.server.PhoneBridgeManager

/**
 * Optional Android AccessibilityService that intercepts hardware Bluetooth/USB gamepad
 * KeyEvents even while the user is using other apps (KakaoTalk, YouTube, etc.) or
 * the screen is dimmed/off.
 *
 * Strictly ignores all touch/keyboard/volume events and only consumes keys from
 * external gamepads when Background Bridge Mode is actively enabled.
 */
class GamepadBridgeAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        PhoneBridgeManager.init(this)
        PhoneBridgeManager.setAccessibilityServiceRunning(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed — we only filter hardware gamepad KeyEvents via onKeyEvent().
    }

    override fun onInterrupt() {
        // Nothing to interrupt
    }

    override fun onUnbind(intent: Intent?): Boolean {
        PhoneBridgeManager.setAccessibilityServiceRunning(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        PhoneBridgeManager.setAccessibilityServiceRunning(false)
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!PhoneBridgeManager.shouldInterceptInBackground()) {
            return false
        }

        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_VOLUME_UP ||
            code == KeyEvent.KEYCODE_VOLUME_DOWN ||
            code == KeyEvent.KEYCODE_POWER ||
            code == KeyEvent.KEYCODE_HOME
        ) {
            return false
        }

        val fromController = GamepadKeyNormalizer.isFromExternalController(event.device)
        if (!fromController) {
            return false
        }

        val normalizedCode = GamepadKeyNormalizer.normalizeGamepadKeyCode(code, fromController = true)
        if (normalizedCode != null) {
            if (event.repeatCount == 0) {
                val isDown = event.action == KeyEvent.ACTION_DOWN
                PhoneBridgeManager.sendKey(normalizedCode, isDown)
            }
            return true // Consumed: other apps on the phone never receive this gamepad key!
        }

        // Consume any other unrecognized external gamepad button so it doesn't interfere with the phone
        return true
    }
}
