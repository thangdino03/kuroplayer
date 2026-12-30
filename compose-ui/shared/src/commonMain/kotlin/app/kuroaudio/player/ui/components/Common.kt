package app.kuroaudio.player.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.bridge.QualityTier
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroMono
import app.kuroaudio.player.ui.theme.KuroSans
import app.kuroaudio.player.ui.theme.decodeCoverImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Formatting helpers
// ---------------------------------------------------------------------------

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}

fun formatSampleRateKhz(hz: Int): String {
    if (hz <= 0) return "?kHz"
    val tenths = (hz + 50) / 100
    val whole = tenths / 10
    val frac = tenths % 10
    return if (frac == 0) "${whole}kHz" else "$whole.${frac}kHz"
}

fun formatSpecsLine(track: TrackModel): String {
    val bits = if (track.bitDepth > 0) "${track.bitDepth}-bit/" else ""
    val rate = formatSampleRateKhz(track.sampleRateHz)
    val kbps = if (track.bitrateKbps > 0) " • ${track.bitrateKbps} kbps" else ""
    return "$bits$rate$kbps"
}

fun formatDateAdded(epochMs: Long): String {
    if (epochMs <= 0L) return "—"
    var z = epochMs / 86_400_000L
    z += 719_468L
    val era = (if (z >= 0L) z else z - 146_096L) / 146_097L
    val doe = z - era * 146_097L
    val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
    val y = yoe + era * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val d = doy - (153L * mp + 2L) / 5L + 1L
    val m = mp + if (mp < 10L) 3L else -9L
    val year = y + if (m <= 2L) 1L else 0L
    return "${d.toString().padStart(2, '0')}/${m.toString().padStart(2, '0')}/$year"
}

