package app.kuroaudio.player.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroMono
import app.kuroaudio.player.ui.theme.KuroSans

/**
 * Minimal Apple Music-inspired Cover Focus screen opened by tapping the track header
 * on the Android portrait TopBar inside [NowPlayingScreen].
 */
@Composable
fun CoverFocusScreen(
    state: PlaybackSnapshot,
    coverBitmap: ImageBitmap?,
    accentColor: Color,
    vuMeterEnabled: Boolean,
    isFullscreen: Boolean,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenOutput: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleVuMeter: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack
    val isPlaying = state.status == PlayState.PLAYING
    val duration = (if (state.durationMs > 0) state.durationMs else (track?.durationMs ?: 0L)).coerceAtLeast(1L)
    var dragAccumulator by remember { mutableStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        accentColor.copy(alpha = 0.42f),
                        accentColor.copy(alpha = 0.16f),
                        KuroColors.Background,
                    ),
                ),
            )
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccumulator = 0f },
                    onDragEnd = {
                        if (dragAccumulator > 90f) onDismiss()
                        dragAccumulator = 0f
                    },
                    onDragCancel = { dragAccumulator = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        if (dragAmount > 0f) dragAccumulator += dragAmount
                    },
                )
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Subtle drag handle at top
            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.32f))
                    .clickable(onClick = onDismiss),
            )

            Spacer(modifier = Modifier.weight(1f, fill = true).height(24.dp))

            // Large 1:1 square cover art (tap to dismiss)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .shadow(20.dp, RoundedCornerShape(16.dp), clip = false)
                    .clip(RoundedCornerShape(16.dp))
                    .background(KuroColors.SurfaceElevated)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = track?.title ?: "Ảnh bìa",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = KuroIcons.MusicNote,
                        contentDescription = null,
                        tint = accentColor.copy(alpha = 0.75f),
                        modifier = Modifier.size(72.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            // Title + artist + overflow menu (no dead favorite button since VM has no favorite state)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = track?.title ?: "Chưa phát bài nào",
                        color = Color.White,
                        fontSize = 21.sp,
                        fontFamily = KuroSans,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.artist?.ifBlank { "Không rõ nghệ sĩ" } ?: "",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 15.sp,
                        fontFamily = KuroSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                NowPlayingOverflowMenu(
                    vuMeterEnabled = vuMeterEnabled,
                    isFullscreen = isFullscreen,
                    accentColor = accentColor,
                    onToggleVuMeter = onToggleVuMeter,
                    onOpenEq = onOpenEq,
                    onOpenSettings = onOpenSettings,
                    onToggleFullscreen = onToggleFullscreen,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Seek bar
            var draggingPos by remember { mutableStateOf<Float?>(null) }
            val sliderValue = draggingPos ?: (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            Slider(
                value = sliderValue,
                onValueChange = { draggingPos = it },
                onValueChangeFinished = {
                    draggingPos?.let { onSeekTo((it * duration).toLong()) }
                    draggingPos = null
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White.copy(alpha = 0.90f),
                    inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            // Elapsed | Quality pill | Remaining
            val remainingMs = (duration - state.positionMs).coerceAtLeast(0L)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatCoverDuration(state.positionMs),
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    fontFamily = KuroMono,
                )
                if (track != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = track.qualityTier.label,
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 10.sp,
                            fontFamily = KuroSans,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Text(
                    text = "-${formatCoverDuration(remainingMs)}",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    fontFamily = KuroMono,
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Large 3-button transport row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HoverIconButton(
                    icon = KuroIcons.Previous,
                    contentDescription = "Bài trước",
                    onClick = onPrevious,
                    tint = Color.White,
                    hoverTint = Color.White,
                    size = 54.dp,
                    iconSize = 30.dp,
                )
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) KuroIcons.Pause else KuroIcons.Play,
                        contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
                HoverIconButton(
                    icon = KuroIcons.Next,
                    contentDescription = "Bài kế tiếp",
                    onClick = onNext,
                    tint = Color.White,
                    hoverTint = Color.White,
                    size = 54.dp,
                    iconSize = 30.dp,
                )
            }

            Spacer(modifier = Modifier.weight(1f, fill = true).height(20.dp))

            // Bottom 3-icon bar: Lyrics | Output | Queue
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HoverIconButton(
                    icon = KuroIcons.Lyrics,
                    contentDescription = "Lời bài hát",
                    onClick = onOpenLyrics,
                    tint = Color.White.copy(alpha = 0.72f),
                    hoverTint = Color.White,
                    size = 44.dp,
                    iconSize = 22.dp,
                )
                HoverIconButton(
                    icon = KuroIcons.Volume,
                    contentDescription = "Thiết bị đầu ra",
                    onClick = onOpenOutput,
                    tint = Color.White.copy(alpha = 0.72f),
                    hoverTint = Color.White,
                    size = 44.dp,
                    iconSize = 22.dp,
                )
                HoverIconButton(
                    icon = KuroIcons.Queue,
                    contentDescription = "Danh sách phát",
                    onClick = onOpenQueue,
                    tint = Color.White.copy(alpha = 0.72f),
                    hoverTint = Color.White,
                    size = 44.dp,
                    iconSize = 22.dp,
                )
            }
        }
    }
}

private fun formatCoverDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0L)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}
