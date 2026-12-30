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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.PlaylistModel
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.components.HoverRowLayout
import app.kuroaudio.player.ui.components.LoadingPill
import app.kuroaudio.player.ui.components.PillButton
import app.kuroaudio.player.ui.components.SegmentedControl
import app.kuroaudio.player.ui.components.ThinDivider
import app.kuroaudio.player.ui.components.TrackCoverThumb
import app.kuroaudio.player.ui.components.formatDateAdded
import app.kuroaudio.player.ui.components.formatDuration
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroMono
import app.kuroaudio.player.ui.theme.KuroSans
import app.kuroaudio.player.viewmodel.LibrarySubTab

/**
 * Spotify-style library: gradient header from cover art, native folder picker button,
 * Play all / Shuffle, and a clean table `# | Title | Album | Date added | clock`.
 * Only the header has a hairline divider; rows highlight on hover and the active track
 * takes the filtered accent color.
 */
@Composable
fun LibraryScreen(
    subTab: LibrarySubTab,
    tracks: List<TrackModel>,
    totalTrackCount: Int,
    foldersCount: Int,
    searchQuery: String,
    isScanning: Boolean,
    activeTrackPath: String?,
    isPlaying: Boolean,
    accentColor: Color,
    selectedFolderPath: String?,
    queuePaths: Set<String>,
    playlists: List<PlaylistModel>,
    expandedPlaylistId: Long?,
    playlistTracks: List<TrackModel>,
    onPlayPlaylist: (PlaylistModel) -> Unit,
    onTogglePlaylistExpanded: (Long) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onUpdateSearch: (String) -> Unit,
    onClearFolderFilter: () -> Unit,
    onPickFolder: () -> Unit,
    onOpenFolders: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectSubTab: (LibrarySubTab) -> Unit,
    onPlayTrack: (TrackModel, List<TrackModel>) -> Unit,
    onAddToQueue: (TrackModel) -> Unit,
    onRemoveFromQueue: (TrackModel) -> Unit,
    onOpenAddToPlaylist: (TrackModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        val showAlbum = maxWidth >= 940.dp
        var menuForPath by remember { mutableStateOf<String?>(null) }

        Column(modifier = Modifier.fillMaxSize()) {
            // ---------------- Gradient header ----------------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to accentColor.copy(alpha = 0.30f),
                            0.55f to accentColor.copy(alpha = 0.10f),
                            1f to Color.Transparent,
                        ),
                    )
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Thư viện",
                            color = KuroColors.TextPrimary,
                            fontSize = 30.sp,
                            fontFamily = KuroSans,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                        )
                        Text(
                            text = "$totalTrackCount bài hát • $foldersCount thư mục",
                            color = KuroColors.TextSecondary,
                            fontSize = 13.sp,
                            fontFamily = KuroSans,
                        )
                    }
                    if (wide) {
                        SearchField(
                            value = searchQuery,
                            onValueChange = onUpdateSearch,
                            accentColor = accentColor,
                            modifier = Modifier.width(280.dp),
                        )
                    }
                    HoverIconButton(
                        icon = KuroIcons.Settings,
                        contentDescription = "Cài đặt",
                        onClick = onOpenSettings,
                        tint = KuroColors.TextPrimary,
                        size = 38.dp,
                        iconSize = 19.dp,
                        background = KuroColors.Surface.copy(alpha = 0.7f),
                    )
                }

                if (!wide) {
                    SearchField(
                        value = searchQuery,
                        onValueChange = onUpdateSearch,
                        accentColor = accentColor,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PillButton(
                        text = "Chọn thư mục",
                        icon = KuroIcons.Folder,
                        selected = true,
                        accent = accentColor,
                        enabled = !isScanning,
                        onClick = onPickFolder,
                    )
                    PillButton(
                        text = "Phát tất cả",
                        icon = KuroIcons.Play,
                        enabled = tracks.isNotEmpty(),
                        onClick = onPlayAll,
                    )
                    PillButton(
                        text = "Trộn",
                        icon = KuroIcons.Shuffle,
                        enabled = tracks.isNotEmpty(),
                        onClick = onShuffleAll,
                    )
                    if (wide) {
                        PillButton(
                            text = "Quản lý thư mục",
                            icon = KuroIcons.Settings,
                            onClick = onOpenFolders,
                        )
                    } else {
                        HoverIconButton(
                            icon = KuroIcons.Folder,
                            contentDescription = "Quản lý thư mục",
                            onClick = onOpenFolders,
                            size = 34.dp,
                            iconSize = 17.dp,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (isScanning) {
                        LoadingPill(text = "Đang quét thư viện...")
                    }
                }
            }

            // ---------------- Sub-tabs + active folder filter ----------------
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SegmentedControl(
                    options = LibrarySubTab.entries.map { it.title },
                    selectedIndex = subTab.ordinal,
                    onSelect = { onSelectSubTab(LibrarySubTab.entries[it]) },
                    accent = accentColor,
                )
                if (selectedFolderPath != null) {
                    val folderName = selectedFolderPath
                        .trimEnd('/', '\\')
                        .substringAfterLast('/')
                        .substringAfterLast('\\')
                        .ifBlank { selectedFolderPath }
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(50))
                            .background(accentColor.copy(alpha = 0.16f))
                            .padding(start = 10.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = KuroIcons.Folder,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = folderName,
                            color = accentColor,
                            fontSize = 11.sp,
                            fontFamily = KuroSans,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        HoverIconButton(
                            icon = KuroIcons.Close,
                            contentDescription = "Bỏ lọc thư mục",
                            onClick = onClearFolderFilter,
                            size = 22.dp,
                            iconSize = 12.dp,
                            tint = accentColor,
                            hoverTint = accentColor,
                            circle = false,
                        )
                    }
                }
            }

            // ---------------- Content ----------------
            if (tracks.isEmpty() && subTab != LibrarySubTab.PLAYLISTS) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = KuroIcons.MusicNote,
                            contentDescription = null,
                            tint = KuroColors.TextTertiary,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                "Không tìm thấy bài hát phù hợp"
                            } else {
                                "Thư viện đang trống"
                            },
                            color = KuroColors.TextPrimary,
                            fontSize = 16.sp,
                            fontFamily = KuroSans,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                "Thử từ khóa khác hoặc xóa bộ lọc tìm kiếm."
                            } else {
                                "Chọn thư mục nhạc trên máy để KuroAudio quét và thêm vào thư viện."
                            },
                            color = KuroColors.TextSecondary,
                            fontSize = 13.sp,
                            fontFamily = KuroSans,
                            textAlign = TextAlign.Center,
                        )
                        if (searchQuery.isBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            PillButton(
                                text = "Chọn thư mục nhạc",
                                icon = KuroIcons.Folder,
                                selected = true,
                                accent = accentColor,
                                enabled = !isScanning,
                                onClick = onPickFolder,
                            )
                        }
                    }
                }
            } else {
                when (subTab) {
                    LibrarySubTab.ALL_TRACKS -> {
                        // Table header — only a hairline divider under the header row.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "#",
                                color = KuroColors.TextTertiary,
                                fontSize = 11.sp,
                                fontFamily = KuroSans,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.width(30.dp),
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "Tiêu đề",
                                color = KuroColors.TextTertiary,
                                fontSize = 11.sp,
                                fontFamily = KuroSans,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            if (showAlbum) {
                                Text(
                                    text = "Album",
                                    color = KuroColors.TextTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = KuroSans,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(0.55f),
                                )
                            }
                            if (wide) {
                                Text(
                                    text = "Ngày thêm",
                                    color = KuroColors.TextTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = KuroSans,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.width(96.dp),
                                )
                            }
                            Box(modifier = Modifier.width(52.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = KuroIcons.Clock,
                                    contentDescription = "Thời lượng",
                                    tint = KuroColors.TextTertiary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(30.dp))
                        }
                        ThinDivider(modifier = Modifier.padding(horizontal = 20.dp))

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
                        ) {
                            itemsIndexed(tracks, key = { _, t -> t.path }) { index, track ->
                                val isActive = track.path == activeTrackPath
                                LibraryTrackRow(
                                    index = index,
                                    track = track,
                                    isActive = isActive,
                                    isPlaying = isActive && isPlaying,
                                    showAlbum = showAlbum,
                                    showDate = wide,
                                    accentColor = accentColor,
                                    menuExpanded = menuForPath == track.path,
                                    inQueue = queuePaths.contains(track.path),
                                    onPlay = { onPlayTrack(track, tracks) },
                                    onMoreClick = { menuForPath = if (menuForPath == track.path) null else track.path },
                                    onDismissMenu = { menuForPath = null },
                                    onAddToQueue = { menuForPath = null; onAddToQueue(track) },
                                    onRemoveFromQueue = { menuForPath = null; onRemoveFromQueue(track) },
                                    onAddToPlaylist = { menuForPath = null; onOpenAddToPlaylist(track) },
                                )
                            }
                        }
                    }

                    LibrarySubTab.ALBUMS -> {
                        val albums = remember(tracks) {
                            tracks.groupBy { it.album.ifBlank { "Không rõ album" } }.entries.toList()
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(albums, key = { it.key }) { (albumName, albumTracks) ->
                                GroupRow(
                                    title = albumName,
                                    subtitle = "${albumTracks.firstOrNull()?.artist ?: "Không rõ nghệ sĩ"} • ${albumTracks.size} bài",
                                    coverTrack = albumTracks.firstOrNull(),
                                    accentColor = accentColor,
                                    onPlay = {
                                        albumTracks.firstOrNull()?.let { onPlayTrack(it, albumTracks) }
                                    },
                                )
                            }
                        }
                    }

                    LibrarySubTab.ARTISTS -> {
                        val artists = remember(tracks) {
                            tracks.groupBy { it.artist.ifBlank { "Không rõ nghệ sĩ" } }.entries.toList()
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(artists, key = { it.key }) { (artistName, artistTracks) ->
                                val albumCount = artistTracks.map { it.album }.distinct().size
                                GroupRow(
                                    title = artistName,
                                    subtitle = "${artistTracks.size} bài hát • $albumCount album",
                                    coverTrack = artistTracks.firstOrNull(),
                                    accentColor = accentColor,
                                    onPlay = {
                                        artistTracks.firstOrNull()?.let { onPlayTrack(it, artistTracks) }
                                    },
                                    roundCover = true,
                                )
                            }
                        }
                    }

                    LibrarySubTab.PLAYLISTS -> {
                        var newPlaylistName by remember { mutableStateOf("") }
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(50))
                                        .background(KuroColors.Surface)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = KuroIcons.Queue,
                                        contentDescription = null,
                                        tint = KuroColors.TextTertiary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (newPlaylistName.isEmpty()) {
                                            Text(
                                                text = "Tên playlist mới...",
                                                color = KuroColors.TextTertiary,
                                                fontSize = 13.sp,
                                                fontFamily = KuroSans,
                                                maxLines = 1,
                                            )
                                        }
                                        BasicTextField(
                                            value = newPlaylistName,
                                            onValueChange = { newPlaylistName = it },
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
                                }
                                PillButton(
                                    text = "Tạo playlist",
                                    icon = KuroIcons.Plus,
                                    selected = true,
                                    accent = accentColor,
                                    enabled = newPlaylistName.isNotBlank(),
                                    onClick = {
                                        val name = newPlaylistName
                                        newPlaylistName = ""
                                        onCreatePlaylist(name)
                                    },
                                )
                            }

                            if (playlists.isEmpty()) {
                                Box(
                                    modifier = Modifier.fillMaxSize().padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Chưa có playlist nào. Đặt tên ở trên để tạo playlist đầu tiên, " +
                                            "hoặc thêm bài hát từ menu ⋮ của từng bài.",
                                        color = KuroColors.TextSecondary,
                                        fontSize = 13.sp,
                                        fontFamily = KuroSans,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 18.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    itemsIndexed(playlists, key = { _, p -> p.id }) { _, playlist ->
                                        val expanded = expandedPlaylistId == playlist.id
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(KuroColors.Surface.copy(alpha = 0.78f))
                                                .padding(vertical = 4.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { onTogglePlaylistExpanded(playlist.id) }
                                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(accentColor.copy(alpha = 0.16f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = KuroIcons.Queue,
                                                        contentDescription = null,
                                                        tint = accentColor,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = playlist.name,
                                                        color = KuroColors.TextPrimary,
                                                        fontSize = 14.sp,
                                                        fontFamily = KuroSans,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = "${playlist.trackCount} bài hát",
                                                        color = KuroColors.TextSecondary,
                                                        fontSize = 11.sp,
                                                        fontFamily = KuroSans,
                                                    )
                                                }
                                                HoverIconButton(
                                                    icon = KuroIcons.Play,
                                                    contentDescription = "Phát playlist",
                                                    onClick = { onPlayPlaylist(playlist) },
                                                    tint = accentColor,
                                                    hoverTint = accentColor,
                                                    size = 34.dp,
                                                    iconSize = 16.dp,
                                                )
                                                HoverIconButton(
                                                    icon = KuroIcons.Delete,
                                                    contentDescription = "Xóa playlist",
                                                    onClick = { onDeletePlaylist(playlist.id) },
                                                    size = 34.dp,
                                                    iconSize = 16.dp,
                                                    hoverTint = KuroColors.Danger,
                                                )
                                                Text(
                                                    text = if (expanded) "Ẩn" else "Xem",
                                                    color = KuroColors.TextSecondary,
                                                    fontSize = 11.sp,
                                                    fontFamily = KuroSans,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier.padding(horizontal = 6.dp),
                                                )
                                            }
                                            if (expanded) {
                                                ThinDivider(modifier = Modifier.padding(horizontal = 12.dp))
                                                if (playlistTracks.isEmpty()) {
                                                    Text(
                                                        text = "Playlist đang trống",
                                                        color = KuroColors.TextTertiary,
                                                        fontSize = 12.sp,
                                                        fontFamily = KuroSans,
                                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                    )
                                                } else {
                                                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                                        playlistTracks.forEachIndexed { index, track ->
                                                            HoverRowLayout(
                                                                onClick = { onPlayTrack(track, playlistTracks) },
                                                                corner = 6.dp,
                                                                modifier = Modifier.height(46.dp),
                                                            ) {
                                                                Row(
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .padding(horizontal = 10.dp),
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                                ) {
                                                                    Text(
                                                                        text = "${index + 1}",
                                                                        color = KuroColors.TextTertiary,
                                                                        fontSize = 11.sp,
                                                                        fontFamily = KuroMono,
                                                                        modifier = Modifier.width(22.dp),
                                                                        textAlign = TextAlign.Center,
                                                                    )
                                                                    TrackCoverThumb(
                                                                        track = track,
                                                                        modifier = Modifier.size(32.dp),
                                                                        corner = 5.dp,
                                                                    )
                                                                    Column(modifier = Modifier.weight(1f)) {
                                                                        Text(
                                                                            text = track.title,
                                                                            color = KuroColors.TextPrimary,
                                                                            fontSize = 13.sp,
                                                                            fontFamily = KuroSans,
                                                                            fontWeight = FontWeight.Medium,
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
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(KuroColors.Surface)
            .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = KuroIcons.Search,
            contentDescription = null,
            tint = KuroColors.TextTertiary,
            modifier = Modifier.size(16.dp),
        )
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = "Tìm bài hát, ca sĩ, album...",
                    color = KuroColors.TextTertiary,
                    fontSize = 13.sp,
                    fontFamily = KuroSans,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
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
        if (value.isNotEmpty()) {
            HoverIconButton(
                icon = KuroIcons.Close,
                contentDescription = "Xóa tìm kiếm",
                onClick = { onValueChange("") },
                size = 24.dp,
                iconSize = 12.dp,
            )
        }
    }
}

@Composable
private fun LibraryTrackRow(
    index: Int,
    track: TrackModel,
    isActive: Boolean,
    isPlaying: Boolean,
    showAlbum: Boolean,
    showDate: Boolean,
    accentColor: Color,
    menuExpanded: Boolean,
    inQueue: Boolean,
    onPlay: () -> Unit,
    onMoreClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onAddToQueue: () -> Unit,
    onRemoveFromQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
) {
    HoverRowLayout(
        onClick = onPlay,
        corner = 6.dp,
        modifier = Modifier.height(56.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                if (isActive) {
                    Icon(
                        imageVector = if (isPlaying) KuroIcons.Volume else KuroIcons.Pause,
                        contentDescription = "Đang phát",
                        tint = accentColor,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Text(
                        text = "${index + 1}",
                        color = KuroColors.TextTertiary,
                        fontSize = 12.sp,
                        fontFamily = KuroMono,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            TrackCoverThumb(track = track, modifier = Modifier.size(40.dp), corner = 6.dp)

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = if (isActive) accentColor else KuroColors.TextPrimary,
                    fontSize = 14.sp,
                    fontFamily = KuroSans,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    color = KuroColors.TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = KuroSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (showAlbum) {
                Text(
                    text = track.album,
                    color = KuroColors.TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = KuroSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(0.55f),
                )
            }

            if (showDate) {
                Text(
                    text = formatDateAdded(track.dateAddedMs),
                    color = KuroColors.TextTertiary,
                    fontSize = 11.sp,
                    fontFamily = KuroMono,
                    maxLines = 1,
                    modifier = Modifier.width(96.dp),
                )
            }

            Text(
                text = formatDuration(track.durationMs),
                color = if (isActive) accentColor else KuroColors.TextSecondary,
                fontSize = 12.sp,
                fontFamily = KuroMono,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.width(52.dp),
            )

            Box(modifier = Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                HoverIconButton(
                    icon = KuroIcons.More,
                    contentDescription = "Tùy chọn khác",
                    onClick = onMoreClick,
                    size = 30.dp,
                    iconSize = 16.dp,
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = onDismissMenu,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Thêm vào hàng đợi",
                                color = KuroColors.TextPrimary,
                                fontSize = 13.sp,
                                fontFamily = KuroSans,
                            )
                        },
                        onClick = onAddToQueue,
                    )
                    if (inQueue) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Xóa khỏi hàng đợi",
                                    color = KuroColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontFamily = KuroSans,
                                )
                            },
                            onClick = onRemoveFromQueue,
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Thêm vào playlist...",
                                color = KuroColors.TextPrimary,
                                fontSize = 13.sp,
                                fontFamily = KuroSans,
                            )
                        },
                        onClick = onAddToPlaylist,
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupRow(
    title: String,
    subtitle: String,
    coverTrack: TrackModel?,
    accentColor: Color,
    onPlay: () -> Unit,
    roundCover: Boolean = false,
) {
    HoverRowLayout(
        onClick = onPlay,
        corner = 10.dp,
        modifier = Modifier.height(68.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (coverTrack != null) {
                TrackCoverThumb(
                    track = coverTrack,
                    modifier = Modifier.size(48.dp).clip(
                        if (roundCover) RoundedCornerShape(50) else RoundedCornerShape(8.dp),
                    ),
                    corner = if (roundCover) 24.dp else 8.dp,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = KuroColors.TextPrimary,
                    fontSize = 15.sp,
                    fontFamily = KuroSans,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = KuroColors.TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = KuroSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accentColor.copy(alpha = 0.16f))
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = KuroIcons.Play,
                    contentDescription = "Phát $title",
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
