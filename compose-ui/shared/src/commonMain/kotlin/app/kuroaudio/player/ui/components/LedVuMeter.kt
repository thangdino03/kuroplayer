package app.kuroaudio.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.ui.theme.KuroColors

private val VU_LABELS = listOf(
    "dB", "-20", "-18", "-15", "-12", "-9", "-6", "-3", "0", "+3", "+6", "+9", "+12",
)
private val VU_THRESHOLDS_DB = floatArrayOf(
    -24f, -20f, -18f, -15f, -12f, -9f, -6f, -3f, 0f, 3f, 6f, 9f, 12f,
)

private val GREEN_LIT = Color(0xFF10E856)
private val GREEN_UNLIT = Color(0xFF092618)
private val RED_LIT = Color(0xFFFF2A2A)
private val RED_UNLIT = Color(0xFF2B0909)

/**
 * Classic Horizontal Stereo LED VU Meter rendered on `#000000` background using Compose Canvas.
 */
@Composable
fun LedVuMeter(
    levels: VuSnapshot,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black, RoundedCornerShape(6.dp))
            .border(1.dp, KuroColors.Border, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Top row: L + 13 LED blocks + thin top horizontal peak bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "L",
                color = KuroColors.TextSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(16.dp),
            )
            VuChannelCanvas(
                rmsDb = levels.leftRmsDb,
                peakDb = levels.leftPeakDb,
                peakOnTop = true,
                modifier = Modifier.weight(1f).height(18.dp),
            )
        }

        // Middle row: 13 aligned scale labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.width(16.dp))
            Row(modifier = Modifier.weight(1f)) {
                VU_LABELS.forEachIndexed { index, label ->
                    Text(
                        text = label,
                        color = if (index >= 9) RED_LIT else KuroColors.TextSecondary,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Bottom row: R + 13 LED blocks + thin bottom horizontal peak bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "R",
                color = KuroColors.TextSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(16.dp),
            )
            VuChannelCanvas(
                rmsDb = levels.rightRmsDb,
                peakDb = levels.rightPeakDb,
                peakOnTop = false,
                modifier = Modifier.weight(1f).height(18.dp),
            )
        }
    }
}

@Composable
private fun VuChannelCanvas(
    rmsDb: Float,
    peakDb: Float,
    peakOnTop: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val count = VU_THRESHOLDS_DB.size
        val gapPx = 3.dp.toPx()
        val totalGaps = gapPx * (count - 1)
        val blockWidth = ((size.width - totalGaps) / count).coerceAtLeast(2f)
        val peakHeight = 2.dp.toPx()
        val peakGap = 2.dp.toPx()
        val ledHeight = (size.height - peakHeight - peakGap).coerceAtLeast(4f)
        val ledTop = if (peakOnTop) peakHeight + peakGap else 0f
        val peakTop = if (peakOnTop) 0f else ledHeight + peakGap

        for (i in 0 until count) {
            val threshold = VU_THRESHOLDS_DB[i]
            val isRedZone = i >= 9
            val isLit = rmsDb >= threshold
            val color = when {
                isRedZone && isLit -> RED_LIT
                isRedZone -> RED_UNLIT
                isLit -> GREEN_LIT
                else -> GREEN_UNLIT
            }
            val x = i * (blockWidth + gapPx)
            drawRect(
                color = color,
                topLeft = Offset(x, ledTop),
                size = Size(blockWidth, ledHeight),
            )
        }

        // Thin horizontal peak bar
        val normalizedPeak = ((peakDb - (-24f)) / (12f - (-24f))).coerceIn(0f, 1f)
        val peakWidth = size.width * normalizedPeak
        if (peakWidth > 0f) {
            val peakColor = if (peakDb >= 3f) RED_LIT else GREEN_LIT
            drawRect(
                color = peakColor,
                topLeft = Offset(0f, peakTop),
                size = Size(peakWidth, peakHeight),
            )
        }
    }
}
