package com.sealion.retrohub.data.controller

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent

data class ConnectedGamepadInfo(
    val deviceId: Int,
    val name: String,
    val playerPort: Int = 0, // 0 = 1P, 1 = 2P, 2 = 3P, 3 = 4P
)

data class InputDeviceDiagnostic(
    val deviceId: Int,
    val name: String,
    val sourceSummary: String,
    val isRecognizedGamepad: Boolean,
)

object GamepadDetector {

    fun getConnectedGamepads(context: Context): List<ConnectedGamepadInfo> {
        val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
            ?: return emptyList()

        return inputManager.inputDeviceIds.toList().mapNotNull { id ->
            val device = inputManager.getInputDevice(id) ?: return@mapNotNull null
            if (isRealGamepad(device)) {
                ConnectedGamepadInfo(deviceId = id, name = device.name ?: "Game Controller")
            } else {
                null
            }
        }
    }

    fun getInputDiagnostics(context: Context): List<InputDeviceDiagnostic> {
        val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
            ?: return emptyList()

        return inputManager.inputDeviceIds.toList().mapNotNull { id ->
            val device = inputManager.getInputDevice(id) ?: return@mapNotNull null
            if (device.isVirtual) return@mapNotNull null
            val sources = device.sources
            val tags = buildList {
                if ((sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) add("GAMEPAD")
                if ((sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) add("JOYSTICK")
                if ((sources and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD) add("DPAD")
                if ((sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD) add("KEYBOARD")
                if ((sources and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN) add("TOUCH")
            }
            if (tags.isEmpty() || (tags.size == 1 && tags.first() == "TOUCH")) {
                return@mapNotNull null
            }
            InputDeviceDiagnostic(
                deviceId = id,
                name = device.name ?: "Input #$id",
                sourceSummary = tags.joinToString(" · "),
                isRecognizedGamepad = isRealGamepad(device),
            )
        }
    }

    private fun isRealGamepad(device: InputDevice): Boolean {
        if (device.isVirtual) return false
        val sources = device.sources
        val hasGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        val hasJoystick = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (hasGamepad || hasJoystick) return true

        // Fallback for BYD / generic 2.4GHz dongles that report DPAD/KEYBOARD + gamepad buttons
        val hasDpadOrKey = (sources and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD ||
            (sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
        if (hasDpadOrKey && device.isExternal) {
            val hasGamepadButtons = device.hasKeys(
                KeyEvent.KEYCODE_BUTTON_A,
                KeyEvent.KEYCODE_BUTTON_B,
                KeyEvent.KEYCODE_BUTTON_X,
                KeyEvent.KEYCODE_BUTTON_Y,
                KeyEvent.KEYCODE_BUTTON_START,
                KeyEvent.KEYCODE_BUTTON_SELECT,
                KeyEvent.KEYCODE_BUTTON_1,
            ).any { it }
            if (hasGamepadButtons) return true
        }
        return false
    }
}

/**
 * Maintains stable 1P..4P port assignments per hardware InputDevice ID during gameplay,
 * allowing 2-player (and up to 4-player) Bluetooth/USB multiplayer + 1P/2P swapping.
 */
class GamepadPortManager {
    private val orderedDeviceIds = mutableListOf<Int>()

    fun syncWithConnected(connected: List<ConnectedGamepadInfo>): List<ConnectedGamepadInfo> {
        val activeIds = connected.map { it.deviceId }.toSet()
        orderedDeviceIds.removeAll { it !in activeIds }
        connected.forEach { pad ->
            if (pad.deviceId !in orderedDeviceIds && orderedDeviceIds.size < MAX_PLAYERS) {
                orderedDeviceIds += pad.deviceId
            }
        }
        return connected
            .map { pad ->
                val port = orderedDeviceIds.indexOf(pad.deviceId).coerceAtLeast(0)
                pad.copy(playerPort = port)
            }
            .sortedBy { it.playerPort }
    }

    fun resolvePort(deviceId: Int): Int {
        if (deviceId <= 0) return 0
        val existing = orderedDeviceIds.indexOf(deviceId)
        if (existing >= 0) return existing
        if (orderedDeviceIds.size < MAX_PLAYERS) {
            orderedDeviceIds += deviceId
            return orderedDeviceIds.lastIndex
        }
        return 0
    }

    fun swapPlayer1And2(connected: List<ConnectedGamepadInfo>): List<ConnectedGamepadInfo> {
        if (orderedDeviceIds.size >= 2) {
            val first = orderedDeviceIds[0]
            orderedDeviceIds[0] = orderedDeviceIds[1]
            orderedDeviceIds[1] = first
        }
        return syncWithConnected(connected)
    }

    companion object {
        const val MAX_PLAYERS = 4
    }
}
