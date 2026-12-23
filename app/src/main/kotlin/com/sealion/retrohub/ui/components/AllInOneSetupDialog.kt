package com.sealion.retrohub.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealion.retrohub.ui.state.RetroHubUiState
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.ErrorCoral
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SuccessMint
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.SurfaceHighlight
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary

@Composable
fun AllInOneSetupDialog(
    uiState: RetroHubUiState,
    onOpenControllerSettings: () -> Unit,
    onInstallRetroArch: () -> Unit,
    onOpenRetroArch: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallAppUpdate: () -> Unit,
    onOpenUpdateInBrowser: () -> Unit,
    onDismiss: () -> Unit,
) {
    val firstActionFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        firstActionFocus.requestFocus()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.5.dp, SurfaceBorder),
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth(0.92f),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "올인원 자동 설정 및 업데이트",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = "Sealion Retro Hub v${uiState.currentVersion} · GitHub OTA 연동",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                    DialogActionButton(
                        label = "닫기",
                        icon = Icons.Rounded.Close,
                        accent = SurfaceBorder,
                        onClick = onDismiss,
                        onBack = onDismiss,
                    )
                }

                // Active Download Progress
                uiState.downloadTask?.let { task ->
                    Surface(
                        color = BackgroundDark,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, PrimaryCyan),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = task.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "${(task.progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = PrimaryCyan,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { task.progress },
                                color = PrimaryCyan,
                                trackColor = SurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp),
                            )
                        }
                    }
                }

                // 1. Storage & Bundled ROMs status (Zero-Permission Internal Storage)
                SetupStatusCard(
                    title = "1. 앱 내부 저장소 및 기본 롬 구성 (권한 불필요)",
                    subtitle = "저장소 권한 없이 즉시 실행 · 현재 ${uiState.allGames.size}개 게임 인식됨 (새 롬은 'Wi-Fi 롬 추가'로 무선 전송)",
                    isReady = true,
                )

                // 2. Built-in Libretro 64-bit cores status
                SetupStatusCard(
                    title = "2. 내장 5개 기종 에뮬레이터 코어 (RetroArch 불필요)",
                    subtitle = if (uiState.isRetroArchInstalled) {
                        "FBNeo(오락실) · Nestopia(FC) · Snes9x(SFC) · mGBA(GBA) · PCSX ReARMed(PS1) 및 Neo Geo BIOS 탑재 완료!"
                    } else {
                        "일부 내장 코어가 누락되었습니다. GitHub에서 최신 올인원 APK를 업데이트해 주세요."
                    },
                    isReady = uiState.isRetroArchInstalled,
                )

                // 3. Controller & Virtual Pad Settings
                SetupStatusCard(
                    title = "3. 조이패드 키맵핑 · 가상패드 설정",
                    subtitle = "가상패드 모드: ${uiState.controllerConfig.virtualPadMode.label} · " +
                        if (uiState.connectedGamepads.isNotEmpty()) {
                            "연결됨 (${uiState.connectedGamepads.first().name})"
                        } else {
                            "조이패드 미연결"
                        },
                    isReady = true,
                ) {
                    DialogActionButton(
                        label = "조이패드 키맵핑 · 가상패드 설정 열기",
                        icon = Icons.Rounded.Tune,
                        accent = PrimaryCyan,
                        onClick = onOpenControllerSettings,
                        onBack = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // 4. GitHub OTA Auto-Update
                val update = uiState.availableUpdate
                val updateSubtitle = if (update != null) {
                    "새 버전 ${update.versionTag} 출시!\n${update.releaseNotes}"
                } else {
                    "현재 버전 v${uiState.currentVersion} · 새 릴리스가 올라오면 자동으로 알려드립니다."
                }
                SetupStatusCard(
                    title = "4. 앱 자동 업데이트 (GitHub Releases)",
                    subtitle = updateSubtitle,
                    isReady = update == null,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Inline download progress directly visible inside Section 4
                        uiState.downloadTask?.let { task ->
                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, PrimaryCyan),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = task.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${(task.progress * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = PrimaryCyan,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { task.progress },
                                        color = PrimaryCyan,
                                        trackColor = BackgroundDark,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp),
                                    )
                                }
                            }
                        }

                        if (!uiState.updateStatusMessage.isNullOrBlank()) {
                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.7f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = uiState.updateStatusMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = FocusCyan,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (update != null) {
                                DialogActionButton(
                                    label = if (uiState.downloadTask != null) "다운로드 중..." else "${update.versionTag} 자동 업데이트",
                                    icon = Icons.Rounded.SystemUpdate,
                                    accent = PrimaryCyan,
                                    enabled = uiState.downloadTask == null,
                                    onClick = onInstallAppUpdate,
                                    onBack = onDismiss,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            DialogActionButton(
                                label = if (uiState.isCheckingUpdate) "확인 중..." else "업데이트 확인",
                                icon = Icons.Rounded.SystemUpdate,
                                accent = SurfaceBorder,
                                enabled = !uiState.isCheckingUpdate && uiState.downloadTask == null,
                                onClick = onCheckUpdates,
                                onBack = onDismiss,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(firstActionFocus),
                            )
                        }
                        if (update != null) {
                            DialogActionButton(
                                label = "브라우저로 직접 받기 (차량 인앱 설치가 막힐 때)",
                                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                accent = SurfaceBorder,
                                enabled = uiState.downloadTask == null,
                                onClick = onOpenUpdateInBrowser,
                                onBack = onDismiss,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupStatusCard(
    title: String,
    subtitle: String,
    isReady: Boolean,
    actions: (@Composable () -> Unit)? = null,
) {
    Surface(
        color = BackgroundDark,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SurfaceBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (isReady) SuccessMint else ErrorCoral,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            if (actions != null) {
                Spacer(modifier = Modifier.height(2.dp))
                actions()
            }
        }
    }
}

@Composable
private fun DialogActionButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) FocusCyan else accent,
        label = "setupBtnBorder",
    )

    Surface(
        color = if (isFocused) SurfaceHighlight else SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 3.dp else 1.5.dp, borderColor),
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused }
            .focusable(enabled = enabled)
            .gamepadClickableKeys(
                onConfirm = { if (enabled) onClick() },
                onBack = onBack,
            )
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isFocused) FocusCyan else PrimaryCyan,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) TextPrimary else TextSecondary,
            )
        }
    }
}
