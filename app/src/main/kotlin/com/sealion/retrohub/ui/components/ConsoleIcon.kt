package com.sealion.retrohub.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.VideogameAsset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.sealion.retrohub.data.model.ConsoleTab
import com.sealion.retrohub.data.model.ConsoleType
import com.sealion.retrohub.ui.theme.PrimaryCyan

fun ConsoleType.iconVector(): ImageVector = when (this) {
    ConsoleType.ARCADE -> Icons.Rounded.SportsEsports
    ConsoleType.FC -> Icons.Rounded.VideogameAsset
    ConsoleType.SFC -> Icons.Rounded.Gamepad
    ConsoleType.GBA -> Icons.Rounded.Memory
    ConsoleType.PS1 -> Icons.Rounded.Album
}

fun ConsoleType.accentColor(): Color = Color(this.accentHex)

fun ConsoleTab.iconVector(): ImageVector =
    this.consoleType?.iconVector() ?: Icons.Rounded.Apps

fun ConsoleTab.accentColor(): Color =
    this.consoleType?.accentColor() ?: PrimaryCyan
