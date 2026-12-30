package app.kuroaudio.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.LyricLineModel
import app.kuroaudio.player.bridge.LyricsSnapshot
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroMono
import app.kuroaudio.player.ui.theme.KuroSans

/**
 * Dedicated full-screen lyrics page shared by Android and Windows.
 *
 * Only lyrics-focused UI: a compact header (back, track title + artist, original /
 * transliteration / translation toggles and font zoom) above a large lyrics list that
 * seeks on tap, auto-scrolls to the active line and scales text directly via `sp`
 * (no `graphicsLayer` scale), so zoomed lines never get clipped.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FullLyricsScreen(
    state: PlaybackSnapshot,
    accentColor: Color,
    lyrics: LyricsSnapshot,
    lyricsLoading: Boolean,
    isTranslatingLyrics: Boolean,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    canShowTranslation: Boolean,
    translationAvailable: Boolean,
    lyricsFontScale: Float,
    onBack: () -> Unit,
    onToggleOriginal: () -> Unit,
    onToggleTransliteration: () -> Unit,
    onToggleTranslation: () -> Unit,
    onDecreaseLyricsFontScale: () -> Unit,
    onSetLyricsFontScale: (Float) -> Unit,
    onIncreaseLyricsFontScale: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onReloadLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack
    val titleLine = if (track != null) {
        val artist = track.artist.ifBlank { "Không rõ nghệ sĩ" }
        "${track.title} • $artist"
    } else {
        "Chưa phát bài nào"
    }
    val hasTransliteration = remember(lyrics.lines) {
        lyrics.lines.any { it.transliteration.isNotBlank() && it.transliteration != it.original }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KuroColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // ---- Compact header ----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 4.dp, bottom = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HoverIconButton(
                    icon = KuroIcons.Back,
                    contentDescription = "Quay lại Now Playing",
                    onClick = onBack,
                    tint = KuroColors.TextSecondary,
                    hoverTint = KuroColors.TextPrimary,
                    size = 36.dp,
                    iconSize = 20.dp,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = titleLine,
                    color = KuroColors.TextPrimary,
                    fontSize = 14.sp,
                    fontFamily = KuroSans,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // Wraps on narrow phones instead of overflowing horizontally.
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(KuroColors.Surface)
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LyricsTextToggle(
                        label = "Gốc",
                        active = showOriginal,
                        enabled = true,
                        accentColor = accentColor,
                        onClick = onToggleOriginal,
                    )
                    LyricsTextToggle(
                        label = "Phiên âm",
                        active = showTransliteration && hasTransliteration,
                        enabled = hasTransliteration,
                        accentColor = accentColor,
                        onClick = onToggleTransliteration,
                    )
                    LyricsTextToggle(
                        label = "Dịch",
                        active = showTranslation && translationAvailable,
                        enabled = canShowTranslation && !isTranslatingLyrics,
                        accentColor = accentColor,
                        onClick = onToggleTranslation,
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(KuroColors.Surface)
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LyricsTextAction(
                        label = "A-",
                        enabled = lyricsFontScale > 0.75f,
                        onClick = onDecreaseLyricsFontScale,
                    )
                    Text(
                        text = "${(lyricsFontScale * 100).toInt()}%",
                        color = KuroColors.TextSecondary,
                        fontSize = 11.sp,
                        fontFamily = KuroMono,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onSetLyricsFontScale(1.0f) }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                    )
                    LyricsTextAction(
                        label = "A+",
                        enabled = lyricsFontScale < 1.6f,
                        onClick = onIncreaseLyricsFontScale,
                    )
                }
            }
        }

        // ---- Lyrics body ----
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            val horizontalPadding = if (maxWidth >= 720.dp) 88.dp else 20.dp
            when {
                lyricsLoading && lyrics.lines.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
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
                }

                lyrics.lines.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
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
                }

                else -> {
                    FullLyricsList(
                        lines = lyrics.lines,
                        offsetMs = lyrics.offsetMs,
                        positionMs = state.positionMs,
                        showOriginal = showOriginal,
                        showTransliteration = showTransliteration && hasTransliteration,
                        showTranslation = showTranslation && canShowTranslation,
                        horizontalPadding = horizontalPadding,
                        lyricsFontScale = lyricsFontScale,
                        onSeekTo = onSeekTo,
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsTextToggle(
    label: String,
    active: Boolean,
    enabled: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) accentColor.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = when {
                !enabled -> KuroColors.TextTertiary.copy(alpha = 0.55f)
                active -> accentColor
                else -> KuroColors.TextSecondary
            },
            fontSize = 12.sp,
            fontFamily = KuroSans,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun LyricsTextAction(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) KuroColors.TextSecondary else KuroColors.TextTertiary.copy(alpha = 0.5f),
            fontSize = 12.sp,
            fontFamily = KuroSans,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun FullLyricsList(
    lines: List<LyricLineModel>,
    offsetMs: Long,
    positionMs: Long,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    horizontalPadding: Dp,
    lyricsFontScale: Float,
    onSeekTo: (Long) -> Unit,
) {
    val listState = rememberLazyListState()
    val effectivePos = (positionMs + offsetMs).coerceAtLeast(0L)
    val activeIndex = remember(lines, effectivePos) {
        lines.indexOfLast { it.timestampMs <= effectivePos }
    }

    LaunchedEffect(
        activeIndex,
        lines.size,
        lyricsFontScale,
        showOriginal,
        showTransliteration,
        showTranslation,
    ) {
        if (activeIndex in lines.indices) {
            // Centre using the real measured row height so font zoom / toggles never push
            // the active line out of the viewport.
            listState.centerOnItem(activeIndex, lines.size, animate = true)
        } else if (activeIndex < 0 && listState.firstVisibleItemIndex != 0) {
            listState.scrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = horizontalPadding,
            vertical = 40.dp,
        ),
        verticalArrangement = Arrangement.spacedBy((22f * lyricsFontScale).dp),
    ) {
        itemsIndexed(lines) { index, line ->
            FullLyricLineRow(
                line = line,
                isActive = index == activeIndex,
                showOriginal = showOriginal,
                showTransliteration = showTransliteration,
                showTranslation = showTranslation,
                lyricsFontScale = lyricsFontScale,
                onClick = { onSeekTo(line.timestampMs) },
            )
        }
    }
}

@Composable
private fun FullLyricLineRow(
    line: LyricLineModel,
    isActive: Boolean,
    showOriginal: Boolean,
    showTransliteration: Boolean,
    showTranslation: Boolean,
    lyricsFontScale: Float,
    onClick: () -> Unit,
) {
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
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showOriginalLine && original.isNotEmpty()) {
            Text(
                text = original,
                color = if (isActive) Color.White else KuroColors.TextPrimary.copy(alpha = 0.50f),
                fontSize = ((if (isActive) 24f else 18f) * lyricsFontScale).sp,
                lineHeight = ((if (isActive) 31f else 25f) * lyricsFontScale).sp,
                fontFamily = KuroSans,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                softWrap = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showTranslitLine) {
            Text(
                text = translit,
                color = if (isActive) {
                    KuroColors.TextSecondary
                } else {
                    KuroColors.TextTertiary.copy(alpha = 0.80f)
                },
                fontSize = ((if (isActive) 15f else 12f) * lyricsFontScale).sp,
                lineHeight = ((if (isActive) 21f else 17f) * lyricsFontScale).sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Normal,
                softWrap = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showTranslationLine) {
            Text(
                text = translation,
                color = if (isActive) {
                    KuroColors.TextPrimary.copy(alpha = 0.90f)
                } else {
                    KuroColors.TextSecondary.copy(alpha = 0.65f)
                },
                fontSize = ((if (isActive) 17f else 13f) * lyricsFontScale).sp,
                lineHeight = ((if (isActive) 24f else 19f) * lyricsFontScale).sp,
                fontFamily = KuroSans,
                fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                softWrap = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
