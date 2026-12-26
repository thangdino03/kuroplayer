package app.kuroaudio.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.ui.screens.formatDuration
import app.kuroaudio.player.ui.theme.KuroColors

@Composable
fun MiniPlayerBar(
    state: PlaybackSnapshot,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenNowPlaying: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(KuroColors.SurfaceElevated),
    ) {
        HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = state.currentTrack != null, onClick = onOpenNowPlaying)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.currentTrack?.title ?: "Chưa phát bài nào",
                    color = KuroColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (state.currentTrack != null) {
                        "${state.currentTrack.artist} • ${formatDuration(state.positionMs)} / ${formatDuration(state.durationMs)}"
                    } else {
                        "Chọn một bài hát để phát Bit-Perfect"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (state.bitPerfect) {
                Box(
                    modifier = Modifier
                        .background(KuroColors.Background, RoundedCornerShape(4.dp))
                        .border(1.dp, KuroColors.Accent, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "BIT-PERFECT",
                        color = KuroColors.Accent,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            ControlButton(label = "PREV", onClick = onPrevious)
            ControlButton(
                label = if (state.status == PlayState.PLAYING) "PAUSE" else "PLAY",
                highlighted = state.status == PlayState.PLAYING,
                onClick = onTogglePlayPause,
            )
            ControlButton(label = "NEXT", onClick = onNext)
        }
    }
}

@Composable
private fun ControlButton(
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = KuroColors.Background,
        border = BorderStroke(1.dp, if (highlighted) KuroColors.Accent else KuroColors.Border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = if (highlighted) KuroColors.Accent else KuroColors.TextPrimary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}