private fun colorToHsv(c: Color): Triple<Float, Float, Float> {
    val r = c.red
    val g = c.green
    val b = c.blue
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val delta = mx - mn
    var h = when {
        delta <= 1e-5f -> 0f
        mx == r -> 60f * (((g - b) / delta) % 6f)
        mx == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    if (h < 0f) h += 360f
    val s = if (mx <= 1e-5f) 0f else delta / mx
    return Triple(h, s, mx)
}

private fun hsvToColor(h: Float, s: Float, v: Float): Color {
    val c = v * s
    val hp = ((h % 360f) + 360f) % 360f / 60f
    val x = c * (1f - abs(hp % 2f - 1f))
    val (r1, g1, b1) = when {
        hp < 1f -> Triple(c, x, 0f)
        hp < 2f -> Triple(x, c, 0f)
        hp < 3f -> Triple(0f, c, x)
        hp < 4f -> Triple(0f, x, c)
        hp < 5f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = v - c
    return Color((r1 + m).coerceIn(0f, 1f), (g1 + m).coerceIn(0f, 1f), (b1 + m).coerceIn(0f, 1f), 1f)
}

/**
 * Filters a cover-derived palette into a clean accent: boosts washed-out / muddy brown
 * tones into a readable mid-bright accent instead of using raw dark cover colors.
 */
fun extractAccentFromGradient(colors: List<Color>, fallback: Color): Color {
    if (colors.isEmpty()) return fallback
    var best: Triple<Float, Float, Float>? = null
    var bestScore = -1f
    for (c in colors) {
        val hsv = colorToHsv(c)
        val score = hsv.second * (1f - abs(hsv.third - 0.55f))
        if (score > bestScore) {
            bestScore = score
            best = hsv
        }
    }
    val (h, s, v) = best ?: return fallback
    if (s < 0.14f) return fallback
    // Muddy brown / olive hues: push saturation and brightness so it reads as a warm accent.
    val isBrownish = h in 15f..50f && s < 0.5f
    val newS = if (isBrownish) 0.52f else s.coerceIn(0.38f, 0.72f)
    val newV = if (isBrownish) max(v, 0.82f) else v.coerceIn(0.66f, 0.88f)
    return hsvToColor(h, newS, newV)
}

// ---------------------------------------------------------------------------
// Buttons / pills / controls
// ---------------------------------------------------------------------------

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    accent: Color = KuroColors.Accent,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    mono: Boolean = false,
) {
    val shape = RoundedCornerShape(50)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg = when {
        !enabled -> KuroColors.Surface.copy(alpha = 0.45f)
        selected -> accent.copy(alpha = 0.18f)
        hovered -> KuroColors.Hover
        else -> KuroColors.Surface
    }
    val fg = when {
        !enabled -> KuroColors.TextTertiary.copy(alpha = 0.6f)
        selected -> accent
        else -> KuroColors.TextSecondary
    }
    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .hoverable(source, enabled = enabled)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            fontFamily = if (mono) KuroMono else KuroSans,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun HoverIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = KuroColors.TextSecondary,
    hoverTint: Color = KuroColors.TextPrimary,
    size: Dp = 38.dp,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
    background: Color? = null,
    circle: Boolean = true,
    loading: Boolean = false,
) {
    val shape = if (circle) CircleShape else RoundedCornerShape(10.dp)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                when {
                    !enabled -> Color.Transparent
                    hovered -> KuroColors.Hover
                    background != null -> background
                    else -> Color.Transparent
                },
            )
            .hoverable(source, enabled = enabled)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(iconSize),
                color = if (enabled) tint else KuroColors.TextTertiary.copy(alpha = 0.4f),
                strokeWidth = 1.6.dp,
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    !enabled -> KuroColors.TextTertiary.copy(alpha = 0.4f)
                    hovered -> hoverTint
                    else -> tint
                },
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = KuroColors.Accent,
    enabled: Boolean = true,
) {
    val outer = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(outer)
            .background(KuroColors.Surface)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val source = remember { MutableInteractionSource() }
            val hovered by source.collectIsHoveredAsState()
            Box(
                modifier = Modifier
                    .clip(outer)
                    .background(
                        when {
                            selected -> accent.copy(alpha = 0.20f)
                            hovered && enabled -> KuroColors.Hover
                            else -> Color.Transparent
                        },
                    )
                    .hoverable(source, enabled = enabled)
                    .clickable(
                        enabled = enabled,
                        interactionSource = source,
                        indication = null,
                    ) { onSelect(index) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = when {
                        !enabled -> KuroColors.TextTertiary
                        selected -> accent
                        else -> KuroColors.TextSecondary
                    },
                    fontSize = 12.sp,
                    fontFamily = KuroSans,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun KuroSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = KuroColors.Accent,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = KuroColors.TextPrimary,
            checkedTrackColor = accent,
            checkedBorderColor = accent,
            uncheckedThumbColor = KuroColors.TextSecondary,
            uncheckedTrackColor = KuroColors.SurfaceElevated,
            uncheckedBorderColor = KuroColors.Border,
            disabledCheckedTrackColor = accent.copy(alpha = 0.4f),
            disabledUncheckedTrackColor = KuroColors.Surface,
        ),
    )
}

@Composable
fun SettingRow(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = KuroColors.TextPrimary,
                fontSize = 14.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Medium,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = KuroColors.TextTertiary,
                    fontSize = 12.sp,
                    fontFamily = KuroSans,
                    lineHeight = 17.sp,
                )
            }
        }
        trailing()
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(KuroColors.Surface)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (title != null) {
            Text(
                text = title,
                color = KuroColors.TextPrimary,
                fontSize = 16.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        content()
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = KuroColors.TextSecondary,
        fontSize = 13.sp,
        fontFamily = KuroSans,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(bottom = 2.dp),
    )
}

// ---------------------------------------------------------------------------
// Badges
// ---------------------------------------------------------------------------

@Composable
fun QualityBadge(tier: QualityTier, modifier: Modifier = Modifier) {
    val (label, fg) = when (tier) {
        QualityTier.LOSSLESS -> "LOSSLESS" to KuroColors.Accent
        QualityTier.HI_RES_LOSSLESS -> "HI-RES" to KuroColors.BadgeHiRes
        QualityTier.DSD -> "DSD" to KuroColors.BadgeDsd
        QualityTier.LOSSY -> "LOSSY" to KuroColors.TextTertiary
        QualityTier.UNKNOWN -> "UNKNOWN" to KuroColors.TextTertiary
    }
    BadgePill(text = label, color = fg, modifier = modifier)
}

