package app.kuroaudio.player.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.BitPerfectLevel
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroSans

/**
 * Compact bottom transport bar shown above the library. Tapping it opens Now Playing.
 */
@Composable
fun MiniPlayerBar(
    state: PlaybackSnapshot,
    accentColor: Color,
    coverBitmap: ImageBitmap?,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack
    val duration = state.durationMs.coerceAtLeast(1L)
    val progress = (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val isPlaying = state.status == PlayState.PLAYING

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(KuroColors.Surface),
    ) {
        ThinDivider()
        // Slim progress indicator at the very top of the mini bar.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(KuroColors.SurfaceElevated),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(accentColor),
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isNarrow = maxWidth < 600.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = track != null, onClick = onOpenNowPlaying)
                    .padding(
                        start = if (isNarrow) 12.dp else 16.dp,
                        end = if (isNarrow) 10.dp else 16.dp,
                        top = if (isNarrow) 8.dp else 10.dp,
                        bottom = if (isNarrow) 10.dp else 10.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 8.dp else 12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isNarrow) 42.dp else 46.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(KuroColors.SurfaceElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = KuroIcons.MusicNote,
                            contentDescription = null,
                            tint = KuroColors.TextTertiary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = track?.title ?: "Chưa phát bài nào",
                        color = KuroColors.TextPrimary,
                        fontSize = 14.sp,
                        fontFamily = KuroSans,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (track != null) {
                            "${track.artist} • ${formatDuration(state.positionMs)} / ${formatDuration(state.durationMs)}"
                        } else {
                            "Chọn một bài hát trong thư viện để bắt đầu"
                        },
                        color = KuroColors.TextSecondary,
                        fontSize = 12.sp,
                        fontFamily = KuroSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!isNarrow && track != null && state.bitPerfectLevel != BitPerfectLevel.NONE) {
                    BitPerfectMiniDot(level = state.bitPerfectLevel)
                }

                // Transport buttons. Clicks stop propagation to the row click above.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 0.dp else 2.dp),
                ) {
                    HoverIconButton(
                        icon = KuroIcons.Previous,
                        contentDescription = "Bài trước",
                        onClick = onPrevious,
                        size = if (isNarrow) 34.dp else 36.dp,
                        iconSize = 18.dp,
                        tint = KuroColors.TextPrimary,
                    )
                    Box(
                        modifier = Modifier
                            .size(if (isNarrow) 38.dp else 40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(accentColor)
                            .clickable(onClick = onTogglePlayPause),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) KuroIcons.Pause else KuroIcons.Play,
                            contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                            tint = KuroColors.Background,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(if (isNarrow) 0.dp else 2.dp))
                    HoverIconButton(
                        icon = KuroIcons.Next,
                        contentDescription = "Bài kế tiếp",
                        onClick = onNext,
                        size = if (isNarrow) 34.dp else 36.dp,
                        iconSize = 18.dp,
                        tint = KuroColors.TextPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun BitPerfectMiniDot(level: BitPerfectLevel) {
    val color = when (level) {
        BitPerfectLevel.MAX -> KuroColors.BitPerfectMax
        BitPerfectLevel.NORMAL -> KuroColors.BitPerfectNormal
        BitPerfectLevel.LOW -> KuroColors.BitPerfectLow
        BitPerfectLevel.NONE -> KuroColors.BitPerfectNone
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        PillDot(color = color, size = 6.dp)
        Text(
            text = when (level) {
                BitPerfectLevel.MAX -> "BP"
                BitPerfectLevel.NORMAL -> "BP"
                BitPerfectLevel.LOW -> "LOW"
                BitPerfectLevel.NONE -> ""
            },
            color = color,
            fontSize = 9.sp,
            fontFamily = KuroSans,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
