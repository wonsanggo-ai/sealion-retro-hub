package com.sealion.retrohub

import android.Manifest
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealion.retrohub.data.permission.StoragePermissionHelper
import com.sealion.retrohub.ui.screen.PermissionScreen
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
                val context = LocalContext.current
                val viewModel: RetroHubViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    viewModel.syncEnvironmentAndLoad()
                }

                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    viewModel.syncEnvironmentAndLoad()
                }

                if (!uiState.hasStoragePermission) {
                    PermissionScreen(
                        onRequestPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val intent = StoragePermissionHelper.buildAllFilesAccessIntent(context)
                                context.startActivity(intent)
                            } else {
                                legacyStoragePermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_EXTERNAL_STORAGE,
                                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                    )
                                )
                            }
                        },
                        onRecheckPermission = {
                            viewModel.syncEnvironmentAndLoad()
                        },
                    )
                } else {
                    RetroHubScreen(
                        uiState = uiState,
                        onSelectTab = viewModel::selectTab,
                        onRefresh = { viewModel.refreshRoms(extractBundledFirst = false) },
                        onLaunchGame = viewModel::launchGame,
                        onOpenSetup = viewModel::openSetupDialog,
                        onDismissSetup = viewModel::dismissSetupDialog,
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
                        onDismissErrorDialog = viewModel::dismissErrorDialog,
                    )
                }
            }
        }
    }
}
