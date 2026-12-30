package app.kuroaudio.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.EqStateModel
import app.kuroaudio.player.bridge.FolderModel
import app.kuroaudio.player.bridge.OutputDeviceModel
import app.kuroaudio.player.bridge.OutputSettingsModel
import app.kuroaudio.player.ui.components.HoverIconButton
import app.kuroaudio.player.ui.components.KuroSwitch
import app.kuroaudio.player.ui.components.LoadingPill
import app.kuroaudio.player.ui.components.PillButton
import app.kuroaudio.player.ui.components.PillDot
import app.kuroaudio.player.ui.components.SectionCard
import app.kuroaudio.player.ui.components.SectionLabel
import app.kuroaudio.player.ui.components.SegmentedControl
import app.kuroaudio.player.ui.components.SettingRow
import app.kuroaudio.player.ui.components.ThinDivider
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroMono
import app.kuroaudio.player.ui.theme.KuroSans
import app.kuroaudio.player.ui.theme.isWindowsPlatform

private val LANGUAGES: List<Pair<String, String>> = listOf(
    "vi" to "Tiếng Việt",
    "en" to "English",
    "ja" to "日本語",
    "ko" to "한국어",
    "zh" to "中文",
    "fr" to "Français",
    "de" to "Deutsch",
    "es" to "Español",
    "pt" to "Português",
    "ru" to "Русский",
    "id" to "Bahasa Indonesia",
    "th" to "ไทย",
)

private val BUFFER_PRESETS = listOf("Low", "Medium", "High")

