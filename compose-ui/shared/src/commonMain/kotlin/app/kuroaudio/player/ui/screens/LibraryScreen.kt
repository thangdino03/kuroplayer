package app.kuroaudio.player.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.QualityTier
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.viewmodel.LibrarySubTab

@Composable
fun LibraryScreen(
    subTab: LibrarySubTab,
    tracks: List<TrackModel>,
    activeTrackPath: String?,
    onSelectSubTab: (LibrarySubTab) -> Unit,
    onPlayTrack: (TrackModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        // Sub-tabs row: All Tracks | Albums | Artists
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(KuroColors.Background)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibrarySubTab.entries.forEach { tab ->
                val selected = tab == subTab
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (selected) KuroColors.SurfaceElevated else KuroColors.Background,
                    border = BorderStroke(
                        1.dp,
                        if (selected) KuroColors.Accent else KuroColors.Border,
                    ),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.clickable { onSelectSubTab(tab) },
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
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${tracks.size} bài",
                style = MaterialTheme.typography.labelSmall,
            )
        }

        HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)

        if (tracks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Thư viện trống. Hãy sang tab Thư mục để thêm nhạc.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            return
        }

        when (subTab) {
            LibrarySubTab.ALL_TRACKS -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(tracks, key = { it.path }) { track ->
                        TrackRowCard(
                            track = track,
                            isPlaying = track.path == activeTrackPath,
                            onClick = { onPlayTrack(track) },
                        )
                    }
                }
            }

            LibrarySubTab.ALBUMS -> {
                val albums = tracks.groupBy { it.album }.entries.toList()
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(albums, key = { it.key }) { (albumName, albumTracks) ->
                        GroupCard(
                            title = albumName,
                            subtitle = "${albumTracks.firstOrNull()?.artist ?: "Unknown"} • ${albumTracks.size} bài",
                            onClick = { albumTracks.firstOrNull()?.let(onPlayTrack) },
                        )
                    }
                }
            }

            LibrarySubTab.ARTISTS -> {
                val artists = tracks.groupBy { it.artist }.entries.toList()
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(artists, key = { it.key }) { (artistName, artistTracks) ->
                        GroupCard(
                            title = artistName,
                            subtitle = "${artistTracks.size} bài hát",
                            onClick = { artistTracks.firstOrNull()?.let(onPlayTrack) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TrackRowCard(
    track: TrackModel,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(6.dp),
        color = if (isPlaying) KuroColors.SurfaceElevated else KuroColors.Surface,
        border = BorderStroke(1.dp, if (isPlaying) KuroColors.Accent else KuroColors.Border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = if (isPlaying) KuroColors.Accent else KuroColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${track.artist} • ${track.album}",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            QualityBadge(tier = track.qualityTier)

            Text(
                text = formatSpecs(track),
                style = MaterialTheme.typography.labelSmall,
            )

            Text(
                text = formatDuration(track.durationMs),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.width(42.dp),
            )
        }
    }
}

@Composable
private fun GroupCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(6.dp),
        color = KuroColors.Surface,
        border = BorderStroke(1.dp, KuroColors.Border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun QualityBadge(tier: QualityTier) {
    val (bg, border, fg) = when (tier) {
        QualityTier.HI_RES_LOSSLESS -> Triple(Color(0xFF211C0D), KuroColors.BadgeHiRes, KuroColors.BadgeHiRes)
        QualityTier.DSD -> Triple(Color(0xFF1E142B), KuroColors.BadgeDsd, KuroColors.BadgeDsd)
        QualityTier.LOSSLESS -> Triple(Color(0xFF0D2115), KuroColors.Accent, KuroColors.Accent)
        else -> Triple(KuroColors.SurfaceElevated, KuroColors.Border, KuroColors.TextSecondary)
    }
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(4.dp))
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = tier.label.uppercase(),
            color = fg,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun formatSpecs(track: TrackModel): String {
    val khz = if (track.sampleRateHz <= 0) "?kHz"
    else if (track.sampleRateHz % 1000 == 0) "${track.sampleRateHz / 1000}kHz"
    else "${(track.sampleRateHz / 100) / 10.0}kHz"
    val bits = if (track.bitDepth > 0) "${track.bitDepth}b/" else ""
    return "$bits$khz ${track.format}"
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0L)
    val mins = totalSec / 60
    val secs = totalSec % 60
    val mStr = mins.toString().padStart(2, '0')
    val sStr = secs.toString().padStart(2, '0')
    return "$mStr:$sStr"
}
