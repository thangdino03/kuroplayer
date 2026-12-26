package app.kuroaudio.player.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.LyricsSnapshot
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.ui.components.LedVuMeter
import app.kuroaudio.player.ui.theme.KuroColors

@Composable
fun NowPlayingScreen(
    state: PlaybackSnapshot,
    coverBitmap: ImageBitmap?,
    accentColor: Color,
    vuLevels: VuSnapshot,
    vuMeterEnabled: Boolean,
    lyrics: LyricsSnapshot,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleVuMeter: () -> Unit,
    onToggleOriginal: () -> Unit,
    onToggleTransliteration: () -> Unit,
    onToggleTranslation: () -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().background(KuroColors.Background)) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PillButton(label = "< THƯ VIỆN", onClick = onBack)
            Text(text = "NOW PLAYING", style = MaterialTheme.typography.labelSmall)
            PillButton(
                label = if (vuMeterEnabled) "VU: ON" else "VU: OFF",
                highlighted = vuMeterEnabled,
                accentColor = accentColor,
                onClick = onToggleVuMeter,
            )
        }

        HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isWide = maxWidth >= 720.dp
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    PlayerControlsPane(
                        state = state,
                        coverBitmap = coverBitmap,
                        accentColor = accentColor,
                        vuLevels = vuLevels,
                        vuMeterEnabled = vuMeterEnabled,
                        onTogglePlayPause = onTogglePlayPause,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onSeekTo = onSeekTo,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    LyricsPane(
                        lyrics = lyrics,
                        positionMs = state.positionMs,
                        accentColor = accentColor,
                        showOriginal = showOriginal,
                        showTransliteration = showTransliteration,
                        showTranslation = showTranslation,
                        onToggleOriginal = onToggleOriginal,
                        onToggleTransliteration = onToggleTransliteration,
                        onToggleTranslation = onToggleTranslation,
                        onAdjustOffset = onAdjustLyricsOffset,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        PlayerControlsPane(
                            state = state,
                            coverBitmap = coverBitmap,
                            accentColor = accentColor,
                            vuLevels = vuLevels,
                            vuMeterEnabled = vuMeterEnabled,
                            onTogglePlayPause = onTogglePlayPause,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onSeekTo = onSeekTo,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        LyricsPane(
                            lyrics = lyrics,
                            positionMs = state.positionMs,
                            accentColor = accentColor,
                            showOriginal = showOriginal,
                            showTransliteration = showTransliteration,
                            showTranslation = showTranslation,
                            onToggleOriginal = onToggleOriginal,
                            onToggleTransliteration = onToggleTransliteration,
                            onToggleTranslation = onToggleTranslation,
                            onAdjustOffset = onAdjustLyricsOffset,
                            modifier = Modifier.fillMaxWidth().height(360.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerControlsPane(
    state: PlaybackSnapshot,
    coverBitmap: ImageBitmap?,
    accentColor: Color,
    vuLevels: VuSnapshot,
    vuMeterEnabled: Boolean,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Album Cover Art
        Box(
            modifier = Modifier
                .widthIn(max = 260.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(KuroColors.SurfaceElevated)
                .border(1.dp, KuroColors.Border, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (coverBitmap != null) {
                Image(
                    bitmap = coverBitmap,
                    contentDescription = track?.title ?: "Album Art",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = "NO COVER",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        // Track Title & Artist
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = track?.title ?: "Chưa phát bài nào",
                color = KuroColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (track != null) "${track.artist} — ${track.album}" else "",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Badges: Quality Tier + Detailed Specs + BIT-PERFECT
        if (track != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QualityBadge(tier = track.qualityTier)
                DetailSpecPill(track)
                BitPerfectBadge(active = state.bitPerfect)
            }

            // Signal Path
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KuroColors.SurfaceElevated, RoundedCornerShape(6.dp))
                    .border(1.dp, KuroColors.Border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = state.signalPath,
                    color = KuroColors.TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Seekbar
        val duration = state.durationMs.coerceAtLeast(1L)
        var draggingPos by remember { mutableStateOf<Float?>(null) }
        val sliderValue = draggingPos ?: (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

        Column(modifier = Modifier.fillMaxWidth()) {
            Slider(
                value = sliderValue,
                onValueChange = { draggingPos = it },
                onValueChangeFinished = {
                    draggingPos?.let { onSeekTo((it * duration).toLong()) }
                    draggingPos = null
                },
                colors = SliderDefaults.colors(
                    thumbColor = accentColor,
                    activeTrackColor = accentColor,
                    inactiveTrackColor = KuroColors.Border,
                ),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDuration(state.positionMs),
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = formatDuration(state.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        // Transport Controls
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillButton(label = "PREV", onClick = onPrevious)
            PillButton(
                label = if (state.status == PlayState.PLAYING) "PAUSE" else "PLAY",
                highlighted = state.status == PlayState.PLAYING,
                accentColor = accentColor,
                onClick = onTogglePlayPause,
            )
            PillButton(label = "NEXT", onClick = onNext)
        }

        // Classic Horizontal Stereo LED VU Meter (hidden & polling stopped when OFF)
        if (vuMeterEnabled) {
            LedVuMeter(levels = vuLevels)
        }
    }
}

@Composable
private fun LyricsPane(
    lyrics: LyricsSnapshot,
    positionMs: Long,
    accentColor: Color,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    onToggleOriginal: () -> Unit,
    onToggleTransliteration: () -> Unit,
    onToggleTranslation: () -> Unit,
    onAdjustOffset: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val effectivePos = (positionMs + lyrics.offsetMs).coerceAtLeast(0L)
    val activeIndex = remember(lyrics.lines, effectivePos) {
        lyrics.lines.indexOfLast { it.timestampMs <= effectivePos }
    }

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && activeIndex < lyrics.lines.size) {
            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = KuroColors.SurfaceElevated,
        border = BorderStroke(1.dp, KuroColors.Border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Lyrics Toolbar: Tier toggles + ±0.1s offset
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PillButton(
                    label = "GỐC",
                    highlighted = showOriginal,
                    accentColor = accentColor,
                    onClick = onToggleOriginal,
                )
                PillButton(
                    label = "PHIÊN ÂM",
                    highlighted = showTransliteration,
                    accentColor = accentColor,
                    onClick = onToggleTransliteration,
                )
                PillButton(
                    label = "DỊCH",
                    highlighted = showTranslation,
                    accentColor = accentColor,
                    onClick = onToggleTranslation,
                )

                Spacer(modifier = Modifier.weight(1f))

                PillButton(label = "-0.1s", onClick = { onAdjustOffset(-100L) })
                Text(
                    text = formatOffsetSec(lyrics.offsetMs),
                    style = MaterialTheme.typography.labelSmall,
                )
                PillButton(label = "+0.1s", onClick = { onAdjustOffset(100L) })
            }

            HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)

            if (lyrics.lines.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Không tìm thấy lời bài hát (${lyrics.source})",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(lyrics.lines) { idx, line ->
                        val isActive = idx == activeIndex
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (showOriginal && line.original.isNotEmpty()) {
                                Text(
                                    text = line.original,
                                    color = if (isActive) accentColor else KuroColors.TextPrimary,
                                    fontSize = if (isActive) 15.sp else 14.sp,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                            if (showTransliteration && line.transliteration.isNotEmpty()) {
                                Text(
                                    text = line.transliteration,
                                    color = if (isActive) KuroColors.TextPrimary else KuroColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            if (showTranslation && line.translation.isNotEmpty()) {
                                Text(
                                    text = line.translation,
                                    color = KuroColors.TextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailSpecPill(track: TrackModel) {
    val khz = if (track.sampleRateHz <= 0) "?kHz"
    else if (track.sampleRateHz % 1000 == 0) "${track.sampleRateHz / 1000}kHz"
    else "${(track.sampleRateHz / 100) / 10.0}kHz"
    val bits = if (track.bitDepth > 0) "${track.bitDepth}-bit/" else ""
    val kbps = if (track.bitrateKbps > 0) " • ${track.bitrateKbps} kbps" else ""
    Box(
        modifier = Modifier
            .background(KuroColors.SurfaceElevated, RoundedCornerShape(4.dp))
            .border(1.dp, KuroColors.Border, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = "$bits$khz ${track.format}$kbps",
            color = KuroColors.TextSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun BitPerfectBadge(active: Boolean) {
    val border = if (active) KuroColors.Accent else KuroColors.Border
    val fg = if (active) KuroColors.Accent else KuroColors.TextSecondary
    Box(
        modifier = Modifier
            .background(KuroColors.Background, RoundedCornerShape(4.dp))
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = "BIT-PERFECT",
            color = fg,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun PillButton(
    label: String,
    highlighted: Boolean = false,
    accentColor: Color = KuroColors.Accent,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = KuroColors.Background,
        border = BorderStroke(1.dp, if (highlighted) accentColor else KuroColors.Border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = if (highlighted) accentColor else KuroColors.TextPrimary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

private fun formatOffsetSec(offsetMs: Long): String {
    val sign = if (offsetMs >= 0) "+" else "-"
    val absTenths = kotlin.math.abs(offsetMs) / 100
    val whole = absTenths / 10
    val frac = absTenths % 10
    return "$sign$whole.${frac}s"
}
