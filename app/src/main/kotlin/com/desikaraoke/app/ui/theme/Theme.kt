package com.desikaraoke.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import java.util.Locale

object StageColors {
    val Background = Color(0xFF0B0D14)
    val Surface = Color(0xFF141824)
    val SurfaceVariant = Color(0xFF1E2436)
    val SaffronGold = Color(0xFFFFB300)
    val MagentaStage = Color(0xFFFF3D7F)
    val MintTeal = Color(0xFF00E5B0)
    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xFF9AA4BD)
    val ErrorRed = Color(0xFFFF5C6C)
}

private val DarkStageScheme = darkColorScheme(
    primary = StageColors.SaffronGold,
    onPrimary = Color(0xFF1A1200),
    secondary = StageColors.MagentaStage,
    onSecondary = Color.White,
    tertiary = StageColors.MintTeal,
    onTertiary = Color(0xFF002117),
    background = StageColors.Background,
    onBackground = StageColors.TextPrimary,
    surface = StageColors.Surface,
    onSurface = StageColors.TextPrimary,
    surfaceVariant = StageColors.SurfaceVariant,
    onSurfaceVariant = StageColors.TextSecondary,
    error = StageColors.ErrorRed,
    onError = Color.White
)

@Composable
fun DesiKaraokeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkStageScheme,
        content = content
    )
}

fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
