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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.ui.theme.KuroMono
import kotlinx.coroutines.isActive
import kotlin.math.exp
import kotlin.math.max

private val VU_LABELS = listOf(
    "dB", "-20", "-18", "-15", "-12", "-9", "-6", "-3", "0", "+3", "+6", "+9", "+12",
)

/** 13 LED columns: 9 green (dB / -20..0) + 4 red (+3..+12). */
private val VU_THRESHOLDS = floatArrayOf(
    -24f, -20f, -18f, -15f, -12f, -9f, -6f, -3f, 0f, 3f, 6f, 9f, 12f,
)

private const val VU_LED_COUNT = 13
private const val VU_RED_START = 9
private val VU_LABEL_COL_WIDTH = 14.dp
private val VU_LABEL_GAP = 4.dp
private val VU_CELL_GAP = 2.5.dp

private val GREEN_LIT = Color(0xFF00E54F)
private val GREEN_DIM = Color(0xFF003B14)
private val RED_LIT = Color(0xFFFF0000)
private val RED_DIM = Color(0xFF6E0000)
private val MINT_LABEL = Color(0xFF5CE6A8)

/** Instant attack (zero latency), crisp exponential decay tau ~180 ms. */
private fun ballisticStep(current: Float, target: Float, dtSeconds: Float): Float {
    if (target >= current) return target
    val dt = dtSeconds.coerceIn(0f, 0.1f)
    val factor = 1f - exp(-dt / 0.180f)
    return current + (target - current) * factor
}

/**
 * Classic stereo LED VU meter on `#000000` with aligned top/bottom hairline borders sharing
 * the exact horizontal coordinate system of the label column (`L`/`R`) and 13 square LED cells.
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
                    targetL = max(snap.leftRmsDb, snap.leftPeakDb - 4.5f).coerceIn(-30f, 12f)
                    targetR = max(snap.rightRmsDb, snap.rightPeakDb - 4.5f).coerceIn(-30f, 12f)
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
        // Top hairline border aligned from left edge of 'L' to right edge of '+12'
        VuBorderBar(level = displayL, modifier = Modifier.fillMaxWidth().height(2.dp))

        // Channel L row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLetter("L")
            Spacer(modifier = Modifier.width(VU_LABEL_GAP))
            VuLedRow(level = displayL, modifier = Modifier.weight(1f).height(12.dp))
        }

        // Scale labels row aligned strictly with the 13 LED cells
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.width(VU_LABEL_COL_WIDTH + VU_LABEL_GAP))
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(VU_CELL_GAP),
            ) {
                VU_LABELS.forEach { label ->
                    Text(
                        text = label,
                        color = MINT_LABEL,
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

        // Channel R row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLetter("R")
            Spacer(modifier = Modifier.width(VU_LABEL_GAP))
            VuLedRow(level = displayR, modifier = Modifier.weight(1f).height(12.dp))
        }

        // Bottom hairline border aligned from left edge of 'R' to right edge of '+12'
        VuBorderBar(level = displayR, modifier = Modifier.fillMaxWidth().height(2.dp))
    }
}

@Composable
private fun ChannelLetter(text: String) {
    Text(
        text = text,
        color = MINT_LABEL,
        fontSize = 9.sp,
        lineHeight = 10.sp,
        fontFamily = KuroMono,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Start,
        modifier = Modifier.width(VU_LABEL_COL_WIDTH),
    )
}

/**
 * Contiguous hairline border split at the exact midpoints of the gaps between adjacent LED cells.
 * Segment 0 covers the label column (`L`/`R`) + cell `dB` and follows cell `dB`'s lit state.
 */
@Composable
private fun VuBorderBar(level: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val labelOffsetPx = (VU_LABEL_COL_WIDTH + VU_LABEL_GAP).toPx()
        val gapPx = VU_CELL_GAP.toPx()
        val halfGapPx = gapPx * 0.5f
        val ledAreaW = (size.width - labelOffsetPx).coerceAtLeast(1f)
        val cellW = ((ledAreaW - gapPx * (VU_LED_COUNT - 1)) / VU_LED_COUNT).coerceAtLeast(1f)

        for (i in 0 until VU_LED_COUNT) {
            val isRed = i >= VU_RED_START
            val isLit = level >= VU_THRESHOLDS[i]
            val color = when {
                isRed && isLit -> RED_LIT
                isRed -> RED_DIM
                isLit -> GREEN_LIT
                else -> GREEN_DIM
            }

            val startX = if (i == 0) {
                0f
            } else {
                labelOffsetPx + i * (cellW + gapPx) - halfGapPx
            }
            val endX = if (i == VU_LED_COUNT - 1) {
                labelOffsetPx + ledAreaW
            } else {
                labelOffsetPx + i * (cellW + gapPx) + cellW + halfGapPx
            }
            drawRect(
                color = color,
                topLeft = Offset(startX, 0f),
                size = Size((endX - startX).coerceAtLeast(0f), size.height),
            )
        }
    }
}

@Composable
private fun VuLedRow(level: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val gapPx = VU_CELL_GAP.toPx()
        val cellW = ((size.width - gapPx * (VU_LED_COUNT - 1)) / VU_LED_COUNT).coerceAtLeast(1f)
        val cellH = size.height

        for (i in 0 until VU_LED_COUNT) {
            val isRed = i >= VU_RED_START
            val isLit = level >= VU_THRESHOLDS[i]
            val color = when {
                isRed && isLit -> RED_LIT
                isRed -> RED_DIM
                isLit -> GREEN_LIT
                else -> GREEN_DIM
            }
            val x = i * (cellW + gapPx)
            drawRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(cellW, cellH),
            )
        }
    }
}
