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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.sealion.retrohub.ui.state.ErrorDialogState
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.ErrorCoral
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.PrimaryCyan
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary

@Composable
fun RetroArchErrorDialog(
    state: ErrorDialogState,
    onDismiss: () -> Unit,
    onInstallRetroArch: (() -> Unit)? = null,
) {
    val confirmFocusRequester = remember { FocusRequester() }

    LaunchedEffect(state) {
        confirmFocusRequester.requestFocus()
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.5.dp, SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = ErrorCoral,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                    )
                }

                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary,
                )

                if (!state.detail.isNullOrBlank()) {
                    Surface(
                        color = BackgroundDark,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SurfaceBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = PrimaryCyan,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                var isFocused by remember { mutableStateOf(false) }
                val borderColor by animateColorAsState(
                    targetValue = if (isFocused) FocusCyan else PrimaryCyan,
                    label = "dialogBtnBorder",
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                ) {
                    if (state.showInstallRetroArchAction && onInstallRetroArch != null) {
                        var isInstallFocused by remember { mutableStateOf(false) }
                        val installBorder by animateColorAsState(
                            targetValue = if (isInstallFocused) FocusCyan else PrimaryCyan,
                            label = "installBtnBorder",
                        )
                        Surface(
                            color = if (isInstallFocused) FocusCyan else PrimaryCyan.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(2.5.dp, installBorder),
                            modifier = Modifier
                                .onFocusChanged { isInstallFocused = it.isFocused }
                                .focusable()
                                .gamepadClickableKeys(onConfirm = onInstallRetroArch, onBack = onDismiss)
                                .clickable(onClick = onInstallRetroArch),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "RetroArch 자동 설치",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isInstallFocused) BackgroundDark else TextPrimary,
                                )
                            }
                        }
                    }

                    Surface(
                        color = if (isFocused) FocusCyan else SurfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(2.5.dp, borderColor),
                        modifier = Modifier
                            .width(120.dp)
                            .focusRequester(confirmFocusRequester)
                            .onFocusChanged { isFocused = it.isFocused }
                            .focusable()
                            .gamepadClickableKeys(onConfirm = onDismiss, onBack = onDismiss)
                            .clickable(onClick = onDismiss),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "닫기",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isFocused) BackgroundDark else TextPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}
