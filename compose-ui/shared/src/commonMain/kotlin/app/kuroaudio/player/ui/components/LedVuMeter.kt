package app.kuroaudio.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroMono
import kotlinx.coroutines.isActive
import kotlin.math.exp
import kotlin.math.max

private val VU_LABELS = listOf(
    "dB", "-20", "-18", "-15", "-12", "-9", "-6", "-3", "0", "+3", "+6", "+9", "+12",
)

/** 13 LED columns: 9 green (signal / -20..0) + 4 red (+3..+12). */
private val VU_THRESHOLDS = floatArrayOf(
    -24f, -20f, -18f, -15f, -12f, -9f, -6f, -3f, 0f, 3f, 6f, 9f, 12f,
)

private const val VU_LED_COUNT = 13
private const val VU_RED_START = 9

private val GREEN_LIT = Color(0xFF10E856)
private val GREEN_DIM = Color(0xFF092618)
private val RED_LIT = Color(0xFFFF2A2A)
private val RED_DIM = Color(0xFF2B0909)

/** Instant attack (zero latency), crisp exponential decay tau ~180 ms. */
private fun ballisticStep(current: Float, target: Float, dtSeconds: Float): Float {
    if (target >= current) return target
    val dt = dtSeconds.coerceIn(0f, 0.1f)
    val factor = 1f - exp(-dt / 0.180f)
    return current + (target - current) * factor
}

/** Maps a VU dB value to a fractional LED position in [0, 13]. */
private fun levelToLedPosition(level: Float): Float {
    if (level <= VU_THRESHOLDS[0]) return 0f
    if (level >= VU_THRESHOLDS[VU_LED_COUNT - 1]) return VU_LED_COUNT.toFloat()
    for (i in 0 until VU_LED_COUNT - 1) {
        val lo = VU_THRESHOLDS[i]
        val hi = VU_THRESHOLDS[i + 1]
        if (level >= lo && level < hi) {
            return i + (level - lo) / (hi - lo)
        }
    }
    return VU_LED_COUNT.toFloat()
}

/**
 * Classic stereo LED VU meter: black `#000000` panel with 10dp rounded corners, two rows of
 * square LEDs (L / R) and 13 columns `dB, -20 ... 0, +3 ... +12` (9 green + 4 red).
 *
 * Levels arrive already VU-scaled from Rust (0 VU ~= -12 dBFS, +12 VU at 0 dBFS). The meter
 * blends RMS with a weighted peak so normal masters reach 0 VU and transients flash the red
 * +3 LED. Animation is driven by VSync (`withFrameNanos`) with ballistic attack/decay and
 * stops immediately when the composable leaves the tree (VU hidden/off).
 */
@Composable
fun LedVuMeter(
    levels: VuSnapshot,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val latest = rememberUpdatedState(levels)
    val latestActive = rememberUpdatedState(active)
    var displayL by remember { mutableStateOf(-24f) }
    var displayR by remember { mutableStateOf(-24f) }

    LaunchedEffect(active) {
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                val dt = if (lastFrameNanos != 0L) {
                    ((frameNanos - lastFrameNanos) / 1_000_000_000.0).toFloat()
                } else {
                    0.016f
                }
                val snap = if (latestActive.value) {
                    runCatching { KuroEngine.getVuLevels() }.getOrDefault(latest.value)
                } else {
                    latest.value
                }
                val targetL: Float
                val targetR: Float
                if (latestActive.value) {
                    targetL = max(snap.leftRmsDb, snap.leftPeakDb - 4.5f).coerceIn(-30f, 12.6f)
                    targetR = max(snap.rightRmsDb, snap.rightPeakDb - 4.5f).coerceIn(-30f, 12.6f)
                } else {
                    targetL = -30f
                    targetR = -30f
                }
                displayL = ballisticStep(displayL, targetL, dt)
                displayR = ballisticStep(displayR, targetR, dt)
                lastFrameNanos = frameNanos
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLetter("L", GREEN_LIT.copy(alpha = 0.85f))
            Spacer(modifier = Modifier.width(6.dp))
            VuLedRow(level = displayL, modifier = Modifier.weight(1f).height(12.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.width(13.dp))
            Row(modifier = Modifier.weight(1f)) {
                VU_LABELS.forEachIndexed { index, label ->
                    Text(
                        text = label,
                        color = if (index >= VU_RED_START) RED_LIT.copy(alpha = 0.82f) else KuroColors.TextTertiary.copy(alpha = 0.9f),
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                        fontFamily = KuroMono,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLetter("R", RED_LIT.copy(alpha = 0.85f))
            Spacer(modifier = Modifier.width(6.dp))
            VuLedRow(level = displayR, modifier = Modifier.weight(1f).height(12.dp))
        }
    }
}

@Composable
private fun ChannelLetter(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 9.sp,
        lineHeight = 10.sp,
        fontFamily = KuroMono,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.width(7.dp),
    )
}

@Composable
private fun VuLedRow(level: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val hPad = 1.5.dp.toPx()
        val gap = 3.dp.toPx()
        val usable = size.width - hPad * 2f
        val cellW = ((usable - gap * (VU_LED_COUNT - 1)) / VU_LED_COUNT).coerceAtLeast(2f)
        val vPad = 2.5.dp.toPx()
        val cellH = (size.height - vPad * 2f).coerceAtLeast(3f)
        val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        val glowPad = 1.dp.toPx()
        val pos = levelToLedPosition(level)

        for (i in 0 until VU_LED_COUNT) {
            val amount = (pos - i).coerceIn(0f, 1f)
            val isRed = i >= VU_RED_START
            val lit = if (isRed) RED_LIT else GREEN_LIT
            val dim = if (isRed) RED_DIM else GREEN_DIM
            val x = hPad + i * (cellW + gap)

            // Thin low-alpha glow halo around lit LEDs (cheap rect, no blur shader).
            if (amount > 0.02f) {
                drawRoundRect(
                    color = lit.copy(alpha = 0.05f + 0.13f * amount),
                    topLeft = Offset(x - glowPad, vPad - glowPad),
                    size = Size(cellW + glowPad * 2f, cellH + glowPad * 2f),
                    cornerRadius = corner,
                )
            }
            // LED body fades smoothly at the edge (alpha blended between dim and lit).
            drawRoundRect(
                color = lerp(dim, lit, amount * amount * (3f - 2f * amount)),
                topLeft = Offset(x, vPad),
                size = Size(cellW, cellH),
                cornerRadius = corner,
            )
        }
    }
}
