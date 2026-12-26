package app.kuroaudio.player.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.BitPerfectLevel
import app.kuroaudio.player.bridge.LyricLineModel
import app.kuroaudio.player.bridge.LyricsSnapshot
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.ui.components.BadgePill
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.components.HoverRowLayout
import app.kuroaudio.player.ui.components.LedVuMeter
import app.kuroaudio.player.ui.components.LoadingPill
import app.kuroaudio.player.ui.components.PillButton
import app.kuroaudio.player.ui.components.PillDot
import app.kuroaudio.player.ui.components.QualityBadge
import app.kuroaudio.player.ui.components.SegmentedControl
import app.kuroaudio.player.ui.components.ThinDivider
import app.kuroaudio.player.ui.components.TrackCoverThumb
import app.kuroaudio.player.ui.components.formatDuration
import app.kuroaudio.player.ui.components.formatOffsetLabel
import app.kuroaudio.player.ui.components.formatSpecsLine
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroMono
import app.kuroaudio.player.ui.theme.KuroSans
import app.kuroaudio.player.viewmodel.RepeatMode
import kotlin.math.abs

/**
 * Now Playing: two columns on Windows (cover + transport + VU on the left, lyrics/queue
 * on the right) and a single adaptive scroll column on Android.
 */
@Composable
fun NowPlayingScreen(
    state: PlaybackSnapshot,
    coverBitmap: ImageBitmap?,
    accentColor: Color,
    vuLevels: VuSnapshot,
    vuMeterEnabled: Boolean,
    lyrics: LyricsSnapshot,
    lyricsLoading: Boolean,
    isTranslatingLyrics: Boolean,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    showLyricsOffsetControls: Boolean,
    canShowTranslation: Boolean,
    translationAvailable: Boolean,
    showQueueTab: Boolean,
    queue: List<TrackModel>,
    audioOutputExclusive: Boolean,
    isFullscreen: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleVuMeter: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetExclusive: (Boolean) -> Unit,
    onToggleOriginal: () -> Unit,
    onToggleTransliteration: () -> Unit,
    onToggleTranslation: () -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit,
    onOpenEq: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenQueueTab: () -> Unit,
    onSetQueueTab: (Boolean) -> Unit,
    onToggleFullscreen: () -> Unit,
    onReloadLyrics: () -> Unit,
    lyricsFontScale: Float = 1.0f,
) {
    state: PlaybackSnapshot,
    coverBitmap: ImageBitmap?,
    accentColor: Color,
    vuLevels: VuSnapshot,
    vuMeterEnabled: Boolean,
    lyrics: LyricsSnapshot,
    lyricsLoading: Boolean,
    isTranslatingLyrics: Boolean,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    showLyricsOffsetControls: Boolean,
    canShowTranslation: Boolean,
    translationAvailable: Boolean,
    showQueueTab: Boolean,
    queue: List<TrackModel>,
    audioOutputExclusive: Boolean,
    isFullscreen: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleVuMeter: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetExclusive: (Boolean) -> Unit,
    onToggleOriginal: () -> Unit,
    onToggleTransliteration: () -> Unit,
    onToggleTranslation: () -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit,
    onOpenEq: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenQueueTab: () -> Unit,
    onSetQueueTab: (Boolean) -> Unit,
    onToggleFullscreen: () -> Unit,
    onReloadLyrics: () -> Unit,
    lyricsFontScale: Float = 1.0f,
    onPlayQueueTrack: (TrackModel) -> Unit,
    onRemoveFromQueue: (TrackModel) -> Unit,
    onClearQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack
    val isPlaying = state.status == PlayState.PLAYING
    val hasTransliteration = remember(lyrics.lines) {
        lyrics.lines.any { it.transliteration.isNotBlank() && it.transliteration != it.original }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // ---------------- Top bar ----------------
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            val wideBar = maxWidth >= 700.dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(
                    text = "Thư viện",
                    icon = KuroIcons.Back,
                    onClick = onBack,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (wideBar) {
                    PillButton(
                        text = "VU",
                        icon = KuroIcons.Volume,
                        selected = vuMeterEnabled,
                        accent = accentColor,
                        onClick = onToggleVuMeter,
                    )
                    PillButton(
                        text = "EQ",
                        icon = KuroIcons.Eq,
                        selected = false,
                        accent = accentColor,
                        onClick = onOpenEq,
                    )
                    PillButton(
                        text = "Danh sách phát",
                        icon = KuroIcons.Queue,
                        selected = showQueueTab,
                        accent = accentColor,
                        onClick = onOpenQueueTab,
                    )
                    PillButton(
                        text = "Cài đặt",
                        icon = KuroIcons.Settings,
                        accent = accentColor,
                        onClick = onOpenSettings,
                    )
                    PillButton(
                        text = if (isFullscreen) "Thoát toàn màn hình" else "Toàn màn hình",
                        icon = if (isFullscreen) KuroIcons.FullscreenExit else KuroIcons.Fullscreen,
                        accent = accentColor,
                        onClick = onToggleFullscreen,
                    )
                } else {
                    TopChipIcon(
                        icon = KuroIcons.Volume,
                        description = "Bật/tắt VU Meter",
                        active = vuMeterEnabled,
                        accentColor = accentColor,
                        onClick = onToggleVuMeter,
                    )
                    TopChipIcon(
                        icon = KuroIcons.Eq,
                        description = "Bộ chỉnh EQ",
                        active = false,
                        accentColor = accentColor,
                        onClick = onOpenEq,
                    )
                    TopChipIcon(
                        icon = KuroIcons.Queue,
                        description = "Hàng đợi",
                        active = showQueueTab,
                        accentColor = accentColor,
                        onClick = onOpenQueueTab,
                    )
                    TopChipIcon(
                        icon = KuroIcons.Settings,
                        description = "Cài đặt",
                        active = false,
                        accentColor = accentColor,
                        onClick = onOpenSettings,
                    )
                    TopChipIcon(
                        icon = if (isFullscreen) KuroIcons.FullscreenExit else KuroIcons.Fullscreen,
                        description = "Toàn màn hình",
                        active = isFullscreen,
                        accentColor = accentColor,
                        onClick = onToggleFullscreen,
                    )
                }
            }
        }

        // ---------------- Content ----------------
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val twoColumn = maxWidth >= 880.dp
            val rightPanel: @Composable (Modifier) -> Unit = { panelModifier ->
                RightPanel(
                    modifier = panelModifier,
                    state = state,
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    isTranslatingLyrics = isTranslatingLyrics,
                    showOriginal = showOriginal,
                    showTransliteration = showTransliteration,
                    showTranslation = showTranslation,
                    showLyricsOffsetControls = showLyricsOffsetControls,
                    canShowTranslation = canShowTranslation,
                    translationAvailable = translationAvailable,
                    hasTransliteration = hasTransliteration,
                    showQueueTab = showQueueTab,
                    queue = queue,
                    accentColor = accentColor,
                    onToggleOriginal = onToggleOriginal,
                    onToggleTransliteration = onToggleTransliteration,
                    onToggleTranslation = onToggleTranslation,
                    onAdjustLyricsOffset = onAdjustLyricsOffset,
                    onSetQueueTab = onSetQueueTab,
                    onReloadLyrics = onReloadLyrics,
                    onPlayQueueTrack = onPlayQueueTrack,
                    onRemoveFromQueue = onRemoveFromQueue,
                    onClearQueue = onClearQueue,
                    onSeekTo = onSeekTo,
                )
            }

            val leftPane: @Composable () -> Unit = {
                PlayerLeftPane(
                    state = state,
                    track = track,
                    coverBitmap = coverBitmap,
                    accentColor = accentColor,
                    vuLevels = vuLevels,
                    vuMeterEnabled = vuMeterEnabled,
                    exclusive = audioOutputExclusive,
                    isPlaying = isPlaying,
                    shuffleEnabled = shuffleEnabled,
                    repeatMode = repeatMode,
                    onTogglePlayPause = onTogglePlayPause,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onSeekTo = onSeekTo,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onSetExclusive = onSetExclusive,
                )
            }

            if (twoColumn) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        leftPane()
                    }
                    rightPanel(Modifier.weight(1.12f).fillMaxHeight())
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    leftPane()
                    rightPanel(Modifier.fillMaxWidth().height(440.dp))
                }
            }
        }
    }
}

