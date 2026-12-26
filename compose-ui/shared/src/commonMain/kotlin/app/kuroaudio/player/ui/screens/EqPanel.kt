package app.kuroaudio.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.EqStateModel
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.components.KuroSwitch
import app.kuroaudio.player.ui.components.PillButton
import app.kuroaudio.player.ui.components.formatDbGain
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroMono
import app.kuroaudio.player.ui.theme.KuroSans
import kotlin.math.roundToInt

private fun bandLabel(hz: Float): String {
    val rounded = hz.roundToInt()
    return if (rounded >= 1000) "${rounded / 1000}k" else "$rounded"
}

/**
 * 10-band graphic EQ overlay. Sliders run -12 dB..+12 dB in 0.5 dB steps and feed the
 * Rust biquad pipeline; presets include the simulated Harman Target (JBL-inspired) profile.
 */
@Composable
fun EqPanel(
    state: EqStateModel,
    accentColor: Color,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onChangeGains: (List<Float>) -> Unit,
    onClose: () -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val compact = maxHeight < 560.dp
        val sliderHeight = if (compact) 112.dp else 168.dp
        Column(
            modifier = Modifier
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(KuroColors.Surface)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Bộ chỉnh âm (EQ)",
                    color = KuroColors.TextPrimary,
                    fontSize = 20.sp,
                    fontFamily = KuroSans,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Bật EQ",
                    color = KuroColors.TextSecondary,
                    fontSize = 13.sp,
                    fontFamily = KuroSans,
                )
                KuroSwitch(
                    checked = state.enabled,
                    onCheckedChange = onToggleEnabled,
                    accent = accentColor,
                )
                HoverIconButton(
                    icon = KuroIcons.Close,
                    contentDescription = "Đóng EQ",
                    onClick = onClose,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.presets.forEach { preset ->
                    PillButton(
                        text = preset,
                        selected = state.preset == preset,
                        accent = accentColor,
                        onClick = { onSelectPreset(preset) },
                    )
                }
                if (state.preset == "Custom") {
                    PillButton(
                        text = "Tùy chỉnh",
                        selected = true,
                        accent = accentColor,
                        onClick = {},
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.bandFreqs.forEachIndexed { index, hz ->
                    val gain = state.gains.getOrElse(index) { 0f }
                    BandColumn(
                        freqLabel = bandLabel(hz),
                        gainDb = gain,
                        sliderHeight = sliderHeight,
                        accentColor = accentColor,
                        enabled = state.enabled,
                        onGainChange = { raw ->
                            val snapped = ((raw * 2f).roundToInt() / 2f).coerceIn(-12f, 12f)
                            val next = state.gains.toMutableList()
                            while (next.size <= index) next.add(0f)
                            next[index] = snapped
                            onChangeGains(next.take(10))
                        },
                    )
                }
            }

            Text(
                text = "EQ xử lý ở pipeline f32 sau khi giải mã và trước khi xuất âm thanh; tắt EQ sẽ bypass hoàn toàn. " +
                    "Khi bật EQ, mức Bit-Perfect tối đa là LOW. \"Harman Target (JBL-inspired)\" là đường cong mô phỏng tham khảo, " +
                    "không phải hồ sơ đo chính thức của JBL.",
                color = KuroColors.TextTertiary,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                fontFamily = KuroSans,
            )
        }
    }
}

@Composable
private fun BandColumn(
    freqLabel: String,
    gainDb: Float,
    sliderHeight: Dp,
    accentColor: Color,
    enabled: Boolean,
    onGainChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier.width(54.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = formatDbGain(gainDb),
            color = if (enabled) accentColor else KuroColors.TextSecondary,
            fontSize = 10.sp,
            fontFamily = KuroMono,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
        Box(
            modifier = Modifier
                .height(sliderHeight)
                .width(46.dp),
            contentAlignment = Alignment.Center,
        ) {
            Slider(
                value = gainDb.coerceIn(-12f, 12f),
                onValueChange = onGainChange,
                valueRange = -12f..12f,
                modifier = Modifier
                    .width(sliderHeight)
                    .graphicsLayer { rotationZ = -90f },
                colors = SliderDefaults.colors(
                    thumbColor = if (enabled) accentColor else KuroColors.TextTertiary,
                    activeTrackColor = if (enabled) accentColor else KuroColors.TextTertiary.copy(alpha = 0.6f),
                    inactiveTrackColor = KuroColors.Border,
                ),
            )
        }
        Text(
            text = freqLabel,
            color = KuroColors.TextSecondary,
            fontSize = 10.sp,
            fontFamily = KuroMono,
            maxLines = 1,
        )
    }
}
