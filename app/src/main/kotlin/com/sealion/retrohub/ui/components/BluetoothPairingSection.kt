package com.sealion.retrohub.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sealion.retrohub.data.controller.BluetoothGamepadPairer
import com.sealion.retrohub.data.controller.BluetoothPadCandidate
import com.sealion.retrohub.data.controller.BluetoothPairState
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SuccessMint
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.SurfaceHighlight
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary

/**
 * "Pair a Bluetooth pad directly with the car" block shown inside [ControllerSettingsDialog].
 * Self-contained: owns its [BluetoothGamepadPairer] and runtime permission request.
 */
@Composable
fun BluetoothPairingSection() {
    val context = LocalContext.current
    val pairer = remember { BluetoothGamepadPairer(context) }
    val state by pairer.state.collectAsStateWithLifecycle()

    DisposableEffect(pairer) {
        if (pairer.hasPermissions()) pairer.start()
        onDispose { pairer.stop() }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        // Re-check instead of trusting the result map: startScan reports a missing permission itself.
        pairer.startScan()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "블루투스 패드 차량 직접 연결",
            style = MaterialTheme.typography.titleMedium,
            color = PrimaryCyan,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "패드를 페어링 모드(LED 빠르게 깜빡임)로 둔 뒤 검색하세요. " +
                "스마트폰 없이 차량 블루투스에 바로 연결합니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )

        if (!state.isSupported) {
            Text(
                text = "이 기기는 블루투스를 지원하지 않습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallControllerButton(
                label = if (state.isScanning) "검색 중..." else "패드 검색",
                icon = Icons.Rounded.BluetoothSearching,
                onClick = {
                    if (pairer.hasPermissions()) {
                        pairer.startScan()
                    } else {
                        permissionLauncher.launch(pairer.requiredPermissions())
                    }
                },
            )
            SmallControllerButton(
                label = "시스템 블루투스 설정",
                icon = Icons.Rounded.Settings,
                onClick = { pairer.openSystemBluetoothSettings(context) },
            )
        }

        state.message?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
            )
        }

        state.devices.forEach { device ->
            BluetoothDeviceRow(device = device, onClick = { pairer.pair(device.address) })
        }
    }
}

@Composable
private fun BluetoothDeviceRow(
    device: BluetoothPadCandidate,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        color = if (isFocused) SurfaceHighlight else BackgroundDark,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 2.5.dp else 1.dp, if (isFocused) FocusCyan else SurfaceBorder),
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
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (device.looksLikeGamepad) "게임패드 · ${device.address}" else device.address,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
            }
            val (label, color) = when (device.pairState) {
                BluetoothPairState.PAIRED -> "페어링됨 · 재연결" to SuccessMint
                BluetoothPairState.PAIRING -> "페어링 중..." to FocusCyan
                BluetoothPairState.NONE -> "페어링" to PrimaryCyan
            }
            Surface(color = SurfaceElevated, shape = RoundedCornerShape(8.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}
