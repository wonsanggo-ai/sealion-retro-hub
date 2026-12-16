package com.sealion.retrohub.data.controller

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice

data class ConnectedGamepadInfo(
    val deviceId: Int,
    val name: String,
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

    private fun isRealGamepad(device: InputDevice): Boolean {
        if (device.isVirtual) return false
        val sources = device.sources
        val hasGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        val hasJoystick = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        return hasGamepad || hasJoystick
    }
}
