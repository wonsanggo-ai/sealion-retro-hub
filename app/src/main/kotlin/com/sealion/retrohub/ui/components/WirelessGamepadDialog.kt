package com.sealion.retrohub.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealion.retrohub.data.controller.InputDeviceDiagnostic
import com.sealion.retrohub.data.controller.UsbDeviceDiagnostic
import com.sealion.retrohub.data.server.WifiGamepadServerState
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.ErrorCoral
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
fun WirelessGamepadDialog(
    serverState: WifiGamepadServerState,
    usbDevices: List<UsbDeviceDiagnostic>,
    inputDiagnostics: List<InputDeviceDiagnostic>,
    usbStatusMessage: String?,
    onStartWifiServer: () -> Unit,
    onStopWifiServer: () -> Unit,
    onRefreshUsb: () -> Unit,
    onConnectUsbDevice: (Int) -> Unit,
    onDisconnectUsbDevice: (Int) -> Unit,
    onDismiss: () -> Unit,
    onOpenPhoneControllerMode: (() -> Unit)? = null,
) {
    var selectedTab by remember { mutableStateOf(0) } // 0 = Wi-Fi Bridge, 1 = USB Direct & Diagnostics

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.5.dp, SurfaceBorder),
            modifier = Modifier
                .widthIn(max = 780.dp)
                .fillMaxWidth(0.94f),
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
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .background(FocusCyanSoft, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SportsEsports,
                                contentDescription = null,
                                tint = PrimaryCyan,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "씨라이언 7 게임패드 연결 (Wi-Fi · USB 직결)",
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = "블루투스 차단 우회: 스마트폰 브릿지 또는 USB Host 직결",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                    }

                    DialogPillButton(
                        label = "닫기",
                        icon = Icons.Rounded.Close,
                        onClick = onDismiss,
                    )
                }

                // Mode Tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ModeTabButton(
                        title = "① 스마트폰 Wi-Fi · 블루투스 브릿지 (${serverState.connectedClients.size})",
                        icon = Icons.Rounded.PhonelinkSetup,
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1f),
                    )
                    ModeTabButton(
                        title = "② 유선 USB 직결 · 포트 진단 (${usbDevices.size})",
                        icon = Icons.Rounded.Usb,
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            onRefreshUsb()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                HorizontalDivider(color = SurfaceBorder)

                if (selectedTab == 0) {
                    WifiBridgeTabContent(
                        serverState = serverState,
                        onStart = onStartWifiServer,
                        onStop = onStopWifiServer,
                        onOpenPhoneControllerMode = onOpenPhoneControllerMode,
                    )
                } else {
                    UsbDirectTabContent(
                        usbDevices = usbDevices,
                        inputDiagnostics = inputDiagnostics,
                        usbStatusMessage = usbStatusMessage,
                        onRefresh = onRefreshUsb,
                        onConnectUsb = onConnectUsbDevice,
                        onDisconnectUsb = onDisconnectUsbDevice,
                    )
                }
            }
        }
    }
}

