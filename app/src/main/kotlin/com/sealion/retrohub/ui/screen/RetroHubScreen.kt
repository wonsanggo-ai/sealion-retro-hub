package com.sealion.retrohub.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sealion.retrohub.data.controller.RetroButton
import com.sealion.retrohub.data.controller.VirtualPadMode
import com.sealion.retrohub.data.model.ConsoleTab
import com.sealion.retrohub.data.model.RomGame
import com.sealion.retrohub.data.scanner.RomScanner
import com.sealion.retrohub.ui.components.AllInOneSetupDialog
import com.sealion.retrohub.ui.components.ConsoleSideRail
import com.sealion.retrohub.ui.components.ConsoleTopBar
import com.sealion.retrohub.ui.components.ControllerSettingsDialog
import com.sealion.retrohub.ui.components.GameCard
import com.sealion.retrohub.ui.components.RefreshActionButton
import com.sealion.retrohub.ui.components.RetroArchErrorDialog
import com.sealion.retrohub.ui.components.WifiUploadDialog
import com.sealion.retrohub.ui.components.WirelessGamepadDialog
import com.sealion.retrohub.ui.components.gamepadClickableKeys
import com.sealion.retrohub.ui.state.RetroHubUiState
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.SurfaceHighlight
import com.sealion.retrohub.ui.theme.TextMuted
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary

