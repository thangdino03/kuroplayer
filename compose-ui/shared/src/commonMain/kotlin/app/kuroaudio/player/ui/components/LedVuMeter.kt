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
private const val VU_FLOOR_DB = -30f
private const val VU_MAX_DB = 12f

/** Fast release: 65 dB/s drops +6 dB to -6 dB in ~185 ms, one cell at a time. */
private const val VU_RELEASE_DB_PER_SEC = 65f

/** Per-cell fade-out time constant (~100-150 ms tail = 1-2 dim trailing cells). */
private const val VU_ALPHA_TAU_SEC = 0.055f

private val VU_LABEL_COL_WIDTH = 14.dp
private val VU_LABEL_GAP = 4.dp
private val VU_CELL_GAP = 2.5.dp

private val GREEN_LIT = Color(0xFF00F048)
private val GREEN_DIM = Color(0xFF03210D)
private val RED_LIT = Color(0xFFFF0000)
private val RED_DIM = Color(0xFF300300)
private val MINT_LABEL = Color(0xFF5CE6A8)

/** Instant attack (jump straight to the new target) + linear release at 65 dB/s. */
private fun ballisticStep(current: Float, target: Float, dtSeconds: Float): Float {
    if (target >= current) return target
    return max(target, current - VU_RELEASE_DB_PER_SEC * dtSeconds)
}

/**
 * Advances the continuous per-cell brightness (0..1).
 * Rising edges snap to `raw` immediately; falling edges keep a short exponential tail
 * (`exp(-dt / 0.055s)`) so a release leaves 1-2 dimly lit trailing cells.
 */
private fun advanceLedAlphas(alphas: FloatArray, displayDb: Float, dtSeconds: Float) {
    val decay = exp(-dtSeconds / VU_ALPHA_TAU_SEC)
    for (i in 0 until VU_LED_COUNT) {
        val prev = if (i == 0) VU_FLOOR_DB else VU_THRESHOLDS[i - 1]
        val span = (VU_THRESHOLDS[i] - prev).coerceAtLeast(0.01f)
        val raw = ((displayDb - prev) / span).coerceIn(0f, 1f)
        val current = alphas[i]
        alphas[i] = if (raw >= current) raw else max(raw, current * decay)
    }
}

/** Continuous color for LED column `index`: lerp(unlit, lit, alpha), never binary on/off. */
private fun ledColor(index: Int, alpha: Float): Color {
    val isRed = index >= VU_RED_START
    return lerp(
        start = if (isRed) RED_DIM else GREEN_DIM,
        stop = if (isRed) RED_LIT else GREEN_LIT,
        fraction = alpha.coerceIn(0f, 1f),
    )
}

/**
 * Classic stereo LED VU meter on `#000000`.
 *
 * Reads `KuroEngine.getVuLevels()` once per VSync (~60 fps) inside the composable:
 * the Rust side drains a per-channel Peak accumulator on every poll, this side applies
 * instant attack + 65 dB/s release per channel and fades each LED cell continuously.
 */
@Composable
fun LedVuMeter(
    levels: VuSnapshot,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val latest = rememberUpdatedState(levels)
    val latestActive = rememberUpdatedState(active)
    var ledAlphaL by remember { mutableStateOf(FloatArray(VU_LED_COUNT)) }
    var ledAlphaR by remember { mutableStateOf(FloatArray(VU_LED_COUNT)) }

    LaunchedEffect(active) {
        var displayL = VU_FLOOR_DB
        var displayR = VU_FLOOR_DB
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                val activeNow = latestActive.value
                // Drain the Rust peak accumulator on every poll; each snapshot only holds
                // the peak since the previous poll (no stale value, no swallowed transient).
                val snap = if (activeNow) {
                    runCatching { KuroEngine.getVuLevels() }.getOrNull()
                } else {
                    null
                }
                if (lastFrameNanos == 0L) {
                    // First frame: discard any peak accumulated while the meter was hidden.
                    lastFrameNanos = frameNanos
                    return@withFrameNanos
                }
                val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000.0)
                    .toFloat()
                    .coerceAtLeast(0f)
                lastFrameNanos = frameNanos

                val fallback = latest.value
                val targetL = if (activeNow) {
                    (snap?.leftPeakDb ?: fallback.leftPeakDb).coerceIn(VU_FLOOR_DB, VU_MAX_DB)
                } else {
                    VU_FLOOR_DB
                }
                val targetR = if (activeNow) {
                    (snap?.rightPeakDb ?: fallback.rightPeakDb).coerceIn(VU_FLOOR_DB, VU_MAX_DB)
                } else {
                    VU_FLOOR_DB
                }

                displayL = ballisticStep(displayL, targetL, dt)
                displayR = ballisticStep(displayR, targetR, dt)

                val nextL = ledAlphaL.copyOf()
                val nextR = ledAlphaR.copyOf()
                advanceLedAlphas(nextL, displayL, dt)
                advanceLedAlphas(nextR, displayR, dt)
                if (!nextL.contentEquals(ledAlphaL)) ledAlphaL = nextL
                if (!nextR.contentEquals(ledAlphaR)) ledAlphaR = nextR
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
        VuBorderBar(alphas = ledAlphaL, modifier = Modifier.fillMaxWidth().height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLetter("L")
            Spacer(modifier = Modifier.width(VU_LABEL_GAP))
            VuLedRow(alphas = ledAlphaL, modifier = Modifier.weight(1f).height(12.dp))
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
            VuLedRow(alphas = ledAlphaR, modifier = Modifier.weight(1f).height(12.dp))
        }

        VuBorderBar(alphas = ledAlphaR, modifier = Modifier.fillMaxWidth().height(2.dp))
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
private fun VuBorderBar(alphas: FloatArray, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val labelOffsetPx = (VU_LABEL_COL_WIDTH + VU_LABEL_GAP).toPx()
        val gapPx = VU_CELL_GAP.toPx()
        val halfGapPx = gapPx * 0.5f
        val ledAreaW = (size.width - labelOffsetPx).coerceAtLeast(1f)
        val cellW = ((ledAreaW - gapPx * (VU_LED_COUNT - 1)) / VU_LED_COUNT).coerceAtLeast(1f)

        for (i in 0 until VU_LED_COUNT) {
            // Solid hairline: starts flush with the L/R label column and ends flush with
            // the +12 cell; internal boundaries sit at the middle of each cell gap.
            val startX = if (i == 0) 0f else labelOffsetPx + i * (cellW + gapPx) - halfGapPx
            val endX = if (i == VU_LED_COUNT - 1) {
                labelOffsetPx + ledAreaW
            } else {
                labelOffsetPx + i * (cellW + gapPx) + cellW + halfGapPx
            }
            drawRect(
                color = ledColor(i, alphas[i]),
                topLeft = Offset(startX, 0f),
                size = Size((endX - startX).coerceAtLeast(0f), size.height),
            )
        }
    }
}

@Composable
private fun VuLedRow(alphas: FloatArray, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val gapPx = VU_CELL_GAP.toPx()
        val cellW = ((size.width - gapPx * (VU_LED_COUNT - 1)) / VU_LED_COUNT).coerceAtLeast(1f)
        val cellH = size.height

        for (i in 0 until VU_LED_COUNT) {
            val x = i * (cellW + gapPx)
            drawRect(
                color = ledColor(i, alphas[i]),
                topLeft = Offset(x, 0f),
                size = Size(cellW, cellH),
            )
        }
    }
}
