package com.sealion.retrohub.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Wifi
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealion.retrohub.data.model.ConsoleTab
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
fun ConsoleSideRail(
    selectedTab: ConsoleTab,
    countForTab: (ConsoleTab) -> Int,
    isLoading: Boolean,
    hasSetupAlert: Boolean,
    wirelessPadCount: Int,
    firstTabFocusRequester: FocusRequester,
    onSelectTab: (ConsoleTab) -> Unit,
    onRefresh: () -> Unit,
    onOpenWirelessGamepad: () -> Unit,
    onOpenWifiUpload: () -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = SurfaceDark,
        border = BorderStroke(1.dp, SurfaceBorder),
        modifier = modifier
            .width(256.dp)
            .fillMaxHeight(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 16.dp, vertical = 20.dp),
        ) {
            BrandHeader()

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = SurfaceBorder)
            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ConsoleTab.entries) { tab ->
                    val isSelected = tab == selectedTab
                    ConsoleRailTabItem(
                        tab = tab,
                        count = countForTab(tab),
                        selected = isSelected,
                        onClick = { onSelectTab(tab) },
                        modifier = if (tab == ConsoleTab.ALL) {
                            Modifier.focusRequester(firstTabFocusRequester)
                        } else {
                            Modifier
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = SurfaceBorder)
            Spacer(modifier = Modifier.height(14.dp))

            WirelessGamepadActionButton(
                connectedCount = wirelessPadCount,
                onClick = onOpenWirelessGamepad,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(10.dp))

            WifiUploadActionButton(
                onClick = onOpenWifiUpload,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(10.dp))

            RefreshActionButton(
                isLoading = isLoading,
                onClick = onRefresh,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(10.dp))

            SetupActionButton(
                hasAlert = hasSetupAlert,
                onClick = onOpenSetup,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun ConsoleTopBar(
    selectedTab: ConsoleTab,
    countForTab: (ConsoleTab) -> Int,
    isLoading: Boolean,
    hasSetupAlert: Boolean,
    wirelessPadCount: Int,
    firstTabFocusRequester: FocusRequester,
    onSelectTab: (ConsoleTab) -> Unit,
    onRefresh: () -> Unit,
    onOpenWirelessGamepad: () -> Unit,
    onOpenWifiUpload: () -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = SurfaceDark,
        border = BorderStroke(1.dp, SurfaceBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandHeader()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WirelessGamepadActionButton(
                        connectedCount = wirelessPadCount,
                        onClick = onOpenWirelessGamepad,
                    )
                    WifiUploadActionButton(
                        onClick = onOpenWifiUpload,
                    )
                    SetupActionButton(
                        hasAlert = hasSetupAlert,
                        onClick = onOpenSetup,
                    )
                    RefreshActionButton(
                        isLoading = isLoading,
                        onClick = onRefresh,
                    )
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(ConsoleTab.entries) { tab ->
                    ConsoleTopTabChip(
                        tab = tab,
                        count = countForTab(tab),
                        selected = tab == selectedTab,
                        onClick = { onSelectTab(tab) },
                        modifier = if (tab == ConsoleTab.ALL) {
                            Modifier.focusRequester(firstTabFocusRequester)
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BrandHeader() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(FocusCyanSoft, RoundedCornerShape(12.dp)),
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
                text = "SEALION 7",
                style = MaterialTheme.typography.labelMedium,
                color = PrimaryCyan,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "RETRO HUB",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

@Composable
private fun ConsoleRailTabItem(
    tab: ConsoleTab,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(targetValue = if (isFocused) 1.03f else 1f, label = "tabScale")
    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused -> FocusCyan
            selected -> tab.accentColor().copy(alpha = 0.75f)
            else -> Color.Transparent
        },
        label = "tabBorder",
    )
    val containerColor by animateColorAsState(
        targetValue = when {
            isFocused -> SurfaceHighlight
            selected -> SurfaceElevated
            else -> Color.Transparent
        },
        label = "tabBg",
    )

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 3.dp else 1.5.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = tab.iconVector(),
                contentDescription = tab.label,
                tint = if (selected || isFocused) tab.accentColor() else TextSecondary,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = tab.label,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected || isFocused) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .background(
                        color = if (selected || isFocused) {
                            tab.accentColor().copy(alpha = 0.22f)
                        } else {
                            BackgroundDark.copy(alpha = 0.7f)
                        },
                        shape = CircleShape,
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected || isFocused) TextPrimary else TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun ConsoleTopTabChip(
    tab: ConsoleTab,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(targetValue = if (isFocused) 1.05f else 1f, label = "chipScale")
    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused -> FocusCyan
            selected -> tab.accentColor()
            else -> SurfaceBorder
        },
        label = "chipBorder",
    )

    Surface(
        color = if (selected || isFocused) SurfaceHighlight else SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 3.dp else 1.5.dp, borderColor),
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = tab.iconVector(),
                contentDescription = tab.label,
                tint = if (selected || isFocused) tab.accentColor() else TextSecondary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "${tab.label} ($count)",
                style = MaterialTheme.typography.labelLarge,
                color = if (selected || isFocused) TextPrimary else TextSecondary,
            )
        }
    }
}

@Composable
fun RefreshActionButton(
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(targetValue = if (isFocused) 1.04f else 1f, label = "refreshScale")
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) FocusCyan else PrimaryCyan.copy(alpha = 0.45f),
        label = "refreshBorder",
    )

    Surface(
        color = if (isFocused) SurfaceHighlight else SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 3.dp else 1.5.dp, borderColor),
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(enabled = !isLoading, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "새로고침",
                tint = PrimaryCyan,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (isLoading) "스캔 중..." else "새로고침",
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
            )
        }
    }
}

