package com.sealion.retrohub

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealion.retrohub.ui.screen.RetroHubScreen
import com.sealion.retrohub.ui.theme.SealionRetroHubTheme
import com.sealion.retrohub.ui.viewmodel.RetroHubViewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        setContent {
            SealionRetroHubTheme {
                val viewModel: RetroHubViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    viewModel.syncEnvironmentAndLoad()
                }

                // Zero-permission direct entry: works immediately on BYD Sealion 7 DiLink without storage permissions
                RetroHubScreen(
                    uiState = uiState,
                    onSelectTab = viewModel::selectTab,
                    onRefresh = { viewModel.refreshRoms(extractBundledFirst = false) },
                    onLaunchGame = viewModel::launchGame,
                    onOpenSetup = viewModel::openSetupDialog,
                    onDismissSetup = viewModel::dismissSetupDialog,
                    onOpenWifiUpload = viewModel::openWifiUploadDialog,
                    onDismissWifiUpload = viewModel::dismissWifiUploadDialog,
                    onOpenWirelessGamepad = viewModel::openWirelessGamepadDialog,
                    onDismissWirelessGamepad = viewModel::dismissWirelessGamepadDialog,
                    onStartWifiGamepadServer = viewModel::startWifiGamepadServer,
                    onStopWifiGamepadServer = viewModel::stopWifiGamepadServer,
                    onRefreshUsbDiagnostics = viewModel::refreshUsbDiagnostics,
                    onConnectUsbDevice = viewModel::connectUsbDevice,
                    onDisconnectUsbDevice = viewModel::disconnectUsbDevice,
                    onOpenPhoneControllerMode = {
                        // IMPORTANT: Never stop the wireless gamepad server here.
                        // PhoneControllerActivity has to connect TO this server, so stopping it
                        // right before opening the phone controller screen made pairing impossible.
                        startActivity(PhoneControllerActivity.createIntent(this@MainActivity))
                    },
                    onOpenControllerSettings = viewModel::openControllerDialog,
                    onDismissControllerSettings = viewModel::dismissControllerDialog,
                    onStartKeyCapture = viewModel::startKeyCapture,
                    onCancelKeyCapture = viewModel::cancelKeyCapture,
                    onKeyCaptured = viewModel::saveKeyMapping,
                    onSelectVirtualPadMode = viewModel::selectVirtualPadMode,
                    onResetControllerDefaults = viewModel::resetControllerDefaults,
                    onInstallRetroArch = viewModel::installRetroArch,
                    onOpenRetroArch = viewModel::openRetroArchApp,
                    onCheckUpdates = { viewModel.checkForUpdates(silent = false) },
                    onInstallAppUpdate = viewModel::installAppUpdate,
                    onOpenUpdateInBrowser = viewModel::openUpdateInBrowser,
                    onDismissErrorDialog = viewModel::dismissErrorDialog,
                )
            }
        }
    }
}