@Composable
fun SettingsScreen(
    outputDevices: List<OutputDeviceModel>,
    outputSettings: OutputSettingsModel,
    folders: List<FolderModel>,
    isScanning: Boolean,
    eqState: EqStateModel,
    lyricsTargetLang: String,
    autoFetchLyrics: Boolean,
    showLyricsOffsetControls: Boolean,
    keepScreenOnLyrics: Boolean,
    vuMeterEnabled: Boolean,
    blurredBackground: Boolean,
    startFullscreen: Boolean,
    preferredCustomWindowControls: Boolean,
    customWindowControls: Boolean,
    accentColor: Color,
    onSelectDevice: (String) -> Unit,
    onSetExclusive: (Boolean) -> Unit,
    onSetDsdMode: (String) -> Unit,
    onSetLockVolume100: (Boolean) -> Unit,
    onSetBufferPreset: (String) -> Unit,
    onRefreshDevices: () -> Unit,
    onPickFolder: () -> Unit,
    onRescanAll: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onSetTargetLang: (String) -> Unit,
    onSetAutoFetchLyrics: (Boolean) -> Unit,
    onSetShowLyricsOffsetControls: (Boolean) -> Unit,
    onSetKeepScreenOnLyrics: (Boolean) -> Unit,
    onClearLyricsCache: () -> Unit,
    onOpenEq: () -> Unit,
    onSetEqEnabled: (Boolean) -> Unit,
    onSetEqPreset: (String) -> Unit,
    onSetVuMeter: (Boolean) -> Unit,
    onSetBlurredBackground: (Boolean) -> Unit,
    onSetStartFullscreen: (Boolean) -> Unit,
    onSetCustomWindowControls: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KuroColors.Background),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 20.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HoverIconButton(
                icon = KuroIcons.Back,
                contentDescription = "Quay lại",
                onClick = onClose,
                tint = KuroColors.TextPrimary,
            )
            Text(
                text = "Cài đặt",
                color = KuroColors.TextPrimary,
                fontSize = 24.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
            )
        }
        ThinDivider()

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // ================= AUDIO OUTPUT =================
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(text = "Đầu ra âm thanh")
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Thiết bị đầu ra",
                                color = KuroColors.TextSecondary,
                                fontSize = 12.sp,
                                fontFamily = KuroSans,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            PillButton(
                                text = "Làm mới",
                                icon = KuroIcons.Refresh,
                                onClick = onRefreshDevices,
                            )
                        }
                        DeviceRow(
                            name = "Mặc định hệ thống",
                            subtitle = "Tự động chọn thiết bị phát mặc định của Windows",
                            selected = outputSettings.deviceId.isEmpty(),
                            accentColor = accentColor,
                            onClick = { onSelectDevice("") },
                        )
                        outputDevices.forEach { device ->
                            val label = device.name.ifBlank { "Thiết bị âm thanh" }
                            val tags = buildList {
                                if (device.isDefault) add("Mặc định")
                                if (device.isUsbDac) add("USB DAC")
                                if (device.isExclusiveCapable) add("Exclusive")
                            }
                            DeviceRow(
                                name = label,
                                subtitle = if (tags.isEmpty()) "WASAPI" else "WASAPI • ${tags.joinToString(" • ")}",
                                selected = outputSettings.deviceId == device.id,
                                accentColor = accentColor,
                                onClick = { onSelectDevice(device.id) },
                            )
                        }
                        if (outputDevices.isEmpty()) {
                            Text(
                                text = "Chưa phát hiện thiết bị nào. Nhấn \"Làm mới\" để quét lại.",
                                color = KuroColors.TextTertiary,
                                fontSize = 12.sp,
                                fontFamily = KuroSans,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                        ThinDivider(modifier = Modifier.padding(vertical = 8.dp))

                        SettingRow(
                            title = "Chế độ độc quyền (Exclusive)",
                            subtitle = "WASAPI Exclusive gửi nguyên bit tới DAC, bỏ qua mixer của Windows. " +
                                "Tự động tắt nếu driver không hỗ trợ và quay về Shared. Đồng bộ với nút Shared/Exclusive ở màn hình phát.",
                        ) {
                            KuroSwitch(
                                checked = outputSettings.exclusive,
                                onCheckedChange = onSetExclusive,
                                accent = accentColor,
                            )
                        }

                        SettingRow(
                            title = "Chế độ DSD",
                            subtitle = "DSD-to-PCM chuyển DSD sang PCM 32-bit cho mọi thiết bị. " +
                                "DoP (v1.1) gửi DSD qua khung PCM khi dùng Exclusive/Direct USB và DAC hỗ trợ.",
                        ) {
                            SegmentedControl(
                                options = listOf("DSD-to-PCM", "DoP"),
                                selectedIndex = if (outputSettings.dsdMode.equals("DoP", ignoreCase = true)) 1 else 0,
                                onSelect = { onSetDsdMode(if (it == 1) "DoP" else "PCM") },
                                accent = accentColor,
                            )
                        }

                        SettingRow(
                            title = "Khóa âm lượng số 100%",
                            subtitle = "Giữ âm lượng kỹ thuật số ở mức tối đa để tránh suy giảm bit khi phát Bit-Perfect.",
                        ) {
                            KuroSwitch(
                                checked = outputSettings.lockVolume100,
                                onCheckedChange = onSetLockVolume100,
                                accent = accentColor,
                            )
                        }

                        SettingRow(
                            title = "Cỡ buffer",
                            subtitle = "Low ít trễ, High ổn định hơn khi máy tải nặng.",
                        ) {
                            SegmentedControl(
                                options = BUFFER_PRESETS,
                                selectedIndex = BUFFER_PRESETS.indexOf(outputSettings.bufferPreset)
                                    .coerceAtLeast(0),
                                onSelect = { onSetBufferPreset(BUFFER_PRESETS[it]) },
                                accent = accentColor,
                            )
                        }
                    }
                }

                // ================= LIBRARY =================
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(text = "Thư viện")
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            if (isScanning) {
                                Spacer(modifier = Modifier.width(2.dp))
                                LoadingPill(text = "Đang quét...")
                            }
                        }
                        if (folders.isEmpty()) {
                            Text(
                                text = "Chưa có thư mục nào. Thư viện sẽ tự quét lại mỗi lần mở ứng dụng.",
                                color = KuroColors.TextTertiary,
                                fontSize = 12.sp,
                                fontFamily = KuroSans,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        } else {
                            folders.forEachIndexed { index, folder ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = KuroIcons.Folder,
                                        contentDescription = null,
                                        tint = KuroColors.TextSecondary,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = folder.path,
                                            color = KuroColors.TextPrimary,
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
                                        icon = KuroIcons.Delete,
                                        contentDescription = "Xóa thư mục",
                                        onClick = { onRemoveFolder(folder.path) },
                                        size = 34.dp,
                                        iconSize = 16.dp,
                                        hoverTint = KuroColors.Danger,
                                    )
                                }
                                if (index != folders.lastIndex) {
                                    ThinDivider()
                                }
                            }
                        }
                    }
                }

                // ================= LYRICS =================
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(text = "Lời & dịch")
                    SectionCard {
                        var langExpanded by remember { mutableStateOf(false) }
                        SettingRow(
                            title = "Ngôn ngữ đích",
                            subtitle = "Mặc định theo ngôn ngữ hệ thống. Nếu bài hát đã cùng ngôn ngữ này, ứng dụng sẽ không dịch lặp.",
                        ) {
                            Box {
                                PillButton(
                                    text = LANGUAGES.firstOrNull { it.first == lyricsTargetLang }?.second ?: lyricsTargetLang,
                                    icon = KuroIcons.ChevronDown,
                                    selected = true,
                                    accent = accentColor,
                                    onClick = { langExpanded = !langExpanded },
                                )
                                androidx.compose.material3.DropdownMenu(
                                    expanded = langExpanded,
                                    onDismissRequest = { langExpanded = false },
                                ) {
                                    LANGUAGES.forEach { (code, label) ->
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (code == lyricsTargetLang) "$label  ✓" else label,
                                                    color = KuroColors.TextPrimary,
                                                    fontSize = 13.sp,
                                                    fontFamily = KuroSans,
                                                )
                                            },
                                            onClick = {
                                                langExpanded = false
                                                onSetTargetLang(code)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        SettingRow(
                            title = "Tự tải lời nền",
                            subtitle = "Tự động tìm lời (nhúng, file .lrc cạnh bài hát, LRCLIB, NetEase, QQ) khi phát bài mới.",
                        ) {
                            KuroSwitch(
                                checked = autoFetchLyrics,
                                onCheckedChange = onSetAutoFetchLyrics,
                                accent = accentColor,
                            )
                        }
                        SettingRow(
                            title = "Hiện nút chỉnh lệch lời",
                            subtitle = "Hiển thị cụm -0.1s | 0.0s | +0.1s trên thanh công cụ màn Lời.",
                        ) {
                            KuroSwitch(
                                checked = showLyricsOffsetControls,
                                onCheckedChange = onSetShowLyricsOffsetControls,
                                accent = accentColor,
                            )
                        }
                        SettingRow(
                            title = "Giữ màn hình bật khi xem lời",
                            subtitle = "Không tắt màn hình khi đang mở tab Lời bài hát trên Now Playing.",
                        ) {
                            KuroSwitch(
                                checked = keepScreenOnLyrics,
                                onCheckedChange = onSetKeepScreenOnLyrics,
                                accent = accentColor,
                            )
                        }
                        SettingRow(
                            title = "Xóa cache lời",
                            subtitle = "Xóa lời đã lưu tạm và tải lại lời cho bài đang phát.",
                        ) {
                            PillButton(
                                text = "Xóa cache",
                                icon = KuroIcons.Delete,
                                onClick = onClearLyricsCache,
                            )
                        }
                    }
                }

                // ================= EQ =================
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(text = "EQ & âm thanh nâng cao")
                    SectionCard {
                        SettingRow(
                            title = "Bộ chỉnh âm (EQ) 10 dải",
                            subtitle = if (eqState.enabled) {
                                "Đang bật • Preset: ${eqState.preset}. Khi bật EQ, Bit-Perfect tối đa ở mức LOW."
                            } else {
                                "Đang tắt • Pipeline f32 bypass hoàn toàn, không tốn CPU."
                            },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PillButton(
                                    text = "Mở EQ",
                                    icon = KuroIcons.Eq,
                                    accent = accentColor,
                                    onClick = onOpenEq,
                                )
                                KuroSwitch(
                                    checked = eqState.enabled,
                                    onCheckedChange = onSetEqEnabled,
                                    accent = accentColor,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Preset",
                                color = KuroColors.TextSecondary,
                                fontSize = 12.sp,
                                fontFamily = KuroSans,
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                eqState.presets.forEach { preset ->
                                    PillButton(
                                        text = preset,
                                        selected = eqState.preset == preset,
                                        accent = accentColor,
                                        onClick = { onSetEqPreset(preset) },
                                    )
                                }
                            }
                        }
                    }
                }

                // ================= APPEARANCE =================
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(text = "Giao diện")
                    SectionCard {
                        SettingRow(
                            title = "Bật VU Meter",
                            subtitle = "Mặc định bật. LED VU đồng bộ VSync, tự tắt animation khi ẩn.",
                        ) {
                            KuroSwitch(
                                checked = vuMeterEnabled,
                                onCheckedChange = onSetVuMeter,
                                accent = accentColor,
                            )
                        }
                        SettingRow(
                            title = "Nền mờ ảnh bìa",
                            subtitle = "Tạo gradient tĩnh từ ảnh bìa thu nhỏ 40×40 px — không dùng blur shader thời gian thực.",
                        ) {
                            KuroSwitch(
                                checked = blurredBackground,
                                onCheckedChange = onSetBlurredBackground,
                                accent = accentColor,
                            )
                        }
                        SettingRow(
                            title = "Khởi động toàn màn hình",
                            subtitle = if (isWindowsPlatform) {
                                "Mở ứng dụng ở chế độ toàn màn hình (F11 để bật/tắt)."
                            } else {
                                "Mở ứng dụng ở chế độ immersive toàn màn hình."
                            },
                        ) {
                            KuroSwitch(
                                checked = startFullscreen,
                                onCheckedChange = onSetStartFullscreen,
                                accent = accentColor,
                            )
                        }
                        if (isWindowsPlatform) {
                            SettingRow(
                                title = "Thanh tiêu đề tự vẽ",
                                subtitle = if (preferredCustomWindowControls != customWindowControls) {
                                    "Đã lưu thay đổi. Khởi động lại ứng dụng để áp dụng thanh tiêu đề mới."
                                } else {
                                    "Dùng thanh tiêu đề tối tự vẽ với nút Thu nhỏ / Toàn màn hình / Thoát. Tắt để dùng thanh tiêu đề mặc định của Windows."
                                },
                            ) {
                                KuroSwitch(
                                    checked = preferredCustomWindowControls,
                                    onCheckedChange = onSetCustomWindowControls,
                                    accent = accentColor,
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "KuroAudio • Bit-Perfect khi Exclusive + không EQ + âm lượng 100%",
                    color = KuroColors.TextTertiary,
                    fontSize = 11.sp,
                    fontFamily = KuroSans,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun DeviceRow(
    name: String,
    subtitle: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accentColor.copy(alpha = 0.14f) else KuroColors.SurfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PillDot(
            color = if (selected) accentColor else KuroColors.TextTertiary.copy(alpha = 0.5f),
            size = 8.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                color = if (selected) accentColor else KuroColors.TextPrimary,
                fontSize = 13.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = KuroColors.TextTertiary,
                fontSize = 11.sp,
                fontFamily = if (selected) KuroMono else KuroSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
