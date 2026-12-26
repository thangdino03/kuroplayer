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

object KuroColors {
    val Background = Color(0xFF0E0E10)
    val Surface = Color(0xFF0E0E10)
    val SurfaceElevated = Color(0xFF141417)
    val Border = Color(0xFF242429)
    val TextPrimary = Color(0xFFF4F4F6)
    val TextSecondary = Color(0xFF8E8E98)
    val Accent = Color(0xFF10E856)
    val VuRed = Color(0xFFFF2A2A)
    val BadgeHiRes = Color(0xFFE8B931)
    val BadgeDsd = Color(0xFFB57BFF)
}

private val KuroTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        letterSpacing = 0.6.sp,
        color = KuroColors.TextPrimary,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        letterSpacing = 0.2.sp,
        color = KuroColors.TextPrimary,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        color = KuroColors.TextSecondary,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.8.sp,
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