@Composable
fun RetroHubScreen(
    uiState: RetroHubUiState,
    onSelectTab: (ConsoleTab) -> Unit,
    onRefresh: () -> Unit,
    onLaunchGame: (RomGame) -> Unit,
    onOpenSetup: () -> Unit,
    onDismissSetup: () -> Unit,
    onOpenWifiUpload: () -> Unit,
    onDismissWifiUpload: () -> Unit,
    onOpenWirelessGamepad: () -> Unit,
    onDismissWirelessGamepad: () -> Unit,
    onStartWifiGamepadServer: () -> Unit,
    onStopWifiGamepadServer: () -> Unit,
    onRefreshUsbDiagnostics: () -> Unit,
    onConnectUsbDevice: (Int) -> Unit,
    onDisconnectUsbDevice: (Int) -> Unit,
    onOpenPhoneControllerMode: () -> Unit,
    onOpenControllerSettings: () -> Unit,
    onDismissControllerSettings: () -> Unit,
    onStartKeyCapture: (RetroButton) -> Unit,
    onCancelKeyCapture: () -> Unit,
    onKeyCaptured: (RetroButton, Int) -> Unit,
    onSelectVirtualPadMode: (VirtualPadMode) -> Unit,
    onResetControllerDefaults: () -> Unit,
    onInstallRetroArch: () -> Unit,
    onOpenRetroArch: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallAppUpdate: () -> Unit,
    onOpenUpdateInBrowser: () -> Unit,
    onDismissErrorDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstTabFocusRequester = remember { FocusRequester() }
    val hasSetupAlert = !uiState.isRetroArchInstalled || uiState.availableUpdate != null
    val wirelessPadCount = uiState.wifiGamepadState.connectedClients.size +
        uiState.usbDevices.count { it.isConnectedDirect }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(BackgroundDark)
            .safeDrawingPadding(),
    ) {
        val isLandscape = maxWidth >= maxHeight && maxWidth >= 700.dp

        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                ConsoleSideRail(
                    selectedTab = uiState.selectedTab,
                    countForTab = uiState::countForTab,
                    isLoading = uiState.isLoading,
                    hasSetupAlert = hasSetupAlert,
                    wirelessPadCount = wirelessPadCount,
                    firstTabFocusRequester = firstTabFocusRequester,
                    onSelectTab = onSelectTab,
                    onRefresh = onRefresh,
                    onOpenWirelessGamepad = onOpenWirelessGamepad,
                    onOpenWifiUpload = onOpenWifiUpload,
                    onOpenSetup = onOpenSetup,
                )

                GameLibraryPane(
                    uiState = uiState,
                    minCardWidthDp = 225,
                    onRefresh = onRefresh,
                    onLaunchGame = onLaunchGame,
                    onOpenSetup = onOpenSetup,
                    onInstallRetroArch = onInstallRetroArch,
                    onInstallAppUpdate = onInstallAppUpdate,
                    onBackToTabs = { firstTabFocusRequester.requestFocus() },
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                ConsoleTopBar(
                    selectedTab = uiState.selectedTab,
                    countForTab = uiState::countForTab,
                    isLoading = uiState.isLoading,
                    hasSetupAlert = hasSetupAlert,
                    wirelessPadCount = wirelessPadCount,
                    firstTabFocusRequester = firstTabFocusRequester,
                    onSelectTab = onSelectTab,
                    onRefresh = onRefresh,
                    onOpenWirelessGamepad = onOpenWirelessGamepad,
                    onOpenWifiUpload = onOpenWifiUpload,
                    onOpenSetup = onOpenSetup,
                )

                GameLibraryPane(
                    uiState = uiState,
                    minCardWidthDp = 175,
                    onRefresh = onRefresh,
                    onLaunchGame = onLaunchGame,
                    onOpenSetup = onOpenSetup,
                    onInstallRetroArch = onInstallRetroArch,
                    onInstallAppUpdate = onInstallAppUpdate,
                    onBackToTabs = { firstTabFocusRequester.requestFocus() },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (uiState.showSetupDialog) {
        AllInOneSetupDialog(
            uiState = uiState,
            onOpenControllerSettings = onOpenControllerSettings,
            onInstallRetroArch = onInstallRetroArch,
            onOpenRetroArch = onOpenRetroArch,
            onCheckUpdates = onCheckUpdates,
            onInstallAppUpdate = onInstallAppUpdate,
            onOpenUpdateInBrowser = onOpenUpdateInBrowser,
            onDismiss = onDismissSetup,
        )
    }

    if (uiState.showWifiUploadDialog) {
        WifiUploadDialog(
            serverUrls = uiState.wifiServerUrls,
            serverError = uiState.wifiServerError,
            uploadedLogs = uiState.wifiUploadLogs,
            onDismiss = onDismissWifiUpload,
        )
    }

    if (uiState.showWirelessGamepadDialog) {
        WirelessGamepadDialog(
            serverState = uiState.wifiGamepadState,
            usbDevices = uiState.usbDevices,
            inputDiagnostics = uiState.inputDiagnostics,
            usbStatusMessage = uiState.usbStatusMessage,
            onStartWifiServer = onStartWifiGamepadServer,
            onStopWifiServer = onStopWifiGamepadServer,
            onRefreshUsb = onRefreshUsbDiagnostics,
            onConnectUsbDevice = onConnectUsbDevice,
            onDisconnectUsbDevice = onDisconnectUsbDevice,
            onDismiss = onDismissWirelessGamepad,
            onOpenPhoneControllerMode = {
                onDismissWirelessGamepad()
                onOpenPhoneControllerMode()
            },
        )
    }

    if (uiState.showControllerDialog) {
        ControllerSettingsDialog(
            config = uiState.controllerConfig,
            connectedGamepads = uiState.connectedGamepads,
            capturingButton = uiState.capturingButton,
            onStartCapture = onStartKeyCapture,
            onCancelCapture = onCancelKeyCapture,
            onKeyCaptured = onKeyCaptured,
            onSelectVirtualPadMode = onSelectVirtualPadMode,
            onResetDefaults = onResetControllerDefaults,
            onDismiss = onDismissControllerSettings,
        )
    }

    uiState.errorDialog?.let { dialogState ->
        RetroArchErrorDialog(
            state = dialogState,
            onDismiss = onDismissErrorDialog,
            onInstallRetroArch = onInstallRetroArch,
        )
    }
}

@Composable
private fun GameLibraryPane(
    uiState: RetroHubUiState,
    minCardWidthDp: Int,
    onRefresh: () -> Unit,
    onLaunchGame: (RomGame) -> Unit,
    onOpenSetup: () -> Unit,
    onInstallRetroArch: () -> Unit,
    onInstallAppUpdate: () -> Unit,
    onBackToTabs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val games = uiState.filteredGames

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 18.dp),
    ) {
        // Automatic one-tap OTA update or RetroArch setup banner
        when {
            uiState.availableUpdate != null -> {
                QuickActionBanner(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "새 버전 ${uiState.availableUpdate.versionTag} 출시 — 터치 또는 A 버튼으로 자동 업데이트",
                    accent = PrimaryCyan,
                    onClick = onInstallAppUpdate,
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            !uiState.isRetroArchInstalled -> {
                QuickActionBanner(
                    icon = Icons.Rounded.CloudDownload,
                    title = "RetroArch 64비트 미설치 — 터치 또는 A 버튼으로 원클릭 자동 설치",
                    accent = Color(0xFFFFA726),
                    onClick = onInstallRetroArch,
                )
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Section header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = uiState.selectedTab.label,
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${games.size}개 게임 · D-Pad 이동 / A 실행 / B 탭 복귀",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            }

            uiState.selectedTab.consoleType?.let { console ->
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier.clickable(onClick = onOpenSetup),
                ) {
                    Text(
                        text = "Core: ${console.coreFileName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        when {
            uiState.isLoading && games.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CircularProgressIndicator(color = PrimaryCyan)
                        Text(
                            text = "롬 폴더를 스캔하는 중...",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }

            games.isEmpty() -> {
                EmptyRomsState(
                    selectedTab = uiState.selectedTab,
                    isLoading = uiState.isLoading,
                    onRefresh = onRefresh,
                )
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = minCardWidthDp.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp, start = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(
                        items = games,
                        key = { it.id },
                    ) { game ->
                        GameCard(
                            game = game,
                            onLaunch = { onLaunchGame(game) },
                            onBack = onBackToTabs,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionBanner(
    icon: ImageVector,
    title: String,
    accent: Color,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) FocusCyan else accent.copy(alpha = 0.75f),
        label = "bannerBorder",
    )

    Surface(
        color = if (isFocused) SurfaceHighlight else SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 3.dp else 1.5.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun EmptyRomsState(
    selectedTab: ConsoleTab,
    isLoading: Boolean,
    onRefresh: () -> Unit,
) {
    val folderHint = selectedTab.consoleType?.let {
        "${RomScanner.DEFAULT_ROMS_ROOT}/${it.folderName}/ (${it.extensions.joinToString(", ") { ext -> ".$ext" }})"
    } ?: "${RomScanner.DEFAULT_ROMS_ROOT}/ (ARCADE, FC, SFC, GBA, PS1)"

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SurfaceBorder),
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOff,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(48.dp),
                )
                Text(
                    text = "표시할 롬 파일이 없습니다",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                )
                Text(
                    text = "좌측/상단의 [Wi-Fi 롬 추가] 버튼을 눌러 휴대폰 브라우저에서 롬과 표지 이미지를 무선으로 전송하세요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Surface(
                    color = BackgroundDark,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceBorder),
                ) {
                    Text(
                        text = folderHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = PrimaryCyan,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                RefreshActionButton(
                    isLoading = isLoading,
                    onClick = onRefresh,
                )
            }
        }
    }
}