@Composable
fun BadgePill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
    filled: Boolean = false,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) color else color.copy(alpha = 0.14f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (filled) KuroColors.Background else color,
            fontSize = 10.sp,
            fontFamily = if (mono) KuroMono else KuroSans,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// Static cover-derived background and cover helpers
// ---------------------------------------------------------------------------

/**
 * Static blurred-looking cover gradient (3 sampled tones) laid over #0E0E10.
 * Computed once per track from a tiny 40x40 sample — zero runtime shader cost.
 */
@Composable
fun StaticCoverBackground(
    gradient: List<Color>,
    modifier: Modifier = Modifier,
) {
    if (gradient.size < 3) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(KuroColors.Background)
            .background(
                Brush.verticalGradient(
                    0.0f to gradient[0].copy(alpha = 0.62f),
                    0.38f to gradient[1].copy(alpha = 0.34f),
                    0.72f to gradient[2].copy(alpha = 0.18f),
                    1.0f to KuroColors.Background,
                ),
            ),
    )
}

/** Small in-memory cache so library rows do not re-decode cover art while scrolling. */
object TrackCoverCache {
    private val cache = LinkedHashMap<String, ImageBitmap?>()
    private const val MAX_ENTRIES = 160

    suspend fun load(path: String, hasCover: Boolean): ImageBitmap? {
        if (!hasCover) return null
        cache[path]?.let { return it }
        if (cache.containsKey(path)) return cache[path]
        val decoded = withContext(Dispatchers.Default) {
            val bytes = runCatching { KuroEngine.getTrackCoverArt(path) }.getOrNull()
            if (bytes != null) runCatching { decodeCoverImageBitmap(bytes) }.getOrNull() else null
        }
        if (cache.size >= MAX_ENTRIES) {
            cache.keys.firstOrNull()?.let { cache.remove(it) }
        }
        cache[path] = decoded
        return decoded
    }
}

/** Lazily loads a small square cover image for a library/queue row. */
@Composable
fun TrackCoverThumb(
    track: TrackModel,
    modifier: Modifier = Modifier,
    corner: Dp = 6.dp,
) {
    val shape = RoundedCornerShape(corner)
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = track.path) {
        value = TrackCoverCache.load(track.path, track.hasCover)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(KuroColors.SurfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = KuroIcons.MusicNote,
                contentDescription = null,
                tint = KuroColors.TextTertiary.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun PillDot(color: Color, modifier: Modifier = Modifier, size: Dp = 7.dp) {
    Box(
        modifier = modifier
            .size(size)
            .background(color, CircleShape),
    )
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(KuroColors.Divider),
    )
}

/** Small pill showing e.g. "Đang quét..." with a tiny progress dot. */
@Composable
fun LoadingPill(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(KuroColors.SurfaceElevated)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(KuroColors.Accent, CircleShape),
        )
        Text(
            text = text,
            color = KuroColors.TextSecondary,
            fontSize = 11.sp,
            fontFamily = KuroSans,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun HoverRowLayout(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    corner: Dp = 8.dp,
    content: @Composable RowScope.(hovered: Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(corner))
            .background(if (hovered) KuroColors.Hover.copy(alpha = 0.72f) else Color.Transparent)
            .hoverable(source)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = source, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
        content = { content(hovered) },
    )
}

fun formatOffsetLabel(offsetMs: Long): String {
    val sign = if (offsetMs >= 0) "+" else "-"
    val absVal = abs(offsetMs)
    val tenths = absVal / 100
    return "$sign${tenths / 10}.${tenths % 10}s"
}

fun formatDbGain(gain: Float): String {
    val rounded = (gain * 10f).roundToInt()
    val sign = if (rounded > 0) "+" else ""
    val whole = rounded / 10
    val frac = abs(rounded % 10)
    return "$sign$whole.$frac dB"
}
