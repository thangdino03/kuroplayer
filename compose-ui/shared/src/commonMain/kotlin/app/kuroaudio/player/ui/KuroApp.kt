package app.kuroaudio.player.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.defaultLibraryDbPath
import app.kuroaudio.player.ui.components.MiniPlayerBar
import app.kuroaudio.player.ui.screens.FolderBrowserScreen
import app.kuroaudio.player.ui.screens.LibraryScreen
import app.kuroaudio.player.ui.screens.NowPlayingScreen
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroTheme
import app.kuroaudio.player.viewmodel.KuroPlayerViewModel
import app.kuroaudio.player.viewmodel.MainNavTab

@Composable
fun KuroApp(
    dbPath: String = defaultLibraryDbPath(),
) {
    val vm = remember(dbPath) { KuroPlayerViewModel(dbPath = dbPath) }

    KuroTheme(accentColor = vm.accentColor) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Spacebar -> {
                            vm.togglePlayPause()
                            true
                        }
                        Key.DirectionLeft -> {
                            vm.seekBy(-5_000L)
                            true
                        }
                        Key.DirectionRight -> {
                            vm.seekBy(5_000L)
                            true
                        }
                        else -> false
                    }
                },
            color = KuroColors.Background,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            if (vm.showNowPlaying) {
                NowPlayingScreen(
                    state = vm.playbackState,
                    coverBitmap = vm.coverBitmap,
                    accentColor = vm.accentColor,
                    vuLevels = vm.vuLevels,
                    vuMeterEnabled = vm.vuMeterEnabled,
                    lyrics = vm.lyrics,
                    showOriginal = vm.showOriginal,
                    showTransliteration = vm.showTransliteration,
                    showTranslation = vm.showTranslation,
                    onBack = vm::closeNowPlaying,
                    onTogglePlayPause = vm::togglePlayPause,
                    onPrevious = vm::playPrevious,
                    onNext = vm::playNext,
                    onSeekTo = vm::seekTo,
                    onToggleVuMeter = vm::toggleVuMeter,
                    onToggleOriginal = vm::toggleOriginal,
                    onToggleTransliteration = vm::toggleTransliteration,
                    onToggleTranslation = vm::toggleTranslation,
                    onAdjustLyricsOffset = vm::adjustLyricsOffset,
                )
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Top Header + Navigation Tabs + Search
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(KuroColors.Background)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "KUROAUDIO",
                            style = MaterialTheme.typography.titleLarge,
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MainNavTab.entries.forEach { tab ->
                                val selected = tab == vm.mainTab
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (selected) KuroColors.SurfaceElevated else KuroColors.Background,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) vm.accentColor else KuroColors.Border,
                                    ),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                    modifier = Modifier.clickable { vm.selectMainTab(tab) },
                                ) {
                                    Text(
                                        text = tab.title,
                                        color = if (selected) KuroColors.TextPrimary else KuroColors.TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        // Quick Search Bar
                        Box(
                            modifier = Modifier
                                .width(240.dp)
                                .background(KuroColors.SurfaceElevated, RoundedCornerShape(6.dp))
                                .border(1.dp, KuroColors.Border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            if (vm.searchQuery.isEmpty()) {
                                Text(
                                    text = "Tìm bài hát, ca sĩ, album...",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            BasicTextField(
                                value = vm.searchQuery,
                                onValueChange = vm::updateSearchQuery,
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = KuroColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.SansSerif,
                                ),
                                cursorBrush = SolidColor(vm.accentColor),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)

                    // Active Screen
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (vm.mainTab) {
                            MainNavTab.LIBRARY -> {
                                LibraryScreen(
                                    subTab = vm.librarySubTab,
                                    tracks = vm.filteredTracks,
                                    activeTrackPath = vm.playbackState.currentTrack?.path,
                                    onSelectSubTab = vm::selectLibrarySubTab,
                                    onPlayTrack = vm::playTrack,
                                )
                            }

                            MainNavTab.FOLDERS -> {
                                FolderBrowserScreen(
                                    folders = vm.folders,
                                    tracks = vm.filteredTracks,
                                    selectedFolderPath = vm.selectedFolderPath,
                                    activeTrackPath = vm.playbackState.currentTrack?.path,
                                    isScanning = vm.isScanning,
                                    onSelectFolder = vm::selectFolder,
                                    onScanFolder = vm::scanFolder,
                                    onRemoveFolder = vm::removeFolder,
                                    onPlayTrack = vm::playTrack,
                                )
                            }
                        }
                    }

                    // Bottom Mini Player
                    MiniPlayerBar(
                        state = vm.playbackState,
                        onTogglePlayPause = vm::togglePlayPause,
                        onPrevious = vm::playPrevious,
                        onNext = vm::playNext,
                        onOpenNowPlaying = vm::openNowPlaying,
                    )
                }
            }
        }
    }
}