@Composable
private fun TopChipIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    active: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    HoverIconButton(
        icon = icon,
        contentDescription = description,
        onClick = onClick,
        tint = if (active) accentColor else KuroColors.TextSecondary,
        hoverTint = if (active) accentColor else KuroColors.TextPrimary,
        size = 36.dp,
        iconSize = 18.dp,
        background = if (active) accentColor.copy(alpha = 0.16f) else KuroColors.Surface.copy(alpha = 0.65f),
        circle = true,
    )
}

@Composable
private fun PlayerLeftPane(
    state: PlaybackSnapshot,
    track: TrackModel?,
    coverBitmap: ImageBitmap?,
    accentColor: Color,
    vuLevels: VuSnapshot,
    vuMeterEnabled: Boolean,
    exclusive: Boolean,
    isPlaying: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetExclusive: (Boolean) -> Unit,
) {
    // Cột trái: cover art + info/action controls (không cuộn)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // ---------------- Cover art ----------------
        // weight(1f, fill = true) -> tự co nhường chỗ cho mọi thứ bên dưới;
        // không dùng verticalScroll, các phần dưới là fixed height.
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f, fill = true)
                .fillMaxWidth(),
            maxWidth = 340.dp,
            minWidth = 140.dp,
        ) {
            if (coverBitmap != null) {
                Image(
                    bitmap = coverBitmap,
                    contentDescription = track?.title ?: "Ảnh bìa",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    accentColor.copy(alpha = 0.30f),
                                    KuroColors.SurfaceElevated,
                                    KuroColors.Surface,
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = KuroIcons.MusicNote,
                        contentDescription = null,
                        tint = accentColor.copy(alpha = 0.75f),
                        modifier = Modifier.size(72.dp),
                    )
                }
            }
        }

        // ---------------- Title / Artist / Album ----------------
        // Các phần này KHÔNG có weight, là fixed height, không bị đẩy khuất.
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = track?.title ?: "Chưa phát bài nào",
                color = KuroColors.TextPrimary,
                fontSize = 21.sp,
                lineHeight = 27.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = if (track != null) {
                    val album = track.album.ifBlank { "Không rõ album" }
                    "${track.artist.ifBlank { "Không rõ nghệ sĩ" }} • $album"
                } else {
                    "Chọn một bài hát trong thư viện"
                },
                color = KuroColors.TextSecondary,
                fontSize = 13.sp,
                fontFamily = KuroSans,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ---------------- Badges ----------------
        if (track != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QualityBadge(tier = track.qualityTier)
                SpecBadge(text = formatSpecsLine(track))
                BitPerfectBadge(level = state.bitPerfectLevel)
            }

            // ---------------- Signal path + Shared/Exclusive ----------------
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(KuroColors.Surface.copy(alpha = 0.86f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    PillDot(color = accentColor, size = 6.dp)
                    Text(
                        text = state.signalPath,
                        color = KuroColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = KuroMono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                SegmentedControl(
                    options = listOf("Shared", "Exclusive"),
                    selectedIndex = if (exclusive) 1 else 0,
                    onSelect = { onSetExclusive(it == 1) },
                    accent = accentColor,
                )
            }
        }

        // ---------------- Seekbar ----------------
        SeekBar(
            positionMs = state.positionMs,
            durationMs = if (state.durationMs > 0) state.durationMs else (track?.durationMs ?: 0L),
            accentColor = accentColor,
            enabled = track != null,
            onSeekTo = onSeekTo,
        )

        // ---------------- Transport controls ----------------
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(contentAlignment = Alignment.BottomCenter) {
                    HoverIconButton(
                        icon = KuroIcons.Shuffle,
                        contentDescription = "Trộn bài",
                        onClick = onToggleShuffle,
                        tint = if (shuffleEnabled) accentColor else KuroColors.TextSecondary,
                        hoverTint = if (shuffleEnabled) accentColor else KuroColors.TextPrimary,
                        size = 42.dp,
                        iconSize = 20.dp,
                    )
                    if (shuffleEnabled) {
                        PillDot(color = accentColor, size = 4.dp, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
                HoverIconButton(
                    icon = KuroIcons.Previous,
                    contentDescription = "Bài trước",
                    onClick = onPrevious,
                    tint = KuroColors.TextPrimary,
                    hoverTint = Color.White,
                    size = 46.dp,
                    iconSize = 24.dp,
                )
                // Big circular Play / Pause
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) KuroIcons.Pause else KuroIcons.Play,
                        contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                        tint = KuroColors.Background,
                        modifier = Modifier.size(27.dp),
                    )
                }
                HoverIconButton(
                    icon = KuroIcons.Next,
                    contentDescription = "Bài kế tiếp",
                    onClick = onNext,
                    tint = KuroColors.TextPrimary,
                    hoverTint = Color.White,
                    size = 46.dp,
                    iconSize = 24.dp,
                )
                Box(contentAlignment = Alignment.BottomCenter) {
                    HoverIconButton(
                        icon = if (repeatMode == RepeatMode.ONE) KuroIcons.RepeatOne else KuroIcons.Repeat,
                        contentDescription = "Chế độ lặp: ${repeatMode.label}",
                        onClick = onCycleRepeat,
                        tint = if (repeatMode != RepeatMode.OFF) accentColor else KuroColors.TextSecondary,
                        hoverTint = if (repeatMode != RepeatMode.OFF) accentColor else KuroColors.TextPrimary,
                        size = 42.dp,
                        iconSize = 20.dp,
                    )
                    if (repeatMode != RepeatMode.OFF) {
                        PillDot(color = accentColor, size = 4.dp, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
            }
        }

        // ---------------- LED VU Meter ----------------
        if (vuMeterEnabled) {
            LedVuMeter(
                levels = vuLevels,
                active = isPlaying,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SpecBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(KuroColors.Surface.copy(alpha = 0.9f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            color = KuroColors.TextSecondary,
            fontSize = 10.sp,
            fontFamily = KuroMono,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun BitPerfectBadge(level: BitPerfectLevel) {
    val color = when (level) {
        BitPerfectLevel.MAX -> KuroColors.BitPerfectMax
        BitPerfectLevel.NORMAL -> KuroColors.BitPerfectNormal
        BitPerfectLevel.LOW -> KuroColors.BitPerfectLow
        BitPerfectLevel.NONE -> KuroColors.BitPerfectNone
    }
    val label = when (level) {
        BitPerfectLevel.MAX -> "BIT-PERFECT"
        BitPerfectLevel.NORMAL -> "BIT-PERFECT · NORMAL"
        BitPerfectLevel.LOW -> "BIT-PERFECT · LOW"
        BitPerfectLevel.NONE -> "BIT-PERFECT · OFF"
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        PillDot(color = color, size = 6.dp)
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontFamily = KuroMono,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    accentColor: Color,
    enabled: Boolean,
    onSeekTo: (Long) -> Unit,
) {
    val duration = durationMs.coerceAtLeast(1L)
    var draggingFraction by remember { mutableStateOf<Float?>(null) }
    val stableFraction = (positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val fraction = draggingFraction ?: stableFraction
    val shownPosition = if (draggingFraction != null) (fraction * duration).toLong() else positionMs

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .then(
                    if (enabled) {
                        Modifier
                            .pointerInput(duration) {
                                detectTapGestures { offset ->
                                    val width = size.width.coerceAtLeast(1)
                                    val f = (offset.x / width.toFloat()).coerceIn(0f, 1f)
                                    onSeekTo((f * duration).toLong())
                                }
                            }
                            .pointerInput(duration) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        val width = size.width.coerceAtLeast(1)
                                        draggingFraction = (offset.x / width.toFloat()).coerceIn(0f, 1f)
                                    },
                                    onDragEnd = {
                                        draggingFraction?.let { f ->
                                            onSeekTo((f * duration).toLong())
                                        }
                                        draggingFraction = null
                                    },
                                    onDragCancel = { draggingFraction = null },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        val width = size.width.coerceAtLeast(1).toFloat()
                                        val base = draggingFraction ?: stableFraction
                                        draggingFraction = (base + dragAmount / width).coerceIn(0f, 1f)
                                    },
                                )
                            }
                    } else {
                        Modifier
                    },
                ),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cy = size.height / 2f
                val trackHeight = 4.dp.toPx()
                val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                val accent = if (enabled) accentColor else KuroColors.TextTertiary

                drawRoundRect(
                    color = KuroColors.Border.copy(alpha = 0.85f),
                    topLeft = Offset(0f, cy - trackHeight / 2f),
                    size = Size(size.width, trackHeight),
                    cornerRadius = radius,
                )
                val fillWidth = size.width * fraction
                if (fillWidth > 0.5f) {
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(0f, cy - trackHeight / 2f),
                        size = Size(fillWidth.coerceAtLeast(trackHeight), trackHeight),
                        cornerRadius = radius,
                    )
                }
                // Small thumb — no M3 gap/stop indicator.
                val thumbX = (size.width * fraction).coerceIn(5.dp.toPx(), size.width - 5.dp.toPx())
                drawCircle(
                    color = Color.White,
                    radius = 5.dp.toPx(),
                    center = Offset(thumbX, cy),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(shownPosition.coerceAtLeast(0L)),
                color = KuroColors.TextSecondary,
                fontSize = 11.sp,
                fontFamily = KuroMono,
            )
            Text(
                text = formatDuration(durationMs.coerceAtLeast(0L)),
                color = KuroColors.TextSecondary,
                fontSize = 11.sp,
                fontFamily = KuroMono,
            )
        }
    }
}

@Composable
private fun RightPanel(
    modifier: Modifier,
    state: PlaybackSnapshot,
    lyrics: LyricsSnapshot,
    lyricsLoading: Boolean,
    isTranslatingLyrics: Boolean,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    showLyricsOffsetControls: Boolean,
    canShowTranslation: Boolean,
    translationAvailable: Boolean,
    hasTransliteration: Boolean,
    showQueueTab: Boolean,
    queue: List<TrackModel>,
    accentColor: Color,
    onToggleOriginal: () -> Unit,
    onToggleTransliteration: () -> Unit,
    onToggleTranslation: () -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit,
    onSetQueueTab: (Boolean) -> Unit,
        onReloadLyrics: () -> Unit,
    lyricsFontScale: Float = 1.0f,
) {
    state: PlaybackSnapshot,
    coverBitmap: ImageBitmap?,
    accentColor: Color,
    vuLevels: VuSnapshot,
    vuMeterEnabled: Boolean,
    lyrics: LyricsSnapshot,
    lyricsLoading: Boolean,
    isTranslatingLyrics: Boolean,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    showLyricsOffsetControls: Boolean,
    canShowTranslation: Boolean,
    translationAvailable: Boolean,
    showQueueTab: Boolean,
    queue: List<TrackModel>,
    audioOutputExclusive: Boolean,
    isFullscreen: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleVuMeter: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetExclusive: (Boolean) -> Unit,
    onToggleOriginal: () -> Unit,
    onToggleTransliteration: () -> Unit,
    onToggleTranslation: () -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit,
    onOpenEq: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenQueueTab: () -> Unit,
    onSetQueueTab: (Boolean) -> Unit,
    onToggleFullscreen: () -> Unit,
    onReloadLyrics: () -> Unit,
    lyricsFontScale: Float = 1.0f,
    onPlayQueueTrack: (TrackModel) -> Unit,
    onRemoveFromQueue: (TrackModel) -> Unit,
    onClearQueue: () -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(KuroColors.Surface.copy(alpha = 0.82f)),
    ) {
        // Header: Lyrics | Queue segmented pill
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SegmentedControl(
                options = listOf("Lời bài hát", "Danh sách phát"),
                selectedIndex = if (showQueueTab) 1 else 0,
                onSelect = { onSetQueueTab(it == 1) },
                accent = accentColor,
            )
            Spacer(modifier = Modifier.weight(1f))
            if (lyricsLoading) {
                LoadingPill(text = "Đang tìm lời...")
            } else if (isTranslatingLyrics) {
                LoadingPill(text = "Đang dịch...")
            } else if (!showQueueTab && lyrics.source.isNotBlank() && lyrics.lines.isNotEmpty()) {
                Text(
                    text = lyrics.source,
                    color = KuroColors.TextTertiary,
                    fontSize = 10.sp,
                    fontFamily = KuroSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!showQueueTab) {
            // Pills: Gốc | Phiên âm | Dịch   and   -0.1s | +0.0s | +0.1s
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(KuroColors.Background.copy(alpha = 0.55f))
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LyricTierPill(
                        label = "Gốc",
                        selected = showOriginal,
                        enabled = true,
                        accentColor = accentColor,
                        onClick = onToggleOriginal,
                    )
                    LyricTierPill(
                        label = "Phiên âm",
                        selected = showTransliteration && hasTransliteration,
                        enabled = hasTransliteration,
                        accentColor = accentColor,
                        onClick = onToggleTransliteration,
                    )
                    if (canShowTranslation) {
                        LyricTierPill(
                            label = "Dịch",
                            selected = showTranslation && translationAvailable,
                            enabled = !isTranslatingLyrics,
                            loading = isTranslatingLyrics,
                            accentColor = accentColor,
                            onClick = onToggleTranslation,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(KuroColors.Background.copy(alpha = 0.55f))
                            .padding(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LyricTierPill(
                            label = "Gốc",
                            selected = showOriginal,
                            enabled = true,
                            accentColor = accentColor,
                            onClick = onToggleOriginal,
                        )
                        LyricTierPill(
                            label = "Phiên âm",
                            selected = showTransliteration && hasTransliteration,
                            enabled = hasTransliteration,
                            accentColor = accentColor,
                            onClick = onToggleTransliteration,
                        )
                        if (canShowTranslation) {
                            LyricTierPill(
                                label = "Dịch",
                                selected = showTranslation && translationAvailable,
                                enabled = !isTranslatingLyrics,
                                loading = isTranslatingLyrics,
                                accentColor = accentColor,
                                onClick = onToggleTranslation,
                            )
                        }
                        // Font size controls: A- | 100% | A+
                        PillButton(
                            label = "A-",
                            accentColor = accentColor,
                            modifier = Modifier.padding(2.dp),
                            onClick = { decreaseLyricsFontScale() },
                            enabled = lyricsFontScale > 0.75f,
                        )
                        PillButton(
                            label = "100%",
                            accentColor = accentColor,
                            modifier = Modifier.padding(2.dp),
                            onClick = { setLyricsFontScale(1.0f) },
                        )
                        PillButton(
                            label = "A+",
                            accentColor = accentColor,
                            modifier = Modifier.padding(2.dp),
                            onClick = { increaseLyricsFontScale() },
                            enabled = lyricsFontScale < 1.6f,
                        )
                    }

                    if (showLyricsOffsetControls) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(KuroColors.Background.copy(alpha = 0.55f))
                                .padding(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OffsetPillButton(
                                label = "-0.1s",
                                accentColor = accentColor,
                                onClick = { onAdjustLyricsOffset(-100L) },
                            )
                            Text(
                                text = formatOffsetLabel(lyrics.offsetMs),
                                color = KuroColors.TextPrimary,
                                fontSize = 11.sp,
                                fontFamily = KuroMono,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            )
                            OffsetPillButton(
                                label = "+0.1s",
                                accentColor = accentColor,
                                onClick = { onAdjustLyricsOffset(100L) },
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        } else {
            Spacer(modifier = Modifier.height(6.dp))
        }

        ThinDivider()

        if (showQueueTab) {
            QueueTabContent(
                queue = queue,
                activeTrackPath = state.currentTrack?.path,
                isPlaying = state.status == PlayState.PLAYING,
                accentColor = accentColor,
                onPlayQueueTrack = onPlayQueueTrack,
                onRemoveFromQueue = onRemoveFromQueue,
                onClearQueue = onClearQueue,
            )
        } else if (lyricsLoading && lyrics.lines.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = accentColor,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Đang tải lời bài hát...",
                        color = KuroColors.TextSecondary,
                        fontSize = 13.sp,
                        fontFamily = KuroSans,
                    )
                }
            }
        } else if (lyrics.lines.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = KuroIcons.Translate,
                        contentDescription = null,
                        tint = KuroColors.TextTertiary,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "Không tìm thấy lời cho bài hát này",
                        color = KuroColors.TextPrimary,
                        fontSize = 15.sp,
                        fontFamily = KuroSans,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    if (lyrics.source.isNotBlank()) {
                        Text(
                            text = lyrics.source,
                            color = KuroColors.TextTertiary,
                            fontSize = 12.sp,
                            fontFamily = KuroSans,
                            textAlign = TextAlign.Center,
                        )
                    }
                    PillButton(
                        text = "Tải lại lời",
                        icon = KuroIcons.Refresh,
                        accent = accentColor,
                        enabled = !lyricsLoading,
                        onClick = onReloadLyrics,
                    )
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val viewportPx = with(LocalDensity.current) { maxHeight.roundToPx() }
                LyricsList(
                    lines = lyrics.lines,
                    offsetMs = lyrics.offsetMs,
                    positionMs = state.positionMs,
                    accentColor = accentColor,
                    showOriginal = showOriginal,
                    showTransliteration = showTransliteration && hasTransliteration,
                    showTranslation = showTranslation && canShowTranslation,
                    viewportHeightPx = viewportPx,
                    onSeekTo = onSeekTo,
                )
            }
        }
    }
}

@Composable
private fun LyricTierPill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    accentColor: Color,
    loading: Boolean = false,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    selected -> accentColor.copy(alpha = 0.22f)
                    hovered && enabled -> KuroColors.Hover
                    else -> Color.Transparent
                },
            )
            .hoverable(source, enabled = enabled)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    color = accentColor,
                    strokeWidth = 1.5.dp,
                )
            }
            Text(
                text = label,
                color = when {
                    !enabled -> KuroColors.TextTertiary.copy(alpha = 0.55f)
                    selected -> accentColor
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

@Composable
private fun OffsetPillButton(
    label: String,
    accentColor: Color,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (hovered) KuroColors.Hover else Color.Transparent)
            .hoverable(source)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (hovered) accentColor else KuroColors.TextSecondary,
            fontSize = 11.sp,
            fontFamily = KuroMono,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun LyricsList(
    lines: List<LyricLineModel>,
    offsetMs: Long,
    positionMs: Long,
    accentColor: Color,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    viewportHeightPx: Int,
    onSeekTo: (Long) -> Unit,
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val approxLineHeightPx = with(density) { 62.dp.roundToPx() }
    val effectivePos = (positionMs + offsetMs).coerceAtLeast(0L)
    val activeIndex = remember(lines, effectivePos) {
        lines.indexOfLast { it.timestampMs <= effectivePos }
    }

    LaunchedEffect(activeIndex, lines.size) {
        if (activeIndex in lines.indices) {
            // Keep the active line vertically centered in the viewport.
            val scrollOffset = if (viewportHeightPx > 0) {
                -(viewportHeightPx / 2 - approxLineHeightPx).coerceAtLeast(0)
            } else {
                0
            }
            listState.animateScrollToItem(activeIndex, scrollOffset)
        } else if (activeIndex < 0 && listState.firstVisibleItemIndex != 0) {
            listState.animateScrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 44.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        itemsIndexed(lines) { index, line ->
            LyricLineRow(
                line = line,
                isActive = index == activeIndex,
                showOriginal = showOriginal,
                showTransliteration = showTransliteration,
                showTranslation = showTranslation,
                onClick = { onSeekTo(line.timestampMs) },
                lyricsFontScale = lyricsFontScale,
            )
        }
    }
}

@Composable
private fun LyricLineRow(
    line: LyricLineModel,
    isActive: Boolean,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    onClick: () -> Unit,
    lyricsFontScale: Float = 1.0f,
) {
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.85f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "lyricScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.46f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "lyricAlpha",
    )

    val original = line.original.trim()
    val translit = line.transliteration.trim()
    val translation = line.translation.trim()
    val showTranslitLine = showTransliteration && translit.isNotEmpty() && translit != original
    val showTranslationLine = showTranslation && translation.isNotEmpty() &&
        translation != original && translation != translit
    val showOriginalLine = showOriginal || (!showTranslitLine && !showTranslationLine)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale * lyricsFontScale
                scaleY = scale * lyricsFontScale
                transformOrigin = TransformOrigin(0f, 0.5f)
                this.alpha = alpha
            }
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showOriginalLine && original.isNotEmpty()) {
            Text(
                text = original,
                color = if (isActive) Color.White else KuroColors.TextPrimary,
                fontSize = (if (isActive) 27.sp else 19.sp) * lyricsFontScale,
                lineHeight = (if (isActive) 35.sp else 26.sp) * lyricsFontScale,
                fontFamily = KuroSans,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showTranslitLine) {
            Text(
                text = translit,
                color = if (isActive) KuroColors.TextSecondary else KuroColors.TextTertiary,
                fontSize = (if (isActive) 14.sp else 12.sp) * lyricsFontScale,
                lineHeight = (if (isActive) 20.sp else 17.sp) * lyricsFontScale,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showTranslationLine) {
            Text(
                text = translation,
                color = if (isActive) KuroColors.TextPrimary.copy(alpha = 0.88f) else KuroColors.TextSecondary,
                fontSize = (if (isActive) 16.sp else 13.sp) * lyricsFontScale,
                lineHeight = (if (isActive) 22.sp else 18.sp) * lyricsFontScale,
                fontFamily = KuroSans,
                fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun QueueTabContent(
    queue: List<TrackModel>,
    activeTrackPath: String?,
    isPlaying: Boolean,
    accentColor: Color,
    onPlayQueueTrack: (TrackModel) -> Unit,
    onRemoveFromQueue: (TrackModel) -> Unit,
    onClearQueue: () -> Unit,
) {
    if (queue.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = KuroIcons.Queue,
                    contentDescription = null,
                    tint = KuroColors.TextTertiary,
                    modifier = Modifier.size(36.dp),
                )
                Text(
                    text = "Hàng đợi đang trống",
                    color = KuroColors.TextPrimary,
                    fontSize = 15.sp,
                    fontFamily = KuroSans,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Thêm bài hát từ thư viện bằng nút ⋮ → \"Thêm vào hàng đợi\".",
                    color = KuroColors.TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = KuroSans,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Hàng đợi • ${queue.size} bài",
                color = KuroColors.TextSecondary,
                fontSize = 12.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            PillButton(
                text = "Xóa hết",
                onClick = onClearQueue,
                mono = false,
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            itemsIndexed(queue, key = { index, track -> "${track.path}#$index" }) { index, track ->
                val isActive = track.path == activeTrackPath
                HoverRowLayout(
                    onClick = { onPlayQueueTrack(track) },
                    corner = 8.dp,
                    modifier = Modifier.height(54.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(modifier = Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                            if (isActive) {
                                Icon(
                                    imageVector = if (isPlaying) KuroIcons.Volume else KuroIcons.Pause,
                                    contentDescription = "Đang phát",
                                    tint = accentColor,
                                    modifier = Modifier.size(14.dp),
                                )
                            } else {
                                Text(
                                    text = "${index + 1}",
                                    color = KuroColors.TextTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = KuroMono,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        TrackCoverThumb(track = track, modifier = Modifier.size(36.dp), corner = 6.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = if (isActive) accentColor else KuroColors.TextPrimary,
                                fontSize = 13.sp,
                                fontFamily = KuroSans,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                color = KuroColors.TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = KuroSans,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = formatDuration(track.durationMs),
                            color = KuroColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = KuroMono,
                            maxLines = 1,
                        )
                        HoverIconButton(
                            icon = KuroIcons.Close,
                            contentDescription = "Xóa khỏi hàng đợi",
                            onClick = { onRemoveFromQueue(track) },
                            size = 28.dp,
                            iconSize = 13.dp,
                        )
                    }
                }
            }
        }
    }
}
