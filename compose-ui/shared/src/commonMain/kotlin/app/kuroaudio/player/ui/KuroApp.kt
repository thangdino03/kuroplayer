package app.kuroaudio.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.PlaylistModel
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.bridge.defaultLibraryDbPath
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.components.MiniPlayerBar
import app.kuroaudio.player.ui.components.PillButton
import app.kuroaudio.player.ui.components.StaticCoverBackground
import app.kuroaudio.player.ui.components.WindowTitleBar
import app.kuroaudio.player.ui.screens.EqPanel
import app.kuroaudio.player.ui.screens.FolderBrowserScreen
import app.kuroaudio.player.ui.screens.FullLyricsScreen
import app.kuroaudio.player.ui.screens.LibraryScreen
import app.kuroaudio.player.ui.screens.NowPlayingScreen
import app.kuroaudio.player.ui.screens.SettingsScreen
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroSans
import app.kuroaudio.player.ui.theme.KuroTheme
import app.kuroaudio.player.ui.theme.KuroWindowBridge
import app.kuroaudio.player.ui.theme.isDesktopPlatform
import app.kuroaudio.player.ui.theme.isWindowsPlatform
import app.kuroaudio.player.viewmodel.KuroPlayerViewModel
import kotlinx.coroutines.delay

@Composable
fun KuroApp(
    dbPath: String = defaultLibraryDbPath(),
) {
    val vm = remember(dbPath) { KuroPlayerViewModel(dbPath = dbPath) }
    val rootFocus = remember { FocusRequester() }

    // Auto-dismiss transient status messages.
    LaunchedEffect(vm.statusMessage) {
        if (vm.statusMessage != null) {
            delay(3800L)
            vm.clearStatusMessage()
        }
    }

    LaunchedEffect(Unit) {
        runCatching { rootFocus.requestFocus() }
    }

    LaunchedEffect(vm.showFullLyrics, vm.keepScreenOnLyrics) {
        KuroWindowBridge.setKeepScreenOn?.invoke(vm.keepScreenOnLyrics && vm.showFullLyrics)
    }

    KuroTheme(accentColor = vm.accentColor) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KuroColors.Background)
                .focusRequester(rootFocus)
                .focusable()
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.F11 -> {
                            vm.toggleFullscreen()
                            true
                        }
                        Key.Escape -> {
                            when {
                                vm.showEq -> { vm.closeEq(); true }
                                vm.playlistDialogTrack != null -> { vm.closeAddToPlaylist(); true }
                                vm.showFolders -> { vm.closeFolders(); true }
                                vm.showSettings -> { vm.closeSettings(); true }
                                vm.showNowPlaying && vm.showFullLyrics -> { vm.closeFullLyrics(); true }
                                vm.showNowPlaying -> { vm.closeNowPlaying(); true }
                                else -> false
                            }
                        }
                        Key.Spacebar -> {
                            if (vm.showSettings || vm.showEq || vm.showFolders || vm.playlistDialogTrack != null) {
                                false
                            } else {
                                vm.togglePlayPause()
                                true
                            }
                        }
                        Key.DirectionLeft -> {
                            if (!vm.showSettings && !vm.showEq) {
                                vm.seekBy(-5_000L)
                                true
                            } else {
                                false
                            }
                        }
                        Key.DirectionRight -> {
                            if (!vm.showSettings && !vm.showEq) {
                                vm.seekBy(5_000L)
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                },
        ) {
            // Static cover-derived gradient backdrop (computed once from a tiny cover sample).
            if (vm.blurredBackground && vm.coverGradient.size >= 3) {
                StaticCoverBackground(
                    gradient = vm.coverGradient,
                    modifier = Modifier.matchParentSize(),
                )
            }

            Column(modifier = Modifier.fillMaxSize()) {
                if (isWindowsPlatform && vm.customWindowControls) {
                    WindowTitleBar(
                        isFullscreen = vm.isFullscreen,
                        accentColor = vm.accentColor,
                        onMinimize = { KuroWindowBridge.minimize?.invoke() },
                        onToggleMaximize = { KuroWindowBridge.toggleMaximize?.invoke() },
                        onToggleFullscreen = vm::toggleFullscreen,
                        onClose = { KuroWindowBridge.close?.invoke() },
                        onDrag = { dx, dy -> KuroWindowBridge.dragBy?.invoke(dx, dy) },
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            if (isDesktopPlatform || (vm.showNowPlaying && vm.showFullLyrics)) {
                                Modifier
                            } else {
                                Modifier.statusBarsPadding()
                            },
                        ),
                ) {
                    if (vm.showNowPlaying) {
                        if (vm.showFullLyrics) {
                            FullLyricsScreen(
                                state = vm.playbackState,
                                accentColor = vm.accentColor,
                                lyrics = vm.lyrics,
                                lyricsLoading = vm.lyricsLoading,
                                isTranslatingLyrics = vm.isTranslatingLyrics,
                                showOriginal = vm.showOriginal,
                                showTransliteration = vm.showTransliteration,
                                showTranslation = vm.showTranslation,
                                canShowTranslation = vm.canShowTranslation,
                                translationAvailable = vm.translationAvailable,
                                lyricsFontScale = vm.lyricsFontScale,
                                onBack = vm::closeFullLyrics,
                                onToggleOriginal = vm::toggleOriginal,
                                onToggleTransliteration = vm::toggleTransliteration,
                                onToggleTranslation = vm::toggleTranslation,
                                onDecreaseLyricsFontScale = vm::decreaseLyricsFontScale,
                                onSetLyricsFontScale = vm::setLyricsFontScale,
                                onIncreaseLyricsFontScale = vm::increaseLyricsFontScale,
                                onSeekTo = vm::seekTo,
                                onReloadLyrics = vm::reloadLyricsForCurrent,
                                lyricsSources = vm.lyricsSources,
                                selectedLyricsSourceId = vm.selectedLyricsSourceId,
                                onSelectLyricsSource = vm::selectLyricsSource,
                            )
                        } else {
                            NowPlayingScreen(
                            state = vm.playbackState,
                            coverBitmap = vm.coverBitmap,
                            accentColor = vm.accentColor,
                            vuLevels = vm.vuLevels,
                            vuMeterEnabled = vm.vuMeterEnabled,
                            lyrics = vm.lyrics,
                            lyricsLoading = vm.lyricsLoading,
                            isTranslatingLyrics = vm.isTranslatingLyrics,
                            showOriginal = vm.showOriginal,
                            showTransliteration = vm.showTransliteration,
                            showTranslation = vm.showTranslation,
                            canShowTranslation = vm.canShowTranslation,
                            translationAvailable = vm.translationAvailable,
                            showQueueTab = vm.showQueueTab,
                            queue = vm.queue,
                            audioOutputExclusive = vm.outputSettings.exclusive,
                            isFullscreen = vm.isFullscreen,
                            shuffleEnabled = vm.shuffleEnabled,
                            repeatMode = vm.repeatMode,
                            onBack = vm::closeNowPlaying,
                            lyricsSources = vm.lyricsSources,
                            selectedLyricsSourceId = vm.selectedLyricsSourceId,
                            onSelectLyricsSource = vm::selectLyricsSource,
                            onTogglePlayPause = vm::togglePlayPause,
                            onPrevious = vm::playPrevious,
                            onNext = vm::playNext,
                            onSeekTo = vm::seekTo,
                            onToggleVuMeter = vm::toggleVuMeter,
                            onToggleShuffle = vm::toggleShuffle,
                            onCycleRepeat = vm::cycleRepeat,
                            onSetExclusive = vm::setExclusive,
                            onToggleOriginal = vm::toggleOriginal,
                            onToggleTransliteration = vm::toggleTransliteration,
                            onToggleTranslation = vm::toggleTranslation,
                            onAdjustLyricsOffset = vm::adjustLyricsOffset,
                            onOpenEq = vm::openEq,
                            onOpenSettings = vm::openSettings,
                            onOpenQueueTab = vm::openQueueTab,
                            onSetQueueTab = vm::setQueueTab,
                            showLyricsOffsetControls = vm.showLyricsOffsetControls,
                            onToggleFullscreen = vm::toggleFullscreen,
                            onReloadLyrics = vm::reloadLyricsForCurrent,
                            onOpenFullLyrics = vm::openFullLyrics,
                            lyricsFontScale = vm.lyricsFontScale,
                            onDecreaseLyricsFontScale = vm::decreaseLyricsFontScale,
                            onSetLyricsFontScale = vm::setLyricsFontScale,
                            onIncreaseLyricsFontScale = vm::increaseLyricsFontScale,
                            onPlayQueueTrack = vm::playQueueTrack,
                            onRemoveFromQueue = vm::removeFromQueue,
                            onClearQueue = vm::clearQueue,
                        )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            LibraryScreen(
                                subTab = vm.librarySubTab,
                                tracks = vm.filteredTracks,
                                totalTrackCount = vm.tracks.size,
                                foldersCount = vm.folders.size,
                                searchQuery = vm.searchQuery,
                                isScanning = vm.isScanning,
                                activeTrackPath = vm.playbackState.currentTrack?.path,
                                isPlaying = vm.playbackState.status == app.kuroaudio.player.bridge.PlayState.PLAYING,
                                accentColor = vm.accentColor,
                                selectedFolderPath = vm.selectedFolderPath,
                                queuePaths = vm.queue.map { it.path }.toSet(),
                                playlists = vm.playlists,
                                expandedPlaylistId = vm.expandedPlaylistId,
                                playlistTracks = vm.playlistTracks,
                                onPlayPlaylist = vm::playPlaylist,
                                onTogglePlaylistExpanded = vm::togglePlaylistExpanded,
                                onDeletePlaylist = vm::deletePlaylist,
                                onCreatePlaylist = { name -> vm.createPlaylist(name) },
                                onUpdateSearch = vm::updateSearchQuery,
                                onClearFolderFilter = { vm.selectFolder(null) },
                                onPickFolder = vm::pickAndScanFolder,
                                onOpenFolders = vm::openFolders,
                                onPlayAll = vm::playAll,
                                onShuffleAll = vm::shuffleAll,
                                onOpenSettings = vm::openSettings,
                                onSelectSubTab = vm::selectLibrarySubTab,
                                onPlayTrack = { track, context -> vm.playTrack(track, context) },
                                onAddToQueue = vm::addToQueue,
                                onRemoveFromQueue = vm::removeFromQueue,
                                onOpenAddToPlaylist = vm::openAddToPlaylist,
                                modifier = Modifier.weight(1f),
                            )
                            MiniPlayerBar(
                                state = vm.playbackState,
                                accentColor = vm.accentColor,
                                coverBitmap = vm.coverBitmap,
                                onTogglePlayPause = vm::togglePlayPause,
                                onPrevious = vm::playPrevious,
                                onNext = vm::playNext,
                                onOpenNowPlaying = vm::openNowPlaying,
                            )
                        }
                    }
                }
            }

            // ---------------- Overlays ----------------

            if (vm.showSettings) {
                SettingsScreen(
                    outputDevices = vm.outputDevices,
                    outputSettings = vm.outputSettings,
                    folders = vm.folders,
                    isScanning = vm.isScanning,
                    eqState = vm.eqState,
                    lyricsTargetLang = vm.lyricsTargetLang,
                    autoFetchLyrics = vm.autoFetchLyrics,
                    showLyricsOffsetControls = vm.showLyricsOffsetControls,
                    keepScreenOnLyrics = vm.keepScreenOnLyrics,
                    vuMeterEnabled = vm.vuMeterEnabled,
                    blurredBackground = vm.blurredBackground,
                    startFullscreen = vm.startFullscreen,
                    preferredCustomWindowControls = vm.preferredCustomWindowControls,
                    customWindowControls = vm.customWindowControls,
                    accentColor = vm.accentColor,
                    onSelectDevice = vm::selectOutputDevice,
                    onSetExclusive = vm::setExclusive,
                    onSetDsdMode = vm::setDsdMode,
                    onSetLockVolume100 = vm::setLockVolume100,
                    onSetBufferPreset = vm::setBufferPreset,
                    onRefreshDevices = vm::refreshOutputDevices,
                    onPickFolder = vm::pickAndScanFolder,
                    onRescanAll = vm::rescanAllFolders,
                    onRemoveFolder = vm::removeFolder,
                    onSetTargetLang = vm::setLyricsTargetLang,
                    onSetAutoFetchLyrics = vm::setAutoFetchLyrics,
                    onSetShowLyricsOffsetControls = vm::setShowLyricsOffsetControls,
                    onSetKeepScreenOnLyrics = vm::setKeepScreenOnLyrics,
                    onClearLyricsCache = vm::clearLyricsCache,
                    onOpenEq = vm::openEq,
                    onSetEqEnabled = vm::setEqEnabled,
                    onSetEqPreset = vm::setEqPreset,
                    onSetVuMeter = vm::setVuMeterEnabled,
                    onSetBlurredBackground = vm::setBlurredBackground,
                    onSetStartFullscreen = vm::setStartFullscreen,
                    onSetCustomWindowControls = vm::setCustomWindowControls,
                    onClose = vm::closeSettings,
                    modifier = Modifier.matchParentSize(),
                )
            }

            if (vm.showFolders) {
                FolderBrowserScreen(
                    folders = vm.folders,
                    selectedFolderPath = vm.selectedFolderPath,
                    isScanning = vm.isScanning,
                    onPickFolder = vm::pickAndScanFolder,
                    onSelectFolder = vm::selectFolder,
                    onRescanFolder = vm::rescanFolder,
                    onRescanAll = vm::rescanAllFolders,
                    onRemoveFolder = vm::removeFolder,
                    onClose = vm::closeFolders,
                    accentColor = vm.accentColor,
                )
            }

            if (vm.showEq) {
                EqPanel(
                    state = vm.eqState,
                    accentColor = vm.accentColor,
                    onToggleEnabled = vm::setEqEnabled,
                    onSelectPreset = vm::setEqPreset,
                    onChangeGains = vm::setEqBandGains,
                    onClose = vm::closeEq,
                )
            }

            val dialogTrack = vm.playlistDialogTrack
            if (dialogTrack != null) {
                AddToPlaylistDialog(
                    track = dialogTrack,
                    playlists = vm.playlists,
                    accentColor = vm.accentColor,
                    onAddExisting = { playlist -> vm.addToPlaylist(playlist.id, dialogTrack) },
                    onCreateNew = { name -> vm.createPlaylist(name, dialogTrack) },
                    onDismiss = vm::closeAddToPlaylist,
                )
            }

            val message = vm.statusMessage
            if (message != null && !vm.showSettings && !vm.showEq) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 92.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(KuroColors.SurfaceElevated)
                            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = message,
                            color = KuroColors.TextPrimary,
                            fontSize = 12.sp,
                            fontFamily = KuroSans,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 420.dp),
                        )
                        HoverIconButton(
                            icon = KuroIcons.Close,
                            contentDescription = "Đóng thông báo",
                            onClick = vm::clearStatusMessage,
                            size = 24.dp,
                            iconSize = 12.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddToPlaylistDialog(
    track: TrackModel,
    playlists: List<PlaylistModel>,
    accentColor: Color,
    onAddExisting: (PlaylistModel) -> Unit,
    onCreateNew: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .heightIn(max = 560.dp)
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Thêm vào playlist",
                        color = KuroColors.TextPrimary,
                        fontSize = 18.sp,
                        fontFamily = KuroSans,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = track.title,
                        color = KuroColors.TextSecondary,
                        fontSize = 12.sp,
                        fontFamily = KuroSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HoverIconButton(
                    icon = KuroIcons.Close,
                    contentDescription = "Đóng",
                    onClick = onDismiss,
                )
            }

            // Create a new playlist and add the track immediately.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(KuroColors.SurfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    if (newName.isEmpty()) {
                        Text(
                            text = "Tên playlist mới...",
                            color = KuroColors.TextTertiary,
                            fontSize = 13.sp,
                            fontFamily = KuroSans,
                        )
                    }
                    BasicTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = KuroColors.TextPrimary,
                            fontSize = 13.sp,
                            fontFamily = KuroSans,
                        ),
                        cursorBrush = SolidColor(accentColor),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                PillButton(
                    text = "Tạo & thêm",
                    icon = KuroIcons.Plus,
                    selected = true,
                    accent = accentColor,
                    enabled = newName.isNotBlank(),
                    onClick = {
                        val name = newName
                        newName = ""
                        onCreateNew(name)
                    },
                )
            }

            if (playlists.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    playlists.forEach { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(KuroColors.SurfaceElevated)
                                .clickable { onAddExisting(playlist) }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = playlist.name,
                                color = KuroColors.TextPrimary,
                                fontSize = 14.sp,
                                fontFamily = KuroSans,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${playlist.trackCount} bài",
                                color = KuroColors.TextTertiary,
                                fontSize = 11.sp,
                                fontFamily = KuroSans,
                            )
                            Text(
                                text = "Thêm",
                                color = accentColor,
                                fontSize = 12.sp,
                                fontFamily = KuroSans,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Chưa có playlist nào. Đặt tên ở trên để tạo playlist đầu tiên.",
                    color = KuroColors.TextTertiary,
                    fontSize = 12.sp,
                    fontFamily = KuroSans,
                )
            }
        }
    }
}
