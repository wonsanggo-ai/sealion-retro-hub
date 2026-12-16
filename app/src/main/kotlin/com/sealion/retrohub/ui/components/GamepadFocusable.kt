package com.sealion.retrohub.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/**
 * Handles gamepad confirm (BUTTON_A / DPAD_CENTER / ENTER) and optional back (BUTTON_B).
 */
fun Modifier.gamepadClickableKeys(
    onConfirm: () -> Unit,
    onBack: (() -> Unit)? = null,
): Modifier = this.onPreviewKeyEvent { keyEvent ->
    if (keyEvent.type != KeyEventType.KeyDown || keyEvent.nativeKeyEvent.repeatCount > 0) {
        return@onPreviewKeyEvent false
    }

    when (keyEvent.nativeKeyEvent.keyCode) {
        AndroidKeyEvent.KEYCODE_BUTTON_A,
        AndroidKeyEvent.KEYCODE_DPAD_CENTER,
        AndroidKeyEvent.KEYCODE_ENTER,
        AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
            onConfirm()
            true
        }

        AndroidKeyEvent.KEYCODE_BUTTON_B -> {
            if (onBack != null) {
                onBack()
                true
            } else {
                false
            }
        }

        else -> false
    }
}
