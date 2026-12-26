package app.kuroaudio.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.FolderModel
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.components.LoadingPill
import app.kuroaudio.player.ui.components.PillButton
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroSans

/**
 * Native folder manager overlay (no manual path input). Folders come from the native picker
 * (`rfd` on Windows, SAF tree picker on Android) and are stored in SQLite.
 */
@Composable
fun FolderBrowserScreen(
    folders: List<FolderModel>,
    selectedFolderPath: String?,
    isScanning: Boolean,
    onPickFolder: () -> Unit,
    onSelectFolder: (String?) -> Unit,
    onRescanFolder: (String) -> Unit,
    onRescanAll: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onClose: () -> Unit,
    accentColor: Color = KuroColors.Accent,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val maxPanelHeight = maxHeight - 48.dp
        Column(
            modifier = Modifier
                .padding(horizontal = 18.dp, vertical = 24.dp)
                .widthIn(max = 660.dp)
                .fillMaxWidth()
                .heightIn(max = maxPanelHeight)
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
                Icon(
                    imageVector = KuroIcons.Folder,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Thư mục thư viện",
                    color = KuroColors.TextPrimary,
                    fontSize = 19.sp,
                    fontFamily = KuroSans,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (isScanning) {
                    LoadingPill(text = "Đang quét...")
                }
                HoverIconButton(
                    icon = KuroIcons.Close,
                    contentDescription = "Đóng",
                    onClick = onClose,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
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
                    text = "Quét lại tất cả",
                    icon = KuroIcons.Refresh,
                    enabled = !isScanning && folders.isNotEmpty(),
                    onClick = onRescanAll,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (selectedFolderPath != null) {
                    PillButton(
                        text = "Bỏ lọc",
                        onClick = {
                            onSelectFolder(null)
                            onClose()
                        },
                    )
                }
            }

            Text(
                text = "Ứng dụng tự quét lại thư viện khi mở. Nhấn vào một thư mục để chỉ xem nhạc trong thư mục đó.",
                color = KuroColors.TextTertiary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontFamily = KuroSans,
            )

            if (folders.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = KuroIcons.Folder,
                        contentDescription = null,
                        tint = KuroColors.TextTertiary,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "Chưa có thư mục nào trong thư viện",
                        color = KuroColors.TextSecondary,
                        fontSize = 14.sp,
                        fontFamily = KuroSans,
                    )
                    PillButton(
                        text = "Chọn thư mục nhạc",
                        icon = KuroIcons.Folder,
                        selected = true,
                        accent = accentColor,
                        enabled = !isScanning,
                        onClick = onPickFolder,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    folders.forEach { folder ->
                        val isSelected = folder.path == selectedFolderPath
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) accentColor.copy(alpha = 0.14f) else KuroColors.SurfaceElevated)
                                .clickable {
                                    onSelectFolder(if (isSelected) null else folder.path)
                                    onClose()
                                }
                                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = KuroIcons.Folder,
                                contentDescription = null,
                                tint = if (isSelected) accentColor else KuroColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.path,
                                    color = if (isSelected) accentColor else KuroColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontFamily = KuroSans,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${folder.trackCount} bài hát",
                                    color = KuroColors.TextTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = KuroSans,
                                )
                            }
                            HoverIconButton(
                                icon = KuroIcons.Refresh,
                                contentDescription = "Quét lại thư mục",
                                enabled = !isScanning,
                                onClick = { onRescanFolder(folder.path) },
                                size = 34.dp,
                                iconSize = 17.dp,
                            )
                            HoverIconButton(
                                icon = KuroIcons.Delete,
                                contentDescription = "Xóa thư mục khỏi thư viện",
                                onClick = { onRemoveFolder(folder.path) },
                                size = 34.dp,
                                iconSize = 17.dp,
                                tint = KuroColors.TextSecondary,
                                hoverTint = KuroColors.Danger,
                            )
                        }
                    }
                }
            }
        }
    }
}
