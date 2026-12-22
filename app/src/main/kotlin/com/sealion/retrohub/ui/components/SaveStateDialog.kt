package com.sealion.retrohub.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealion.retrohub.data.save.SaveSlotInfo
import com.sealion.retrohub.data.save.SaveStateManager
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.ErrorCoral
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SuccessMint
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.SurfaceHighlight
import com.sealion.retrohub.ui.theme.TextMuted
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun SaveStateDialog(
    gameTitle: String,
    slots: List<SaveSlotInfo>,
    onSaveToSlot: (Int) -> Unit,
    onLoadFromSlot: (Int) -> Unit,
    onDeleteSlot: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.5.dp, SurfaceBorder),
            modifier = Modifier
                .widthIn(max = 660.dp)
                .fillMaxWidth(0.92f),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "세이브 슬롯 관리",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = "$gameTitle · 기기 전원을 꺼도 영구 보관됩니다",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                    SlotActionButton(
                        label = "닫기",
                        icon = Icons.Rounded.Close,
                        accent = SurfaceBorder,
                        onClick = onDismiss,
                        onBack = onDismiss,
                    )
                }

                slots.forEach { slot ->
                    SaveSlotRow(
                        slot = slot,
                        onSave = { onSaveToSlot(slot.slotId) },
                        onLoad = { onLoadFromSlot(slot.slotId) },
                        onDelete = { onDeleteSlot(slot.slotId) },
                        onBack = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun SaveSlotRow(
    slot: SaveSlotInfo,
    onSave: () -> Unit,
    onLoad: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val isAuto = slot.slotId == SaveStateManager.AUTO_SLOT_ID
    Surface(
        color = BackgroundDark,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (slot.exists) PrimaryCyan.copy(alpha = 0.45f) else SurfaceBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = slot.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (slot.exists) {
                        "저장됨 · ${slot.timestampLabel} (${formatSlotSize(slot.sizeBytes)})"
                    } else {
                        "비어 있음"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (slot.exists) SuccessMint else TextMuted,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isAuto) {
                    SlotActionButton(
                        label = "저장",
                        icon = Icons.Rounded.Save,
                        accent = PrimaryCyan,
                        onClick = onSave,
                        onBack = onBack,
                    )
                }
                if (slot.exists) {
                    SlotActionButton(
                        label = "불러오기",
                        icon = Icons.Rounded.Restore,
                        accent = SuccessMint,
                        onClick = onLoad,
                        onBack = onBack,
                    )
                    SlotActionButton(
                        label = "삭제",
                        icon = Icons.Rounded.DeleteOutline,
                        accent = ErrorCoral,
                        onClick = onDelete,
                        onBack = onBack,
                    )
                }
            }
        }
    }
}

@Composable
private fun SlotActionButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    onBack: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) FocusCyan else accent,
        label = "slotBtnBorder",
    )

    Surface(
        color = if (isFocused) SurfaceHighlight else SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (isFocused) 2.5.dp else 1.2.dp, borderColor),
        modifier = Modifier
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onClick, onBack = onBack)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isFocused) FocusCyan else accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
            )
        }
    }
}

private fun formatSlotSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb) else "${bytes / 1024L} KB"
}
