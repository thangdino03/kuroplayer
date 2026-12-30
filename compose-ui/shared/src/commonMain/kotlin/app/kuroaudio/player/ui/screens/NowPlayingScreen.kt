package app.kuroaudio.player.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.BitPerfectLevel
import app.kuroaudio.player.bridge.LyricLineModel
import app.kuroaudio.player.bridge.LyricsSnapshot
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.bridge.QualityTier
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.components.HoverRowLayout
import app.kuroaudio.player.ui.components.LedVuMeter
import app.kuroaudio.player.ui.components.LoadingPill
import app.kuroaudio.player.ui.components.PillDot
import app.kuroaudio.player.ui.components.TrackCoverThumb
import app.kuroaudio.player.ui.components.formatDuration
import app.kuroaudio.player.ui.components.formatOffsetLabel
import app.kuroaudio.player.ui.components.formatSampleRateKhz
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroMono
import app.kuroaudio.player.ui.theme.KuroSans
import app.kuroaudio.player.viewmodel.RepeatMode

/**
 * Now Playing:
 * - Wide screens (Windows / tablets): Apple Music-style two-column layout — cover, full
 *   audio quality, seekbar, transport and VU on the left; large lyrics on the right.
 * - Phones: compact cover/title header, lyrics fill the middle, and the player deck
 *   (seekbar, quality, transport, VU) stays pinned at the bottom without hidden scrolling.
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
    onOpenFullLyrics: () -> Unit,
    lyricsSources: List<app.kuroaudio.player.bridge.LyricsSourceModel> = emptyList(),
    selectedLyricsSourceId: String = "auto",
    onSelectLyricsSource: (String) -> Unit = {},
    lyricsFontScale: Float = 1.0f,
    onPlayQueueTrack: (TrackModel) -> Unit,
    onRemoveFromQueue: (TrackModel) -> Unit,
    onClearQueue: () -> Unit,
    onDecreaseLyricsFontScale: () -> Unit = {},
    onSetLyricsFontScale: (Float) -> Unit = {},
    onIncreaseLyricsFontScale: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack
    val isPlaying = state.status == PlayState.PLAYING
    val hasTransliteration = remember(lyrics.lines) {
        lyrics.lines.any { it.transliteration.isNotBlank() && it.transliteration != it.original }
    }
    // Position ticks are read through a stable provider so only the SeekBar and LyricsList
    // scopes recompose each tick; the rest of the Now Playing layout is skipped.
    val latestPosition = rememberUpdatedState(state.positionMs)
    val positionProvider: () -> Long = remember { { latestPosition.value } }
    var showCoverFocus by remember { mutableStateOf(false) }

    if (showCoverFocus) {
        CoverFocusScreen(
            state = state,
            coverBitmap = coverBitmap,
            accentColor = accentColor,
            vuMeterEnabled = vuMeterEnabled,
            isFullscreen = isFullscreen,
            onDismiss = { showCoverFocus = false },
            onTogglePlayPause = onTogglePlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onSeekTo = onSeekTo,
            onOpenLyrics = {
                showCoverFocus = false
                onOpenFullLyrics()
            },
            onOpenOutput = {
                showCoverFocus = false
                onOpenSettings()
            },
            onOpenQueue = {
                showCoverFocus = false
                onOpenQueueTab()
            },
            onToggleVuMeter = onToggleVuMeter,
            onOpenEq = onOpenEq,
            onOpenSettings = onOpenSettings,
            onToggleFullscreen = onToggleFullscreen,
            modifier = modifier,
        )
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isNarrowTop = maxWidth < 600.dp
        val wideLayout = maxWidth >= 720.dp && maxHeight >= 440.dp
        val compactLandscape = !wideLayout && maxWidth >= 600.dp && maxWidth > maxHeight
        val compactFixedPortrait = !wideLayout && !compactLandscape && maxHeight >= 580.dp

        Column(modifier = Modifier.fillMaxSize()) {
            PlayerTopBar(
                track = track,
                coverBitmap = coverBitmap,
                compactHeader = isNarrowTop && compactFixedPortrait,
                vuMeterEnabled = vuMeterEnabled,
                isFullscreen = isFullscreen,
                accentColor = accentColor,
                onBack = onBack,
                showOriginal = showOriginal,
                showTransliteration = showTransliteration,
                showTranslation = showTranslation,
                canShowTranslation = canShowTranslation,
                hasTransliteration = hasTransliteration,
                onToggleOriginal = onToggleOriginal,
                onToggleTransliteration = onToggleTransliteration,
                onToggleTranslation = onToggleTranslation,
                onDecreaseLyricsFontScale = onDecreaseLyricsFontScale,
                onIncreaseLyricsFontScale = onIncreaseLyricsFontScale,
                lyricsSources = lyricsSources,
                selectedLyricsSourceId = selectedLyricsSourceId,
                onSelectLyricsSource = onSelectLyricsSource,
                onOpenFullLyrics = onOpenFullLyrics,
                onOpenCoverFocus = { showCoverFocus = true },
                onToggleVuMeter = onToggleVuMeter,
                onOpenEq = onOpenEq,
                onOpenSettings = onOpenSettings,
                onToggleFullscreen = onToggleFullscreen,
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {

            val rightPanel: @Composable (Modifier, Boolean, Boolean) -> Unit = { panelModifier, compact, alignEnd ->
                RightPanel(
                    modifier = panelModifier,
                    compact = compact,
                    alignLyricsEnd = alignEnd,
                    position = positionProvider,
                    activeTrackPath = state.currentTrack?.path,
                    isPlaying = isPlaying,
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
                    onOpenFullLyrics = onOpenFullLyrics,
                    lyricsFontScale = lyricsFontScale,
                    onPlayQueueTrack = onPlayQueueTrack,
                    onRemoveFromQueue = onRemoveFromQueue,
                    onClearQueue = onClearQueue,
                    onDecreaseLyricsFontScale = onDecreaseLyricsFontScale,
                    onSetLyricsFontScale = onSetLyricsFontScale,
                    onIncreaseLyricsFontScale = onIncreaseLyricsFontScale,
                    onSeekTo = onSeekTo,
                )
            }

            when {
                wideLayout -> {
                    var rightPanelMode by remember(showQueueTab) {
                        mutableStateOf(if (showQueueTab) RightPanelMode.QUEUE else RightPanelMode.LYRICS)
                    }
                    val targetLeftWidth = if (rightPanelMode == RightPanelMode.NONE) {
                        (maxWidth * 0.56f).coerceIn(380.dp, 540.dp)
                    } else {
                        (maxWidth * 0.36f).coerceIn(296.dp, 380.dp)
                    }
                    val leftWidth by animateDpAsState(
                        targetValue = targetLeftWidth,
                        animationSpec = tween(durationMillis = 220),
                        label = "nowPlayingLeftWidth",
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 26.dp, end = 30.dp, top = 2.dp, bottom = 16.dp),
                        horizontalArrangement = if (rightPanelMode == RightPanelMode.NONE) {
                            Arrangement.Center
                        } else {
                            Arrangement.spacedBy(30.dp)
                        },
                    ) {
                        DesktopPlayerLeftPane(
                            modifier = Modifier.width(leftWidth).fillMaxHeight(),
                            centered = rightPanelMode == RightPanelMode.NONE,
                            bitPerfectLevel = state.bitPerfectLevel,
                            durationMs = state.durationMs,
                            position = positionProvider,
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
                            showQueueButton = true,
                            queueActive = rightPanelMode == RightPanelMode.QUEUE,
                            onToggleQueue = {
                                rightPanelMode = if (rightPanelMode == RightPanelMode.QUEUE) {
                                    RightPanelMode.NONE
                                } else {
                                    RightPanelMode.QUEUE
                                }
                                onSetQueueTab(rightPanelMode == RightPanelMode.QUEUE)
                            },
                            showLyricsButton = true,
                            lyricsActive = rightPanelMode == RightPanelMode.LYRICS,
                            onToggleLyrics = {
                                rightPanelMode = if (rightPanelMode == RightPanelMode.LYRICS) {
                                    RightPanelMode.NONE
                                } else {
                                    RightPanelMode.LYRICS
                                }
                                onSetQueueTab(false)
                            },
                        )
                        androidx.compose.animation.AnimatedVisibility(
                            visible = rightPanelMode != RightPanelMode.NONE,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            rightPanel(Modifier.fillMaxSize(), false, true)
                        }
                    }
                }

                compactLandscape -> {
                    // Read BoxWithConstraints' maxWidth before entering the Row scope:
                    // RowScope's DSL marker hides the outer constraints receiver inside Row.
                    val leftWidth = (maxWidth * 0.42f).coerceIn(250.dp, 320.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .width(leftWidth)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CompactTrackHeader(
                                track = track,
                                coverBitmap = coverBitmap,
                                accentColor = accentColor,
                            )
                            if (track != null) {
                                AudioQualityInfo(
                                    track = track,
                                    bitPerfectLevel = state.bitPerfectLevel,
                                    exclusive = audioOutputExclusive,
                                    accentColor = accentColor,
                                    onToggleExclusive = { onSetExclusive(!audioOutputExclusive) },
                                    centered = false,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            SeekBar(
                                position = positionProvider,
                                durationMs = if (state.durationMs > 0) state.durationMs else (track?.durationMs ?: 0L),
                                accentColor = accentColor,
                                enabled = track != null,
                                onSeekTo = onSeekTo,
                            )
                            TransportControls(
                                isPlaying = isPlaying,
                                shuffleEnabled = shuffleEnabled,
                                repeatMode = repeatMode,
                                accentColor = accentColor,
                                onTogglePlayPause = onTogglePlayPause,
                                onPrevious = onPrevious,
                                onNext = onNext,
                                onToggleShuffle = onToggleShuffle,
                                onCycleRepeat = onCycleRepeat,
                                compact = true,
                                showQueueButton = true,
                                queueActive = showQueueTab,
                                onToggleQueue = { onSetQueueTab(!showQueueTab) },
                                showLyricsButton = true,
                                lyricsActive = !showQueueTab,
                                onToggleLyrics = { onSetQueueTab(false) },
                            )
                            if (vuMeterEnabled) {
                                LedVuMeter(levels = vuLevels, active = isPlaying)
                            }
                        }
                        rightPanel(Modifier.weight(1f).fillMaxHeight(), true, false)
                    }
                }

                compactFixedPortrait -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        rightPanel(
                            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp),
                            true,
                            false,
                        )
                        MobileBottomDeck(
                            bitPerfectLevel = state.bitPerfectLevel,
                            durationMs = state.durationMs,
                            position = positionProvider,
                            track = track,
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
                            showQueueTab = showQueueTab,
                            onSetQueueTab = onSetQueueTab,
                        )
                    }
                }

                else -> {
                    // Short split-screen window: controls stay above the fold, lyrics scroll below.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CompactTrackHeader(
                            track = track,
                            coverBitmap = coverBitmap,
                            accentColor = accentColor,
                        )
                        MobileBottomDeck(
                            bitPerfectLevel = state.bitPerfectLevel,
                            durationMs = state.durationMs,
                            position = positionProvider,
                            track = track,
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
                            showQueueTab = showQueueTab,
                            onSetQueueTab = onSetQueueTab,
                        )
                        rightPanel(Modifier.fillMaxWidth().height(300.dp), true, false)
                    }
                }
            }
        }
    }
}
}

@Composable
private fun PlayerTopBar(
    track: TrackModel?,
    coverBitmap: ImageBitmap?,
    compactHeader: Boolean,
    vuMeterEnabled: Boolean,
    isFullscreen: Boolean,
    accentColor: Color,
    onBack: () -> Unit,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    canShowTranslation: Boolean,
    hasTransliteration: Boolean,
    onToggleOriginal: () -> Unit,
    onToggleTransliteration: () -> Unit,
    onToggleTranslation: () -> Unit,
    onDecreaseLyricsFontScale: () -> Unit,
    onIncreaseLyricsFontScale: () -> Unit,
    lyricsSources: List<app.kuroaudio.player.bridge.LyricsSourceModel>,
    selectedLyricsSourceId: String,
    onSelectLyricsSource: (String) -> Unit,
    onOpenFullLyrics: () -> Unit,
    onOpenCoverFocus: () -> Unit,
    onToggleVuMeter: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (compactHeader) Modifier.statusBarsPadding() else Modifier)
            .heightIn(min = if (compactHeader) 56.dp else 44.dp)
            .padding(horizontal = 10.dp, vertical = if (compactHeader) 4.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TopBarIcon(
            icon = KuroIcons.Back,
            description = "Quay lại thư viện",
            active = false,
            accentColor = accentColor,
            onClick = onBack,
        )
        if (compactHeader) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenCoverFocus)
                    .padding(vertical = 2.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(KuroColors.SurfaceElevated),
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
                            tint = KuroColors.TextTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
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
                            val artist = track.artist.ifBlank { "Không rõ nghệ sĩ" }
                            val album = track.album.ifBlank { "Không rõ album" }
                            "$artist • $album"
                        } else {
                            "Chọn một bài hát trong thư viện"
                        },
                        color = KuroColors.TextSecondary,
                        fontSize = 11.sp,
                        fontFamily = KuroSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        NowPlayingOverflowMenu(
            vuMeterEnabled = vuMeterEnabled,
            isFullscreen = isFullscreen,
            accentColor = accentColor,
            onToggleVuMeter = onToggleVuMeter,
            onOpenEq = onOpenEq,
            onOpenSettings = onOpenSettings,
            onToggleFullscreen = onToggleFullscreen,
            showLyricsGroup = true,
            showOriginal = showOriginal,
            showTransliteration = showTransliteration,
            showTranslation = showTranslation,
            canShowTranslation = canShowTranslation,
            hasTransliteration = hasTransliteration,
            onToggleOriginal = onToggleOriginal,
            onToggleTransliteration = onToggleTransliteration,
            onToggleTranslation = onToggleTranslation,
            onDecreaseLyricsFontScale = onDecreaseLyricsFontScale,
            onIncreaseLyricsFontScale = onIncreaseLyricsFontScale,
            lyricsSources = lyricsSources,
            selectedLyricsSourceId = selectedLyricsSourceId,
            onSelectLyricsSource = onSelectLyricsSource,
            onOpenFullLyrics = onOpenFullLyrics,
        )
    }
}

@Composable
internal fun NowPlayingOverflowMenu(
    vuMeterEnabled: Boolean,
    isFullscreen: Boolean,
    accentColor: Color,
    onToggleVuMeter: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleFullscreen: () -> Unit,
    showLyricsGroup: Boolean = false,
    showOriginal: Boolean = true,
    showTransliteration: Boolean = true,
    showTranslation: Boolean = false,
    canShowTranslation: Boolean = false,
    hasTransliteration: Boolean = false,
    onToggleOriginal: (() -> Unit)? = null,
    onToggleTransliteration: (() -> Unit)? = null,
    onToggleTranslation: (() -> Unit)? = null,
    onDecreaseLyricsFontScale: (() -> Unit)? = null,
    onIncreaseLyricsFontScale: (() -> Unit)? = null,
    lyricsSources: List<app.kuroaudio.player.bridge.LyricsSourceModel> = emptyList(),
    selectedLyricsSourceId: String = "auto",
    onSelectLyricsSource: ((String) -> Unit)? = null,
    onOpenFullLyrics: (() -> Unit)? = null,
) {
    var showMenu by remember { mutableStateOf(false) }
    var showSourcePicker by remember { mutableStateOf(false) }
    Box {
        TopBarIcon(
            icon = KuroIcons.More,
            description = "Tùy chọn khác",
            active = showMenu,
            accentColor = accentColor,
            onClick = {
                showSourcePicker = false
                showMenu = true
            },
        )
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = {
                showMenu = false
                showSourcePicker = false
            },
            modifier = Modifier.background(KuroColors.SurfaceElevated),
        ) {
            if (showSourcePicker) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "← Quay lại",
                            color = KuroColors.TextPrimary,
                            fontFamily = KuroSans,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    onClick = { showSourcePicker = false },
                )
                androidx.compose.material3.HorizontalDivider(
                    color = KuroColors.Border,
                    thickness = 1.dp,
                )
                lyricsSources.forEach { src ->
                    val isSelected = src.id == selectedLyricsSourceId
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = src.label,
                                color = if (isSelected) accentColor else KuroColors.TextPrimary,
                                fontFamily = KuroSans,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            showSourcePicker = false
                            showMenu = false
                            onSelectLyricsSource?.invoke(src.id)
                        },
                    )
                }
                return@DropdownMenu
            }
            DropdownMenuItem(
                text = {
                    Text(
                        text = if (vuMeterEnabled) "Tắt VU Meter" else "Bật VU Meter",
                        color = if (vuMeterEnabled) accentColor else KuroColors.TextPrimary,
                        fontFamily = KuroSans,
                        fontSize = 13.sp,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = KuroIcons.Volume,
                        contentDescription = null,
                        tint = if (vuMeterEnabled) accentColor else KuroColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    showMenu = false
                    onToggleVuMeter()
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Bộ chỉnh EQ",
                        color = KuroColors.TextPrimary,
                        fontFamily = KuroSans,
                        fontSize = 13.sp,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = KuroIcons.Eq,
                        contentDescription = null,
                        tint = KuroColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    showMenu = false
                    onOpenEq()
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Cài đặt",
                        color = KuroColors.TextPrimary,
                        fontFamily = KuroSans,
                        fontSize = 13.sp,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = KuroIcons.Settings,
                        contentDescription = null,
                        tint = KuroColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    showMenu = false
                    onOpenSettings()
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = if (isFullscreen) "Thoát toàn màn hình" else "Toàn màn hình",
                        color = if (isFullscreen) accentColor else KuroColors.TextPrimary,
                        fontFamily = KuroSans,
                        fontSize = 13.sp,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (isFullscreen) KuroIcons.FullscreenExit else KuroIcons.Fullscreen,
                        contentDescription = null,
                        tint = if (isFullscreen) accentColor else KuroColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    showMenu = false
                    onToggleFullscreen()
                },
            )
            if (showLyricsGroup) {
                androidx.compose.material3.HorizontalDivider(
                    color = KuroColors.Border,
                    thickness = 1.dp,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LyricLayerPill(
                        label = "A",
                        active = showOriginal,
                        accentColor = accentColor,
                        onClick = { onToggleOriginal?.invoke() },
                    )
                    if (hasTransliteration) {
                        LyricLayerPill(
                            label = "Aa",
                            active = showTransliteration,
                            accentColor = accentColor,
                            onClick = { onToggleTransliteration?.invoke() },
                        )
                    }
                    if (canShowTranslation) {
                        LyricLayerPill(
                            label = "文A",
                            active = showTranslation,
                            accentColor = accentColor,
                            onClick = { onToggleTranslation?.invoke() },
                        )
                    }
                }
                if (onDecreaseLyricsFontScale != null && onIncreaseLyricsFontScale != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Cỡ chữ",
                            color = KuroColors.TextSecondary,
                            fontFamily = KuroSans,
                            fontSize = 12.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            LyricLayerPill(
                                label = "A-",
                                active = false,
                                accentColor = accentColor,
                                onClick = onDecreaseLyricsFontScale,
                            )
                            LyricLayerPill(
                                label = "A+",
                                active = false,
                                accentColor = accentColor,
                                onClick = onIncreaseLyricsFontScale,
                            )
                        }
                    }
                }
                if (lyricsSources.isNotEmpty() && onSelectLyricsSource != null) {
                    val currentLabel = lyricsSources.firstOrNull { it.id == selectedLyricsSourceId }?.label ?: "Tự động"
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Nguồn lời: $currentLabel ›",
                                color = KuroColors.TextPrimary,
                                fontFamily = KuroSans,
                                fontSize = 13.sp,
                            )
                        },
                        onClick = { showSourcePicker = true },
                    )
                }
                if (onOpenFullLyrics != null) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Mở rộng lời bài hát",
                                color = KuroColors.TextPrimary,
                                fontFamily = KuroSans,
                                fontSize = 13.sp,
                            )
                        },
                        onClick = {
                            showMenu = false
                            onOpenFullLyrics()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TopBarIcon(
    icon: ImageVector,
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
        background = if (active) accentColor.copy(alpha = 0.16f) else Color.Transparent,
        circle = true,
    )
}

@Composable
private fun CoverArt(
    bitmap: ImageBitmap?,
    title: String?,
    accentColor: Color,
    corner: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.clip(RoundedCornerShape(corner))) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = title ?: "Ảnh bìa",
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
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}

@Composable
private fun DesktopPlayerLeftPane(
    modifier: Modifier,
    centered: Boolean = false,
    bitPerfectLevel: BitPerfectLevel,
    durationMs: Long,
    position: () -> Long,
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
    showQueueButton: Boolean = false,
    queueActive: Boolean = false,
    onToggleQueue: () -> Unit = {},
    showLyricsButton: Boolean = false,
    lyricsActive: Boolean = false,
    onToggleLyrics: () -> Unit = {},
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f, fill = true)
                .fillMaxWidth(),
            contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
        ) {
            val coverSize = minOf(maxWidth, maxHeight).coerceIn(96.dp, if (centered) 420.dp else 380.dp)
            CoverArt(
                bitmap = coverBitmap,
                title = track?.title,
                accentColor = accentColor,
                corner = 12.dp,
                iconSize = 64.dp,
                modifier = Modifier.size(coverSize),
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = track?.title ?: "Chưa phát bài nào",
                color = KuroColors.TextPrimary,
                fontSize = 20.sp,
                lineHeight = 25.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = if (track != null) {
                    val artist = track.artist.ifBlank { "Không rõ nghệ sĩ" }
                    val album = track.album.ifBlank { "Không rõ album" }
                    "$artist • $album"
                } else {
                    "Chọn một bài hát trong thư viện"
                },
                color = KuroColors.TextSecondary,
                fontSize = 12.sp,
                fontFamily = KuroSans,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (track != null) {
            AudioQualityInfo(
                track = track,
                bitPerfectLevel = bitPerfectLevel,
                exclusive = exclusive,
                accentColor = accentColor,
                onToggleExclusive = { onSetExclusive(!exclusive) },
                centered = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SeekBar(
            position = position,
            durationMs = if (durationMs > 0) durationMs else (track?.durationMs ?: 0L),
            accentColor = accentColor,
            enabled = track != null,
            onSeekTo = onSeekTo,
        )

        TransportControls(
            isPlaying = isPlaying,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            accentColor = accentColor,
            onTogglePlayPause = onTogglePlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat,
            compact = false,
            showQueueButton = showQueueButton,
            queueActive = queueActive,
            onToggleQueue = onToggleQueue,
            showLyricsButton = showLyricsButton,
            lyricsActive = lyricsActive,
            onToggleLyrics = onToggleLyrics,
        )

        if (vuMeterEnabled) {
            LedVuMeter(
                levels = vuLevels,
                active = isPlaying,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun CompactTrackHeader(
    track: TrackModel?,
    coverBitmap: ImageBitmap?,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArt(
            bitmap = coverBitmap,
            title = track?.title,
            accentColor = accentColor,
            corner = 10.dp,
            iconSize = 28.dp,
            modifier = Modifier.size(72.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = track?.title ?: "Chưa phát bài nào",
                color = KuroColors.TextPrimary,
                fontSize = 18.sp,
                lineHeight = 23.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (track != null) {
                    val artist = track.artist.ifBlank { "Không rõ nghệ sĩ" }
                    val album = track.album.ifBlank { "Không rõ album" }
                    "$artist • $album"
                } else {
                    "Chọn một bài hát trong thư viện"
                },
                color = KuroColors.TextSecondary,
                fontSize = 12.sp,
                fontFamily = KuroSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MobileBottomDeck(
    bitPerfectLevel: BitPerfectLevel,
    durationMs: Long,
    position: () -> Long,
    track: TrackModel?,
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
    showQueueTab: Boolean = false,
    onSetQueueTab: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = if (vuMeterEnabled) 8.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SeekBar(
            position = position,
            durationMs = if (durationMs > 0) durationMs else (track?.durationMs ?: 0L),
            accentColor = accentColor,
            enabled = track != null,
            onSeekTo = onSeekTo,
        )
        if (track != null) {
            AudioQualityInfo(
                track = track,
                bitPerfectLevel = bitPerfectLevel,
                exclusive = exclusive,
                accentColor = accentColor,
                onToggleExclusive = { onSetExclusive(!exclusive) },
                centered = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        TransportControls(
            isPlaying = isPlaying,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            accentColor = accentColor,
            onTogglePlayPause = onTogglePlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat,
            compact = true,
            showQueueButton = true,
            queueActive = showQueueTab,
            onToggleQueue = { onSetQueueTab(!showQueueTab) },
            showLyricsButton = true,
            lyricsActive = !showQueueTab,
            onToggleLyrics = { onSetQueueTab(false) },
        )
        if (vuMeterEnabled) {
            LedVuMeter(
                levels = vuLevels,
                active = isPlaying,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioQualityInfo(
    track: TrackModel,
    bitPerfectLevel: BitPerfectLevel,
    exclusive: Boolean,
    accentColor: Color,
    onToggleExclusive: () -> Unit,
    modifier: Modifier = Modifier,
    centered: Boolean = false,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(
                6.dp,
                if (centered) Alignment.CenterHorizontally else Alignment.Start,
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QualityTierPill(tier = track.qualityTier)
            BitPerfectPill(level = bitPerfectLevel)
            HoverIconButton(
                icon = if (exclusive) KuroIcons.Exclusive else KuroIcons.Shared,
                contentDescription = if (exclusive) {
                    "Đang phát Exclusive — nhấn để chuyển sang Shared"
                } else {
                    "Đang phát Shared — nhấn để chuyển sang Exclusive"
                },
                onClick = onToggleExclusive,
                tint = if (exclusive) accentColor else KuroColors.TextSecondary,
                hoverTint = if (exclusive) accentColor else KuroColors.TextPrimary,
                size = 26.dp,
                iconSize = 15.dp,
                background = if (exclusive) accentColor.copy(alpha = 0.18f) else Color.Transparent,
            )
        }
        Text(
            text = formatQualityDetailLine(track),
            color = KuroColors.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            fontFamily = KuroSans,
            fontWeight = FontWeight.Medium,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun QualityTierPill(tier: QualityTier) {
    val color = qualityTierColor(tier)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(KuroColors.Surface.copy(alpha = 0.92f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = KuroIcons.Waveform,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = tier.label,
            color = KuroColors.TextPrimary,
            fontSize = 11.sp,
            fontFamily = KuroSans,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun BitPerfectPill(level: BitPerfectLevel) {
    val color = bitPerfectColor(level)
    val text = when (level) {
        BitPerfectLevel.MAX -> "Bit-Perfect"
        BitPerfectLevel.NORMAL -> "Bit-Perfect Normal"
        BitPerfectLevel.LOW -> "Bit-Perfect Low"
        BitPerfectLevel.NONE -> "Bit-Perfect Off"
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        PillDot(color = color, size = 6.dp)
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontFamily = KuroSans,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun qualityTierColor(tier: QualityTier): Color = when (tier) {
    QualityTier.LOSSLESS -> KuroColors.Accent
    QualityTier.HI_RES_LOSSLESS -> KuroColors.BadgeHiRes
    QualityTier.DSD -> KuroColors.BadgeDsd
    QualityTier.LOSSY -> KuroColors.TextSecondary
    QualityTier.UNKNOWN -> KuroColors.TextTertiary
}

private fun bitPerfectColor(level: BitPerfectLevel): Color = when (level) {
    BitPerfectLevel.MAX -> KuroColors.BitPerfectMax
    BitPerfectLevel.NORMAL -> KuroColors.BitPerfectNormal
    BitPerfectLevel.LOW -> KuroColors.BitPerfectLow
    BitPerfectLevel.NONE -> KuroColors.BitPerfectNone
}

/**
 * Always-visible Apple Music-style quality line: codec • bit depth/rate (or DSD) • bitrate •
 * channels (mono / multichannel only). Stereo and Shared/Exclusive are represented by the
 * icons next to the pills, so no redundant text is appended.
 */
