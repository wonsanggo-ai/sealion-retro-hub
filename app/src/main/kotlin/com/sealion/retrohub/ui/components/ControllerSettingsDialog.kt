package com.sealion.retrohub.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealion.retrohub.data.controller.ConnectedGamepadInfo
import com.sealion.retrohub.data.controller.ControllerConfig
import com.sealion.retrohub.data.controller.ControllerSettingsRepository
import com.sealion.retrohub.data.controller.RetroButton
import com.sealion.retrohub.data.controller.VirtualPadMode
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.FocusCyanSoft
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SuccessMint
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.SurfaceHighlight
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary

@Composable
fun ControllerSettingsDialog(
    config: ControllerConfig,
    connectedGamepads: List<ConnectedGamepadInfo>,
    capturingButton: RetroButton?,
    onStartCapture: (RetroButton) -> Unit,
    onCancelCapture: () -> Unit,
    onKeyCaptured: (RetroButton, Int) -> Unit,
    onSelectVirtualPadMode: (VirtualPadMode) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit,
    onSwapPlayers: (() -> Unit)? = null,
) {
    Dialog(
        onDismissRequest = {
            if (capturingButton != null) onCancelCapture() else onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.5.dp, SurfaceBorder),
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth(0.94f)
                .onPreviewKeyEvent { keyEvent ->
                    if (capturingButton != null && keyEvent.type == KeyEventType.KeyDown) {
                        val code = keyEvent.nativeKeyEvent.keyCode
                        if (code == AndroidKeyEvent.KEYCODE_BACK) {
                            onCancelCapture()
                        } else if (code != AndroidKeyEvent.KEYCODE_UNKNOWN) {
                            onKeyCaptured(capturingButton, code)
                        }
                        true
                    } else {
                        false
                    }
                },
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SportsEsports,
                            contentDescription = null,
                            tint = PrimaryCyan,
                            modifier = Modifier.size(28.dp),
                        )
                        Column {
                            Text(
                                text = "조이패드 · 가상패드 설정",
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = if (connectedGamepads.isNotEmpty()) {
                                    connectedGamepads.joinToString("  |  ") { pad ->
                                        "${pad.playerPort + 1}P: ${pad.name}"
                                    }
                                } else {
                                    "연결된 조이패드 없음 (최대 4인 블루투스/USB 패드 자동 인식)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (connectedGamepads.isNotEmpty()) SuccessMint else TextSecondary,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (connectedGamepads.size >= 2 && onSwapPlayers != null) {
                            SmallControllerButton(
                                label = "1P↔2P 교체",
                                icon = Icons.Rounded.SwapHoriz,
                                onClick = onSwapPlayers,
                            )
                        }
                        SmallControllerButton(
                            label = "닫기",
                            icon = Icons.Rounded.Close,
                            onClick = onDismiss,
                        )
                    }
                }

                // Active key capture banner
                if (capturingButton != null) {
                    Surface(
                        color = FocusCyanSoft,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(2.dp, FocusCyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onCancelCapture),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "[${capturingButton.displayName}] 키 입력 대기 중...",
                                style = MaterialTheme.typography.titleMedium,
                                color = FocusCyan,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "조이패드에서 매핑할 버튼을 눌러주세요. (취소하려면 이 배너를 터치하거나 뒤로가기)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                            )
                        }
                    }
                }

                // Section 1: Virtual Touch Pad Mode
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "가상 터치 패드 표시",
                        style = MaterialTheme.typography.titleMedium,
                        color = PrimaryCyan,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        VirtualPadMode.entries.forEach { mode ->
                            val selected = config.virtualPadMode == mode
                            VirtualPadModeChip(
                                mode = mode,
                                selected = selected,
                                onClick = { onSelectVirtualPadMode(mode) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Text(
                        text = config.virtualPadMode.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }

                HorizontalDivider(color = SurfaceBorder)

                // Section 2: Direct Bluetooth pairing with the head unit (no phone bridge needed)
                BluetoothPairingSection()

                HorizontalDivider(color = SurfaceBorder)

                // Section 3: Joypad Key Mapping
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "조이패드 키맵핑",
                            style = MaterialTheme.typography.titleMedium,
                            color = PrimaryCyan,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "항목을 선택한 뒤 조이패드 버튼을 누르면 바로 변경됩니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                    SmallControllerButton(
                        label = "초기화",
                        icon = Icons.Rounded.RestartAlt,
                        onClick = onResetDefaults,
                    )
                }

                // 2-column grid of buttons for fast selection on 15.6" & mobile screens
                val rows = RetroButton.entries.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            pair.forEach { button ->
                                val mappedCode = config.keyMappings[button] ?: button.defaultKeyCode
                                KeyMappingRowItem(
                                    button = button,
                                    mappedKeyLabel = ControllerSettingsRepository.formatKeyCodeName(mappedCode),
                                    isCapturing = capturingButton == button,
                                    onClick = { onStartCapture(button) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VirtualPadModeChip(
    mode: VirtualPadMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused -> FocusCyan
            selected -> PrimaryCyan
            else -> SurfaceBorder
        },
        label = "vpadBorder",
    )

    Surface(
        color = when {
            isFocused -> SurfaceHighlight
            selected -> FocusCyanSoft
            else -> BackgroundDark
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused || selected) 2.5.dp else 1.dp, borderColor),
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = PrimaryCyan,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(6.dp))
            }
            Text(
                text = mode.label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected || isFocused) TextPrimary else TextSecondary,
            )
        }
    }
}

@Composable
private fun KeyMappingRowItem(
    button: RetroButton,
    mappedKeyLabel: String,
    isCapturing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = when {
            isCapturing -> FocusCyan
            isFocused -> FocusCyan
            else -> SurfaceBorder
        },
        label = "mapRowBorder",
    )

    Surface(
        color = when {
            isCapturing -> FocusCyanSoft
            isFocused -> SurfaceHighlight
            else -> BackgroundDark
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused || isCapturing) 2.5.dp else 1.dp, borderColor),
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = button.displayName,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                color = if (isCapturing) FocusCyan else SurfaceElevated,
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = if (isCapturing) "입력 대기..." else mappedKeyLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCapturing) BackgroundDark else PrimaryCyan,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
internal fun SmallControllerButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        color = if (isFocused) SurfaceHighlight else SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (isFocused) 2.5.dp else 1.dp, if (isFocused) FocusCyan else SurfaceBorder),
        modifier = Modifier
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = PrimaryCyan,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
            )
        }
    }
}
