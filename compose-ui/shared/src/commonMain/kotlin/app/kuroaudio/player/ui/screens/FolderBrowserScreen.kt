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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.FolderModel
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.ui.theme.KuroColors

@Composable
fun FolderBrowserScreen(
    folders: List<FolderModel>,
    tracks: List<TrackModel>,
    selectedFolderPath: String?,
    activeTrackPath: String?,
    isScanning: Boolean,
    onSelectFolder: (String?) -> Unit,
    onScanFolder: (String) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onPlayTrack: (TrackModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    var folderInput by remember { mutableStateOf("") }

    Column(modifier = modifier.fillMaxSize()) {
        // Add / Scan Folder Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(KuroColors.Background)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(KuroColors.SurfaceElevated, RoundedCornerShape(6.dp))
                    .border(1.dp, KuroColors.Border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                if (folderInput.isEmpty()) {
                    Text(
                        text = "Nhập đường dẫn thư mục nhạc (vd: D:\\Music)...",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                BasicTextField(
                    value = folderInput,
                    onValueChange = { folderInput = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = KuroColors.TextPrimary,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    cursorBrush = SolidColor(KuroColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = KuroColors.SurfaceElevated,
                border = BorderStroke(1.dp, KuroColors.Accent),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.clickable(enabled = !isScanning) {
                    if (folderInput.isNotBlank()) {
                        onScanFolder(folderInput)
                        folderInput = ""
                    }
                },
            ) {
                Text(
                    text = if (isScanning) "ĐANG QUÉT..." else "QUÉT THƯ MỤC",
                    color = KuroColors.Accent,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }

        HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)

        if (selectedFolderPath != null) {
            val folderTracks = tracks.filter { it.path.startsWith(selectedFolderPath, ignoreCase = true) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = KuroColors.SurfaceElevated,
                    border = BorderStroke(1.dp, KuroColors.Border),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.clickable { onSelectFolder(null) },
                ) {
                    Text(
                        text = "< QUAY LẠI",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                Text(
                    text = selectedFolderPath,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(folderTracks, key = { it.path }) { track ->
                    TrackRowCard(
                        track = track,
                        isPlaying = track.path == activeTrackPath,
                        onClick = { onPlayTrack(track) },
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(folders, key = { it.path }) { folder ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { onSelectFolder(folder.path) },
                        shape = RoundedCornerShape(6.dp),
                        color = KuroColors.Surface,
                        border = BorderStroke(1.dp, KuroColors.Border),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.path,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${folder.trackCount} bài hát",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = KuroColors.SurfaceElevated,
                                border = BorderStroke(1.dp, KuroColors.Border),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                                modifier = Modifier.clickable { onRemoveFolder(folder.path) },
                            ) {
                                Text(
                                    text = "XÓA",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