private fun formatQualityDetailLine(track: TrackModel): String {
    val parts = mutableListOf<String>()
    val codec = track.format.trim()
    if (codec.isNotEmpty()) parts += codec.uppercase()

    if (track.qualityTier == QualityTier.DSD && track.sampleRateHz > 0) {
        val multiple = ((track.sampleRateHz + 22_050) / 44_100).coerceAtLeast(1)
        val tenths = (track.sampleRateHz + 50_000) / 100_000
        parts += "DSD$multiple"
        parts += "${tenths / 10}.${tenths % 10} MHz"
    } else {
        val bits = if (track.bitDepth > 0) "${track.bitDepth}-bit" else null
        val rate = if (track.sampleRateHz > 0) {
            formatSampleRateKhz(track.sampleRateHz).replace("kHz", " kHz")
        } else {
            null
        }
        when {
            bits != null && rate != null -> parts += "$bits / $rate"
            bits != null -> parts += bits
            rate != null -> parts += rate
        }
    }

    // Bitrate is available for every file type (lossless, lossy and DSD); show it whenever known.
    if (track.bitrateKbps > 0) {
        parts += "${track.bitrateKbps} kbps"
    }

    when {
        track.channels == 1 -> parts += "Mono"
        track.channels > 2 -> parts += "${track.channels}ch"
    }
    return parts.joinToString(" • ")
}

