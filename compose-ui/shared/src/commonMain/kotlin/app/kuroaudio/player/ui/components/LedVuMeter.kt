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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.ui.theme.KuroMono
import kotlinx.coroutines.isActive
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
private const val VU_FLOOR_DB = -30f
private const val VU_RELEASE_DB_PER_SEC = 60f

private val VU_LABEL_COL_WIDTH = 14.dp
private val VU_LABEL_GAP = 4.dp
private val VU_CELL_GAP = 2.5.dp

private val GREEN_LIT = Color(0xFF00F048)
private val GREEN_DIM = Color(0xFF03210D)
private val RED_LIT = Color(0xFFFF0000)
private val RED_DIM = Color(0xFF300300)
private val MINT_LABEL = Color(0xFF5CE6A8)

/** Instant attack, crisp linear release at 60 dB/s (drops +6 -> -6 dB in ~200 ms). */
private fun ballisticStep(current: Float, target: Float, dtSeconds: Float): Float {
    if (target >= current) return target
    val dt = dtSeconds.coerceIn(0f, 0.1f)
    return max(target, current - VU_RELEASE_DB_PER_SEC * dt)
}

/** Continuous brightness [0f..1f] for LED column `i` based on `level` in dB. */
private fun cellColor(level: Float, index: Int): Color {
    val prev = if (index == 0) VU_FLOOR_DB else VU_THRESHOLDS[index - 1]
    val span = (VU_THRESHOLDS[index] - prev).coerceAtLeast(0.01f)
    val intensity = ((level - prev) / span).coerceIn(0f, 1f)
    val isRed = index >= VU_RED_START
    return lerp(
        start = if (isRed) RED_DIM else GREEN_DIM,
        stop = if (isRed) RED_LIT else GREEN_LIT,
        fraction = intensity,
    )
}

/**
 * Classic stereo LED VU meter on `#000000` with instant attack, crisp 60 dB/s release,
 * continuous per-cell intensity gradient, and aligned top/bottom hairline borders.
 */
@Composable
fun LedVuMeter(
    levels: VuSnapshot,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val latest = rememberUpdatedState(levels)
    val latestActive = rememberUpdatedState(active)
    var displayL by remember { mutableStateOf(VU_FLOOR_DB) }
    var displayR by remember { mutableStateOf(VU_FLOOR_DB) }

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
                val targetL = if (latestActive.value) snap.leftPeakDb.coerceIn(VU_FLOOR_DB, 12f) else VU_FLOOR_DB
                val targetR = if (latestActive.value) snap.rightPeakDb.coerceIn(VU_FLOOR_DB, 12f) else VU_FLOOR_DB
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
        VuBorderBar(level = displayL, modifier = Modifier.fillMaxWidth().height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLetter("L")
            Spacer(modifier = Modifier.width(VU_LABEL_GAP))
            VuLedRow(level = displayL, modifier = Modifier.weight(1f).height(12.dp))
        }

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

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLetter("R")
            Spacer(modifier = Modifier.width(VU_LABEL_GAP))
            VuLedRow(level = displayR, modifier = Modifier.weight(1f).height(12.dp))
        }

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

@Composable
private fun VuBorderBar(level: Float, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val labelOffsetPx = (VU_LABEL_COL_WIDTH + VU_LABEL_GAP).toPx()
        val gapPx = VU_CELL_GAP.toPx()
        val halfGapPx = gapPx * 0.5f
        val ledAreaW = (size.width - labelOffsetPx).coerceAtLeast(1f)
        val cellW = ((ledAreaW - gapPx * (VU_LED_COUNT - 1)) / VU_LED_COUNT).coerceAtLeast(1f)

        for (i in 0 until VU_LED_COUNT) {
            val startX = if (i == 0) 0f else labelOffsetPx + i * (cellW + gapPx) - halfGapPx
            val endX = if (i == VU_LED_COUNT - 1) {
                labelOffsetPx + ledAreaW
            } else {
                labelOffsetPx + i * (cellW + gapPx) + cellW + halfGapPx
            }
            drawRect(
                color = cellColor(level, i),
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
            val x = i * (cellW + gapPx)
            drawRect(
                color = cellColor(level, i),
                topLeft = Offset(x, 0f),
                size = Size(cellW, cellH),
            )
        }
    }
}