@Composable
private fun WifiBridgeTabContent(
    serverState: WifiGamepadServerState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenPhoneControllerMode: (() -> Unit)? = null,
) {
    var useAppPairingQr by remember { mutableStateOf(true) }
    val primaryUrl = serverState.urls.firstOrNull().orEmpty()
    val allHosts = serverState.urls.mapNotNull { url ->
        url.removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .substringBefore(":")
            .takeIf { it.isNotBlank() }
    }.distinct()
    val primaryHost = allHosts.firstOrNull().orEmpty()
    val appPairingQrContent = if (primaryHost.isNotBlank() && serverState.port > 0) {
        buildString {
            append("sealionhub://pair?host=")
            append(primaryHost)
            append("&port=")
            append(serverState.port)
            if (allHosts.size > 1) {
                append("&ips=")
                append(allHosts.joinToString(","))
            }
        }
    } else {
        primaryUrl
    }
    val activeQrContent = if (useAppPairingQr) appPairingQrContent else primaryUrl

    if (onOpenPhoneControllerMode != null) {
        Surface(
            color = SuccessMint.copy(alpha = 0.14f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.5.dp, SuccessMint),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenPhoneControllerMode),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "📱 [발신 모드] 스마트폰에서 여기를 누르세요 (QR 스캔 연결)",
                        style = MaterialTheme.typography.titleMedium,
                        color = SuccessMint,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "스마트폰에 연결된 블루투스 패드(8BitDo·M9-HD)를 씨라이언 7로 보냅니다. 발신 모드에서 차량 QR을 스캔하면 즉시 페어링됩니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                DialogPillButton(
                    label = "발신 모드 열기",
                    icon = Icons.Rounded.QrCodeScanner,
                    onClick = onOpenPhoneControllerMode,
                )
            }
        }
    }

    if (serverState.error != null) {
        Surface(
            color = BackgroundDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, ErrorCoral),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "무선 패드 서버 오류: ${serverState.error}",
                style = MaterialTheme.typography.bodyLarge,
                color = ErrorCoral,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    Surface(
        color = BackgroundDark,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.5.dp, if (serverState.isRunning) PrimaryCyan else SurfaceBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (serverState.isRunning && activeQrContent.isNotBlank()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QrCodeImage(
                        content = activeQrContent,
                        size = 186.dp,
                    )
                    Text(
                        text = if (useAppPairingQr) "앱 전용 페어링 QR" else "웹 터치패드 QR",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (useAppPairingQr) SuccessMint else PrimaryCyan,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (serverState.isRunning) {
                            "🚗 [수신 모드] 씨라이언 7 대기 중 (닫아도 유지)"
                        } else {
                            "🚗 [수신 모드] 서버 꺼짐"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (serverState.isRunning) SuccessMint else TextSecondary,
                        fontWeight = FontWeight.Bold,
                    )
                    DialogPillButton(
                        label = if (serverState.isRunning) "수신 중지" else "수신 시작",
                        icon = Icons.Rounded.PhonelinkSetup,
                        onClick = if (serverState.isRunning) onStop else onStart,
                    )
                }

                // Toggle between App QR (direct PhoneControllerActivity pairing) and Web Touchpad QR
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = if (useAppPairingQr) SuccessMint.copy(alpha = 0.22f) else SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (useAppPairingQr) SuccessMint else SurfaceBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { useAppPairingQr = true },
                    ) {
                        Text(
                            text = "앱 QR (블루투스 패드)",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (useAppPairingQr) SuccessMint else TextSecondary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                    Surface(
                        color = if (!useAppPairingQr) FocusCyanSoft else SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (!useAppPairingQr) PrimaryCyan else SurfaceBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { useAppPairingQr = false },
                    ) {
                        Text(
                            text = "웹 QR (브라우저 터치)",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!useAppPairingQr) PrimaryCyan else TextSecondary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }

                if (serverState.isRunning) {
                    serverState.urls.forEach { url ->
                        Text(
                            text = url,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = FocusCyan,
                        )
                    }
                }

                Text(
                    text = "1. 씨라이언 7은 이 [수신 모드] 화면에 QR 코드를 띄워둡니다.\n" +
                        "2. 스마트폰(또는 공폰)에서 위 초록색 [발신 모드 열기] → [QR 스캔 연결]로 비추면 IP 입력 없이 즉시 페어링됩니다.\n" +
                        "3. 폰 기본 카메라로 '앱 QR'을 스캔해도 앱 발신 모드가 바로 열리며 연결됩니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            }
        }
    }

    // Connected Wireless Clients
    Surface(
        color = BackgroundDark,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (serverState.connectedClients.isNotEmpty()) SuccessMint.copy(alpha = 0.7f) else SurfaceBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "연결된 무선 컨트롤러 (${serverState.connectedClients.size}명)",
                style = MaterialTheme.typography.titleMedium,
                color = if (serverState.connectedClients.isNotEmpty()) SuccessMint else TextSecondary,
                fontWeight = FontWeight.Bold,
            )
            if (serverState.connectedClients.isEmpty()) {
                Text(
                    text = "아직 연결된 스마트폰이 없습니다. 위 QR 코드를 스캔하면 즉시 연결됩니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            } else {
                serverState.connectedClients.forEach { client ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = SuccessMint,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "${client.playerPort + 1}P · ${client.name}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Surface(
                            color = if (client.hasBluetoothPad) SuccessMint.copy(alpha = 0.2f) else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = if (client.hasBluetoothPad) "블루투스 브릿지" else "터치 패드",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (client.hasBluetoothPad) SuccessMint else PrimaryCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsbDirectTabContent(
    usbDevices: List<UsbDeviceDiagnostic>,
    inputDiagnostics: List<InputDeviceDiagnostic>,
    usbStatusMessage: String?,
    onRefresh: () -> Unit,
    onConnectUsb: (Int) -> Unit,
    onDisconnectUsb: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "USB Host 장치 (커널 드라이버 우회 직결)",
            style = MaterialTheme.typography.titleMedium,
            color = PrimaryCyan,
            fontWeight = FontWeight.Bold,
        )
        DialogPillButton(
            label = "다시 스캔",
            icon = Icons.Rounded.Refresh,
            onClick = onRefresh,
        )
    }

    if (!usbStatusMessage.isNullOrBlank()) {
        Surface(
            color = FocusCyanSoft,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, PrimaryCyan),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = usbStatusMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(12.dp),
            )
        }
    }

    if (usbDevices.isEmpty()) {
        Surface(
            color = BackgroundDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Color(0xFFFFA726)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = Color(0xFFFFA726),
                    modifier = Modifier.size(24.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "감지된 USB 장치가 없습니다 (0개)",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFFFA726),
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "• 충전 전용 포트에 꽂으면 감지되지 않습니다. 센터콘솔 하단의 USB 데이터 아이콘 포트를 사용해 주세요.\n" +
                            "• USB 포트 자체가 막혀 있거나 인식이 안 되면 ①번 [스마트폰 Wi-Fi · 블루투스 브릿지]를 사용하시면 100% 동작합니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            usbDevices.forEach { dev ->
                Surface(
                    color = BackgroundDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (dev.isConnectedDirect) SuccessMint else SurfaceBorder,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dev.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "ID ${dev.vidPidHex} · ${dev.protocol.label}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (dev.isConnectedDirect) SuccessMint else TextSecondary,
                            )
                        }
                        if (dev.isConnectedDirect) {
                            DialogPillButton(
                                label = "직결 해제",
                                icon = Icons.Rounded.Close,
                                onClick = { onDisconnectUsb(dev.deviceId) },
                            )
                        } else if (dev.isGamepadCandidate) {
                            DialogPillButton(
                                label = "USB 직결 연결",
                                icon = Icons.Rounded.Usb,
                                onClick = { onConnectUsb(dev.deviceId) },
                            )
                        }
                    }
                }
            }
        }
    }

    HorizontalDivider(color = SurfaceBorder)

    // System InputDevice diagnostics
    Text(
        text = "안드로이드 시스템 입력 장치 진단 (${inputDiagnostics.size}개)",
        style = MaterialTheme.typography.titleMedium,
        color = TextPrimary,
        fontWeight = FontWeight.Bold,
    )
    if (inputDiagnostics.isEmpty()) {
        Text(
            text = "외부 입력 장치(게임패드/키보드/동글)가 안드로이드에 잡히지 않았습니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )
    } else {
        Surface(
            color = BackgroundDark,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                inputDiagnostics.take(8).forEach { diag ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = diag.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (diag.isRecognizedGamepad) SuccessMint else TextPrimary,
                        )
                        Text(
                            text = diag.sourceSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeTabButton(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = if (selected) FocusCyanSoft else BackgroundDark,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) PrimaryCyan else SurfaceBorder),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) PrimaryCyan else TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) TextPrimary else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun DialogPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        color = if (isFocused) SurfaceHighlight else SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (isFocused) 2.dp else 1.dp, if (isFocused) FocusCyan else SurfaceBorder),
        modifier = Modifier
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = PrimaryCyan,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
            )
        }
    }
}
