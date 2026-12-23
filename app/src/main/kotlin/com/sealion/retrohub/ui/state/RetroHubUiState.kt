package com.sealion.retrohub.ui.state

import com.sealion.retrohub.BuildConfig
import com.sealion.retrohub.data.controller.ConnectedGamepadInfo
import com.sealion.retrohub.data.controller.ControllerConfig
import com.sealion.retrohub.data.controller.InputDeviceDiagnostic
import com.sealion.retrohub.data.controller.RetroButton
import com.sealion.retrohub.data.controller.UsbDeviceDiagnostic
import com.sealion.retrohub.data.model.ConsoleTab
import com.sealion.retrohub.data.model.RomGame
import com.sealion.retrohub.data.server.WifiGamepadServerState
import com.sealion.retrohub.data.updater.ReleaseInfo

data class ErrorDialogState(
    val title: String,
    val message: String,
    val detail: String? = null,
    val showInstallRetroArchAction: Boolean = false,
)

data class DownloadTaskState(
    val label: String,
    val progress: Float,
)

data class RetroHubUiState(
    val hasStoragePermission: Boolean = true,
    val isRetroArchInstalled: Boolean = true,
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val selectedTab: ConsoleTab = ConsoleTab.ALL,
    val allGames: List<RomGame> = emptyList(),
    val isLoading: Boolean = false,
    val isCheckingUpdate: Boolean = false,
    val availableUpdate: ReleaseInfo? = null,
    val updateStatusMessage: String? = null,
    val downloadTask: DownloadTaskState? = null,
    val showSetupDialog: Boolean = false,
    val showWifiUploadDialog: Boolean = false,
    val wifiServerUrls: List<String> = emptyList(),
    val wifiServerError: String? = null,
    val wifiUploadLogs: List<String> = emptyList(),
    val showControllerDialog: Boolean = false,
    val showWirelessGamepadDialog: Boolean = false,
    val wifiGamepadState: WifiGamepadServerState = WifiGamepadServerState(),
    val usbDevices: List<UsbDeviceDiagnostic> = emptyList(),
    val inputDiagnostics: List<InputDeviceDiagnostic> = emptyList(),
    val usbStatusMessage: String? = null,
    val controllerConfig: ControllerConfig = ControllerConfig(),
    val connectedGamepads: List<ConnectedGamepadInfo> = emptyList(),
    val capturingButton: RetroButton? = null,
    val errorDialog: ErrorDialogState? = null,
) {
    val filteredGames: List<RomGame>
        get() {
            val targetConsole = selectedTab.consoleType ?: return allGames
            return allGames.filter { it.consoleType == targetConsole }
        }

    fun countForTab(tab: ConsoleTab): Int {
        val targetConsole = tab.consoleType ?: return allGames.size
        return allGames.count { it.consoleType == targetConsole }
    }
}