@Composable
fun SetupActionButton(
    hasAlert: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(targetValue = if (isFocused) 1.04f else 1f, label = "setupScale")
    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused -> FocusCyan
            hasAlert -> Color(0xFFFFA726)
            else -> SurfaceBorder
        },
        label = "setupBorder",
    )

    Surface(
        color = if (isFocused) SurfaceHighlight else SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 3.dp else 1.5.dp, borderColor),
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "설정 및 업데이트",
                tint = if (hasAlert) Color(0xFFFFA726) else PrimaryCyan,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (hasAlert) "설정 · 업데이트!" else "설정 · 업데이트",
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
            )
        }
    }
}

@Composable
fun WifiUploadActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(targetValue = if (isFocused) 1.04f else 1f, label = "wifiScale")
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) FocusCyan else PrimaryCyan,
        label = "wifiBorder",
    )

    Surface(
        color = if (isFocused) FocusCyan else FocusCyanSoft,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 3.dp else 1.5.dp, borderColor),
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Wifi,
                contentDescription = "Wi-Fi 롬 추가",
                tint = if (isFocused) BackgroundDark else PrimaryCyan,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Wi-Fi 롬 추가",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (isFocused) BackgroundDark else TextPrimary,
            )
        }
    }
}

@Composable
fun WirelessGamepadActionButton(
    connectedCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(targetValue = if (isFocused) 1.04f else 1f, label = "wpadScale")
    val hasActive = connectedCount > 0
    val accent = if (hasActive) SuccessMint else PrimaryCyan
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) FocusCyan else accent,
        label = "wpadBorder",
    )

    Surface(
        color = when {
            isFocused -> FocusCyan
            hasActive -> SuccessMint.copy(alpha = 0.16f)
            else -> SurfaceElevated
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isFocused) 3.dp else 1.5.dp, borderColor),
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.SportsEsports,
                contentDescription = "무선·USB 패드",
                tint = if (isFocused) BackgroundDark else accent,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (hasActive) "무선·USB 패드 (${connectedCount}P)" else "무선·USB 패드",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (isFocused) BackgroundDark else TextPrimary,
            )
        }
    }
}