private enum class RightPanelMode { NONE, LYRICS, QUEUE }

@Composable
private fun TransportControls(
    isPlaying: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    accentColor: Color,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showQueueButton: Boolean = false,
    queueActive: Boolean = false,
    onToggleQueue: () -> Unit = {},
    showLyricsButton: Boolean = false,
    lyricsActive: Boolean = false,
    onToggleLyrics: () -> Unit = {},
) {
    val hasExtraButtons = showQueueButton || showLyricsButton
    val sideSize = if (hasExtraButtons) (if (compact) 34.dp else 36.dp) else (if (compact) 40.dp else 42.dp)
    val navSize = if (hasExtraButtons) 40.dp else 46.dp
    val playSize = if (hasExtraButtons) (if (compact) 54.dp else 56.dp) else (if (compact) 60.dp else 62.dp)
    val rowSpacing = if (hasExtraButtons) (if (compact) 4.dp else 6.dp) else (if (compact) 10.dp else 14.dp)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(rowSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showQueueButton) {
                Box(contentAlignment = Alignment.BottomCenter) {
                    HoverIconButton(
                        icon = KuroIcons.Queue,
                        contentDescription = "Danh sách phát",
                        onClick = onToggleQueue,
                        tint = if (queueActive) accentColor else KuroColors.TextSecondary,
                        hoverTint = if (queueActive) accentColor else KuroColors.TextPrimary,
                        size = sideSize,
                        iconSize = 19.dp,
                    )
                    if (queueActive) {
                        PillDot(color = accentColor, size = 4.dp, modifier = Modifier.padding(bottom = 2.dp))
                    }
                }
            }
            Box(contentAlignment = Alignment.BottomCenter) {
                HoverIconButton(
                    icon = KuroIcons.Shuffle,
                    contentDescription = "Trộn bài",
                    onClick = onToggleShuffle,
                    tint = if (shuffleEnabled) accentColor else KuroColors.TextSecondary,
                    hoverTint = if (shuffleEnabled) accentColor else KuroColors.TextPrimary,
                    size = sideSize,
                    iconSize = 20.dp,
                )
                if (shuffleEnabled) {
                    PillDot(color = accentColor, size = 4.dp, modifier = Modifier.padding(bottom = 2.dp))
                }
            }
            HoverIconButton(
                icon = KuroIcons.Previous,
                contentDescription = "Bài trước",
                onClick = onPrevious,
                tint = KuroColors.TextPrimary,
                hoverTint = Color.White,
                size = navSize,
                iconSize = 24.dp,
            )
            // Big circular Play / Pause
            Box(
                modifier = Modifier
                    .size(playSize)
                    .clip(CircleShape)
                    .background(accentColor)
                    .clickable(onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) KuroIcons.Pause else KuroIcons.Play,
                    contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                    tint = KuroColors.Background,
                    modifier = Modifier.size(if (compact) 25.dp else 27.dp),
                )
            }
            HoverIconButton(
                icon = KuroIcons.Next,
                contentDescription = "Bài kế tiếp",
                onClick = onNext,
                tint = KuroColors.TextPrimary,
                hoverTint = Color.White,
                size = navSize,
                iconSize = 24.dp,
            )
            Box(contentAlignment = Alignment.BottomCenter) {
                HoverIconButton(
                    icon = if (repeatMode == RepeatMode.ONE) KuroIcons.RepeatOne else KuroIcons.Repeat,
                    contentDescription = "Chế độ lặp: ${repeatMode.label}",
                    onClick = onCycleRepeat,
                    tint = if (repeatMode != RepeatMode.OFF) accentColor else KuroColors.TextSecondary,
                    hoverTint = if (repeatMode != RepeatMode.OFF) accentColor else KuroColors.TextPrimary,
                    size = sideSize,
                    iconSize = 20.dp,
                )
                if (repeatMode != RepeatMode.OFF) {
                    PillDot(color = accentColor, size = 4.dp, modifier = Modifier.padding(bottom = 2.dp))
                }
            }
            if (showLyricsButton) {
                Box(contentAlignment = Alignment.BottomCenter) {
                    HoverIconButton(
                        icon = KuroIcons.Lyrics,
                        contentDescription = "Lời bài hát",
                        onClick = onToggleLyrics,
                        tint = if (lyricsActive) accentColor else KuroColors.TextSecondary,
                        hoverTint = if (lyricsActive) accentColor else KuroColors.TextPrimary,
                        size = sideSize,
                        iconSize = 19.dp,
                    )
                    if (lyricsActive) {
                        PillDot(color = accentColor, size = 4.dp, modifier = Modifier.padding(bottom = 2.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SeekBar(
    position: () -> Long,
    durationMs: Long,
    accentColor: Color,
    enabled: Boolean,
    onSeekTo: (Long) -> Unit,
) {
    // Read the ticking position here so only this composable (and its Canvas) repaints.
    val positionMs = position()
    val duration = durationMs.coerceAtLeast(1L)
    var draggingFraction by remember { mutableStateOf<Float?>(null) }
    val stableFraction = (positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val fraction = draggingFraction ?: stableFraction
    val shownPosition = if (draggingFraction != null) (fraction * duration).toLong() else positionMs
    val remaining = (durationMs - shownPosition).coerceAtLeast(0L)

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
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
                text = formatPlaybackTime(shownPosition),
                color = KuroColors.TextSecondary,
                fontSize = 11.sp,
                fontFamily = KuroMono,
            )
            Text(
                text = "-${formatPlaybackTime(remaining)}",
                color = KuroColors.TextSecondary,
                fontSize = 11.sp,
                fontFamily = KuroMono,
            )
        }
    }
}

private fun formatPlaybackTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RightPanel(
    modifier: Modifier,
    compact: Boolean,
    alignLyricsEnd: Boolean,
    position: () -> Long,
    activeTrackPath: String?,
    isPlaying: Boolean,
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
    onOpenFullLyrics: () -> Unit,
    lyricsSources: List<app.kuroaudio.player.bridge.LyricsSourceModel> = emptyList(),
    selectedLyricsSourceId: String = "auto",
    onSelectLyricsSource: (String) -> Unit = {},
    lyricsFontScale: Float = 1.0f,
    onPlayQueueTrack: (TrackModel) -> Unit,
    onRemoveFromQueue: (TrackModel) -> Unit,
    onClearQueue: () -> Unit,
    onDecreaseLyricsFontScale: () -> Unit = {},
    onSetLyricsFontScale: (Float) -> Unit = {},
    onIncreaseLyricsFontScale: () -> Unit = {},
    onSeekTo: (Long) -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(if (compact) 14.dp else 0.dp))
            .background(
                if (compact) KuroColors.Surface.copy(alpha = 0.32f) else Color.Transparent,
            ),
    ) {
        if (showQueueTab) {
            // Queue tab: icon-only tab switch + queue count/actions on a single compact row.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (compact) 8.dp else 2.dp,
                        end = if (compact) 8.dp else 2.dp,
                        top = if (compact) 6.dp else 2.dp,
                        bottom = 4.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LyricsTabPill(
                    showQueueTab = true,
                    accentColor = accentColor,
                    onSetQueueTab = onSetQueueTab,
                    buttonSize = 30.dp,
                    iconSize = 16.dp,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (queue.isNotEmpty()) {
                    Text(
                        text = "${queue.size} bài",
                        color = KuroColors.TextTertiary,
                        fontSize = 11.sp,
                        fontFamily = KuroSans,
                    )
                    HoverIconButton(
                        icon = KuroIcons.Delete,
                        contentDescription = "Xóa toàn bộ hàng đợi",
                        onClick = onClearQueue,
                        tint = KuroColors.TextSecondary,
                        hoverTint = KuroColors.Danger,
                        size = 30.dp,
                        iconSize = 15.dp,
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
        } else {
            // Lyrics tab: tab switch, lyric toggles, font zoom, source status and expand
            // share a single compact row (FlowRow wraps only on very narrow panels or when
            // offset controls are enabled), so the lyrics viewport keeps the extra height.
            val lyricsTools: @Composable () -> Unit = {
                ToolGroup {
                    GlyphToggleButton(
                        icon = KuroIcons.TextOriginal,
                        description = if (showOriginal) "Ẩn lời gốc" else "Hiện lời gốc",
                        active = showOriginal,
                        accentColor = accentColor,
                        onClick = onToggleOriginal,
                        size = 30.dp,
                        iconSize = 16.dp,
                    )
                    GlyphToggleButton(
                        icon = KuroIcons.Pronunciation,
                        description = if (showTransliteration) "Ẩn phiên âm" else "Hiện phiên âm",
                        active = showTransliteration && hasTransliteration,
                        accentColor = accentColor,
                        onClick = onToggleTransliteration,
                        enabled = hasTransliteration,
                        size = 30.dp,
                        iconSize = 16.dp,
                    )
                    if (canShowTranslation) {
                        GlyphToggleButton(
                            icon = KuroIcons.Translate,
                            description = if (showTranslation) "Ẩn bản dịch" else "Hiện bản dịch",
                            active = showTranslation && translationAvailable,
                            accentColor = accentColor,
                            onClick = onToggleTranslation,
                            enabled = !isTranslatingLyrics,
                            loading = isTranslatingLyrics,
                            size = 30.dp,
                            iconSize = 16.dp,
                        )
                    }
                }

                ToolGroup {
                    GlyphToggleButton(
                        icon = KuroIcons.TextDecrease,
                        description = "Giảm cỡ chữ lời",
                        active = false,
                        accentColor = accentColor,
                        onClick = onDecreaseLyricsFontScale,
                        enabled = lyricsFontScale > 0.75f,
                        size = 28.dp,
                        iconSize = 15.dp,
                    )
                    GlyphToggleButton(
                        icon = KuroIcons.TextIncrease,
                        description = "Tăng cỡ chữ lời",
                        active = false,
                        accentColor = accentColor,
                        onClick = onIncreaseLyricsFontScale,
                        enabled = lyricsFontScale < 1.6f,
                        size = 28.dp,
                        iconSize = 15.dp,
                    )
                }

                if (showLyricsOffsetControls) {
                    ToolGroup {
                        GlyphToggleButton(
                            icon = KuroIcons.Minus,
                            description = "Giảm lệch lời 0.1 giây",
                            active = false,
                            accentColor = accentColor,
                            onClick = { onAdjustLyricsOffset(-100L) },
                            size = 28.dp,
                            iconSize = 14.dp,
                        )
                        Text(
                            text = formatOffsetLabel(lyrics.offsetMs),
                            color = KuroColors.TextSecondary,
                            fontSize = 10.sp,
                            fontFamily = KuroMono,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        GlyphToggleButton(
                            icon = KuroIcons.Plus,
                            description = "Tăng lệch lời 0.1 giây",
                            active = false,
                            accentColor = accentColor,
                            onClick = { onAdjustLyricsOffset(100L) },
                            size = 28.dp,
                            iconSize = 14.dp,
                        )
                    }
                }
            }
            if (compact) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LyricsTabPill(
                        showQueueTab = false,
                        accentColor = accentColor,
                        onSetQueueTab = onSetQueueTab,
                        buttonSize = 30.dp,
                        iconSize = 16.dp,
                    )
                    lyricsTools()
                    Box(
                        modifier = Modifier.height(34.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            LyricsSourceSwitcherButton(
                                sources = lyricsSources,
                                selectedSourceId = selectedLyricsSourceId,
                                matchedSourceLabel = lyrics.source,
                                accentColor = accentColor,
                                onSelectSource = onSelectLyricsSource,
                            )
                            LyricsExpandButton(accentColor = accentColor, onClick = onOpenFullLyrics)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
            }
        }

        if (showQueueTab) {
            QueueTabContent(
                queue = queue,
                activeTrackPath = activeTrackPath,
                isPlaying = isPlaying,
                accentColor = accentColor,
                onPlayQueueTrack = onPlayQueueTrack,
                onRemoveFromQueue = onRemoveFromQueue,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else if (lyricsLoading && lyrics.lines.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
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
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = KuroIcons.Lyrics,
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
                    HoverIconButton(
                        icon = KuroIcons.Refresh,
                        contentDescription = "Tải lại lời",
                        onClick = onReloadLyrics,
                        enabled = !lyricsLoading,
                        tint = accentColor,
                        hoverTint = accentColor,
                        size = 40.dp,
                        iconSize = 18.dp,
                        background = KuroColors.Surface.copy(alpha = 0.85f),
                    )
                }
            }
        } else {
            LyricsList(
                lines = lyrics.lines,
                offsetMs = lyrics.offsetMs,
                position = position,
                accentColor = accentColor,
                showOriginal = showOriginal,
                showTransliteration = showTransliteration && hasTransliteration,
                showTranslation = showTranslation && canShowTranslation,
                compact = compact,
                alignEnd = alignLyricsEnd,
                lyricsFontScale = lyricsFontScale,
                onSeekTo = onSeekTo,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ToolGroup(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(KuroColors.Background.copy(alpha = 0.42f))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

@Composable
private fun GlyphToggleButton(
    icon: ImageVector,
    description: String,
    active: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    size: Dp = 32.dp,
    iconSize: Dp = 17.dp,
) {
    HoverIconButton(
        icon = icon,
        contentDescription = description,
        onClick = onClick,
        tint = if (active) accentColor else KuroColors.TextSecondary,
        hoverTint = if (active) accentColor else KuroColors.TextPrimary,
        size = size,
        iconSize = iconSize,
        enabled = enabled,
        loading = loading,
        background = if (active) accentColor.copy(alpha = 0.20f) else Color.Transparent,
    )
}

@Composable
private fun LyricLayerPill(
    label: String,
    active: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) accentColor.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) accentColor else KuroColors.TextSecondary,
            fontSize = 12.sp,
            fontFamily = KuroSans,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun LyricsTabPill(
    showQueueTab: Boolean,
    accentColor: Color,
    onSetQueueTab: (Boolean) -> Unit,
    buttonSize: Dp,
    iconSize: Dp,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(KuroColors.Background.copy(alpha = 0.42f))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphToggleButton(
            icon = KuroIcons.Lyrics,
            description = "Lời bài hát",
            active = !showQueueTab,
            accentColor = accentColor,
            onClick = { onSetQueueTab(false) },
            size = buttonSize,
            iconSize = iconSize,
        )
        GlyphToggleButton(
            icon = KuroIcons.Queue,
            description = "Danh sách phát",
            active = showQueueTab,
            accentColor = accentColor,
            onClick = { onSetQueueTab(true) },
            size = buttonSize,
            iconSize = iconSize,
        )
    }
}

@Composable
private fun LyricsSourceStatus(
    lyrics: LyricsSnapshot,
    lyricsLoading: Boolean,
    isTranslatingLyrics: Boolean,
) {
    Box(
        modifier = Modifier.height(34.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            lyricsLoading -> LoadingPill(text = "Đang tìm lời...")
            isTranslatingLyrics -> LoadingPill(text = "Đang dịch...")
            lyrics.source.isNotBlank() && lyrics.lines.isNotEmpty() -> Text(
                text = lyrics.source,
                color = KuroColors.TextTertiary,
                fontSize = 10.sp,
                fontFamily = KuroSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 110.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsExpandButton(
    accentColor: Color,
    onClick: () -> Unit,
) {
    val tooltipState = rememberTooltipState()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(
                    text = "Mở lời bài hát toàn màn hình",
                    fontFamily = KuroSans,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        },
        state = tooltipState,
    ) {
        HoverIconButton(
            icon = KuroIcons.OpenInFull,
            contentDescription = "Mở lời bài hát toàn màn hình",
            onClick = onClick,
            tint = accentColor,
            hoverTint = Color.White,
            size = 30.dp,
            iconSize = 17.dp,
            background = KuroColors.SurfaceElevated.copy(alpha = 0.92f),
        )
    }
}

@Composable
private fun LyricsList(
    lines: List<LyricLineModel>,
    offsetMs: Long,
    position: () -> Long,
    accentColor: Color,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    compact: Boolean,
    alignEnd: Boolean,
    lyricsFontScale: Float = 1.0f,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // Position is read inside LyricsList so the surrounding toolbar/header is not recomposed.
    val positionMs = position()
    val effectivePos = (positionMs + offsetMs).coerceAtLeast(0L)
    val activeIndex = remember(lines, effectivePos) {
        lines.indexOfLast { it.timestampMs <= effectivePos }
    }
    val textAlign = if (alignEnd) TextAlign.Center else TextAlign.Start

    LaunchedEffect(
        activeIndex,
        lines.size,
        lyricsFontScale,
        showOriginal,
        showTransliteration,
        showTranslation,
    ) {
        if (activeIndex in lines.indices) {
            // Centre from the real measured row height so zooming the font or toggling
            // translation cannot push the active line outside the viewport.
            listState.centerOnItem(activeIndex, lines.size, animate = true)
        } else if (activeIndex < 0 && listState.firstVisibleItemIndex != 0) {
            listState.scrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = if (compact) 18.dp else 28.dp,
            vertical = if (compact) 32.dp else 44.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (compact) 18.dp else 22.dp),
    ) {
        itemsIndexed(lines) { index, line ->
            LyricLineRow(
                line = line,
                isActive = index == activeIndex,
                showOriginal = showOriginal,
                showTransliteration = showTransliteration,
                showTranslation = showTranslation,
                textAlign = textAlign,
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
    textAlign: TextAlign,
    onClick: () -> Unit,
    lyricsFontScale: Float = 1.0f,
) {
    val alpha by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.46f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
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
            .padding(horizontal = 4.dp)
            .graphicsLayer {
                this.alpha = alpha
            }
            .clickable(onClick = onClick),
        horizontalAlignment = if (textAlign == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (showOriginalLine && original.isNotEmpty()) {
            Text(
                text = original,
                color = if (isActive) Color.White else KuroColors.TextPrimary,
                fontSize = (if (isActive) 22.sp else 17.sp) * lyricsFontScale,
                lineHeight = (if (isActive) 29.sp else 23.sp) * lyricsFontScale,
                fontFamily = KuroSans,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                textAlign = textAlign,
                softWrap = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showTranslitLine) {
            Text(
                text = translit,
                color = if (isActive) KuroColors.TextSecondary else KuroColors.TextTertiary,
                fontSize = (if (isActive) 13.sp else 11.sp) * lyricsFontScale,
                lineHeight = (if (isActive) 18.sp else 15.sp) * lyricsFontScale,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Normal,
                textAlign = textAlign,
                softWrap = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showTranslationLine) {
            Text(
                text = translation,
                color = if (isActive) KuroColors.TextPrimary.copy(alpha = 0.88f) else KuroColors.TextSecondary,
                fontSize = (if (isActive) 15.sp else 12.sp) * lyricsFontScale,
                lineHeight = (if (isActive) 20.sp else 17.sp) * lyricsFontScale,
                fontFamily = KuroSans,
                fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                textAlign = textAlign,
                softWrap = true,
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
    modifier: Modifier = Modifier,
) {
    if (queue.isEmpty()) {
        Box(modifier = modifier.padding(24.dp), contentAlignment = Alignment.Center) {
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

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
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

@Composable
internal fun LyricsSourceSwitcherButton(
    sources: List<app.kuroaudio.player.bridge.LyricsSourceModel>,
    selectedSourceId: String,
    matchedSourceLabel: String,
    accentColor: Color,
    onSelectSource: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    val setExpanded: (Boolean) -> Unit = { v ->
        expanded = v
        onExpandedChange(v)
    }
    val activeTint = if (selectedSourceId != "auto") accentColor else KuroColors.TextSecondary
    Box {
        HoverIconButton(
            icon = KuroIcons.Lyrics,
            contentDescription = "Đổi nguồn lời bài hát",
            onClick = { setExpanded(true) },
            tint = activeTint,
            hoverTint = KuroColors.TextPrimary,
            size = 30.dp,
            iconSize = 16.dp,
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { setExpanded(false) },
            containerColor = KuroColors.SurfaceElevated,
        ) {
            sources.forEach { src ->
                val isSelected = src.id == selectedSourceId
                val displayLabel = if (src.id == "auto" && matchedSourceLabel.isNotBlank() && matchedSourceLabel != "None") {
                    "${src.label} ($matchedSourceLabel)"
                } else {
                    src.label
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = displayLabel,
                            color = if (isSelected) accentColor else KuroColors.TextPrimary,
                            fontSize = 13.sp,
                            fontFamily = KuroSans,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        setExpanded(false)
                        onSelectSource(src.id)
                    },
                )
            }
        }
    }
}
