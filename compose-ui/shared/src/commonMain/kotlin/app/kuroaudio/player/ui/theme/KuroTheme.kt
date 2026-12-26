package app.kuroaudio.player.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * KuroAudio dark palette: flat tonal surfaces, muted clean accent, no wireframe borders.
 * Sans-Serif is used for every UI label; Monospace is reserved for technical numbers only.
 */
object KuroColors {
    val Background = Color(0xFF0E0E10)
    val Surface = Color(0xFF16161B)
    val SurfaceElevated = Color(0xFF1B1B21)
    val Hover = Color(0xFF23232B)
    val Border = Color(0xFF26262E)
    val Divider = Color(0xFF222229)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFF9A9AA6)
    val TextTertiary = Color(0xFF6E6E7A)
    val Accent = Color(0xFF7AA2F7)
    val AccentSoft = Color(0xFF222D44)
    val VuGreen = Color(0xFF10E856)
    val VuGreenDim = Color(0xFF092618)
    val VuRed = Color(0xFFFF2A2A)
    val VuRedDim = Color(0xFF2B0909)
    val BadgeHiRes = Color(0xFFE8B931)
    val BadgeDsd = Color(0xFFB57BFF)
    val BitPerfectMax = Color(0xFFEF4444)
    val BitPerfectNormal = Color(0xFF22C55E)
    val BitPerfectLow = Color(0xFF38BDF8)
    val BitPerfectNone = Color(0xFF6B7280)
    val Danger = Color(0xFFEF4444)
}

val KuroSans: FontFamily = FontFamily.SansSerif
val KuroMono: FontFamily = FontFamily.Monospace

private val KuroTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = KuroSans,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        letterSpacing = (-0.2).sp,
        color = KuroColors.TextPrimary,
    ),
    titleMedium = TextStyle(
        fontFamily = KuroSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        color = KuroColors.TextPrimary,
    ),
    bodyMedium = TextStyle(
        fontFamily = KuroSans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        color = KuroColors.TextSecondary,
    ),
    labelSmall = TextStyle(
        fontFamily = KuroSans,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.3.sp,
        color = KuroColors.TextSecondary,
    ),
)

@Composable
fun KuroTheme(
    accentColor: Color = KuroColors.Accent,
    content: @Composable () -> Unit,
) {
    val colorScheme = darkColorScheme(
        primary = accentColor,
        onPrimary = KuroColors.Background,
        background = KuroColors.Background,
        onBackground = KuroColors.TextPrimary,
        surface = KuroColors.Surface,
        onSurface = KuroColors.TextPrimary,
        surfaceVariant = KuroColors.SurfaceElevated,
        onSurfaceVariant = KuroColors.TextSecondary,
        outline = KuroColors.Border,
        outlineVariant = KuroColors.Border,
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = KuroTypography,
        content = content,
    )
}
