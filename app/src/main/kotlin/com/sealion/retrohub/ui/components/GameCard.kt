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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.sealion.retrohub.data.model.RomGame
import com.sealion.retrohub.ui.theme.BackgroundDark
import com.sealion.retrohub.ui.theme.FocusCyan
import com.sealion.retrohub.ui.theme.SurfaceBorder
import com.sealion.retrohub.ui.theme.SurfaceDark
import com.sealion.retrohub.ui.theme.SurfaceElevated
import com.sealion.retrohub.ui.theme.SurfaceHighlight
import com.sealion.retrohub.ui.theme.TextPrimary
import com.sealion.retrohub.ui.theme.TextSecondary
import java.io.File
import java.util.Locale

@Composable
fun GameCard(
    game: RomGame,
    onLaunch: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(targetValue = if (isFocused) 1.045f else 1f, label = "cardScale")
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) FocusCyan else SurfaceBorder,
        label = "cardBorder",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isFocused) SurfaceHighlight else SurfaceElevated,
        label = "cardContainer",
    )
    val accent = game.consoleType.accentColor()

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(if (isFocused) 3.5.dp else 1.5.dp, borderColor),
        shadowElevation = if (isFocused) 12.dp else 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .gamepadClickableKeys(onConfirm = onLaunch, onBack = onBack)
            .clickable(onClick = onLaunch),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.05f)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .background(SurfaceDark),
            ) {
                if (game.boxArtPath != null) {
                    SubcomposeAsyncImage(
                        model = File(game.boxArtPath),
                        contentDescription = game.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        loading = { FallbackBoxArt(game = game, accent = accent) },
                        error = { FallbackBoxArt(game = game, accent = accent) },
                    )
                } else {
                    FallbackBoxArt(game = game, accent = accent)
                }

                // Bottom gradient scrim for readability
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, BackgroundDark.copy(alpha = 0.85f))
                            )
                        ),
                )

                // Console badge (top-left)
                Surface(
                    color = BackgroundDark.copy(alpha = 0.84f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                ) {
                    Text(
                        text = game.consoleType.badgeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }

                // Focus indicator badge (top-right)
                if (isFocused) {
                    Surface(
                        color = FocusCyan,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = BackgroundDark,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "PLAY",
                                style = MaterialTheme.typography.labelMedium,
                                color = BackgroundDark,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = game.fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = formatFileSize(game.fileSizeBytes),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FallbackBoxArt(
    game: RomGame,
    accent: Color,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.24f),
                        SurfaceDark,
                        BackgroundDark,
                    )
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = game.consoleType.iconVector(),
                contentDescription = game.consoleType.displayName,
                tint = accent.copy(alpha = 0.9f),
                modifier = Modifier.size(64.dp),
            )
            Text(
                text = game.consoleType.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary,
            )
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        "${bytes / 1024L} KB"
    }
}
