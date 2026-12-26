package app.kuroaudio.player

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.bridge.defaultLibraryDbPath
import app.kuroaudio.player.ui.KuroApp
import app.kuroaudio.player.ui.theme.KuroWindowBridge
import app.kuroaudio.player.ui.theme.isWindowsPlatform
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

fun main() {
    val dbPath = defaultLibraryDbPath()
    val crashLogFile = File(File(dbPath).parentFile ?: File("."), "kuroaudio_crash.log")
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        runCatching {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            crashLogFile.parentFile?.mkdirs()
            crashLogFile.appendText("[CRASH] Thread=${thread.name}\n$sw\n")
        }
    }

    application {
        // Read launch-time preferences once, before the window is created. Undecorated windows
        // must be decided before the AWT frame becomes displayable.
        val launchPrefs = remember {
            runCatching {
                KuroEngine.initLibrary(dbPath)
                if (KuroEngine.getSetting("ui_defaults_v2", "false") != "true") {
                    KuroEngine.setSetting("start_fullscreen", "false")
                    KuroEngine.setSetting("custom_window_controls", "false")
                    KuroEngine.setSetting("ui_defaults_v2", "true")
                }
                val customTitleBar = isWindowsPlatform &&
                    KuroEngine.getSetting("custom_window_controls", "false") == "true"
                val fullscreen = KuroEngine.getSetting("start_fullscreen", "false") == "true"
                Pair(customTitleBar, fullscreen)
            }.getOrDefault(Pair(false, false))
        }
        val launchCustomTitleBar = launchPrefs.first
        val launchFullscreen = launchPrefs.second

        val windowState = rememberWindowState(
            placement = if (launchFullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating,
            // Kế khước kích thước lưu từ trạng thái trước khi thoát fullscreen,
            // hoặc kích thước mặc định 1280×760 căn giữa màn hình khi khởi động thường.
            // savedNormalSize và savedNormalPosition được lưu qua rememberWindowState
            // khi chuyển giữa Floating <-> Fullscreen thông qua LaunchedEffect đồng bộ.
            size = remember { mutableStateOf(DpSize(1280.dp, 760.dp)) },
        )

        // Đồng bộ windowState.placement với viewModel.isFullscreen
        // mỗi khi viewModel thay đổi, buộc windowState.placement cập nhật ngay lập tức.
        // Cách này đảm bảo UI và viewModel luôn cùng bước, tránh việc bấm nút "Toàn màn hình"
        // nhưng cửa sổ vẫn kẹt Fullscreen và mất thanh tiêu đề _ □ ×.
        LaunchedEffect(viewModel.isFullscreen) {
            when (viewModel.isFullscreen) {
                true -> windowState.placement = WindowPlacement.Fullscreen
                false -> {
                    // Khôi phục về Floating và đưa về kích thước/position lưu trước đó
                    // savedNormalSize/SavedNormalPosition sẽ được keep bởi rememberWindowState
                    // nếu config không có save/restore thì dùng mặc định 1280×760 căn giữa.
                    windowState.placement = WindowPlacement.Floating
                    // Đưa window về trung tâm màn hình với kích thước mặc định
                    window.setSize(1280.toInt(), 760.toInt())
                    window.setLocation(
                        (GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.width - 1280) / 2,
                        (GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.height - 760) / 2
                    )
                }
            }
        }

        var previousPlacement by remember { mutableStateOf(WindowPlacement.Floating) }

        Window(
            onCloseRequest = ::exitApplication,
            title = "KuroAudio",
            undecorated = launchCustomTitleBar,
            state = windowState,
            modifier = Modifier.onKeyEvent {
                if (it.key == Key.F11 && it.eventType == KeyEventType.KeyDown) {
                    // F11: bật/tắt toàn màn hình
                    KuroWindowBridge.setFullscreen(windowState.placement != WindowPlacement.Fullscreen)
                } else if (it.key == Key.Escape && it.eventType == KeyEventType.KeyDown) {
                    // Esc: thoát toàn màn hình nếu đang ở Fullscreen
                    if (windowState.placement == WindowPlacement.Fullscreen) {
                        KuroWindowBridge.setFullscreen(false)
                    }
                }
            },
        ) {
            DisposableEffect(window) {
                window.minimumSize = Dimension(960, 640)
                val maxBounds = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
                if (window.width < 960 || window.height < 640) {
                    window.setSize(window.width.coerceAtLeast(960), window.height.coerceAtLeast(640))
                }
                if (!maxBounds.contains(window.location)) {
                    window.setLocation(
                        maxBounds.x + ((maxBounds.width - window.width) / 2).coerceAtLeast(0),
                        maxBounds.y + ((maxBounds.height - window.height) / 2).coerceAtLeast(0),
                    )
                }
            KuroWindowBridge.minimize = {
                runCatching { windowState.isMinimized = true }
            }
            KuroWindowBridge.toggleMaximize = {
                runCatching {
                    // Chỉ cho phép chuyển đổi Floating <-> Maximized khi không ở Fullscreen.
                    // Nếu đang Fullscreen, bấm lại sẽ thoát Fullscreen (sẽ do setFullscreen xử lý).
                    if (windowState.placement != WindowPlacement.Fullscreen) {
                        windowState.placement = when (windowState.placement) {
                            WindowPlacement.Fullscreen -> WindowPlacement.Fullscreen
                            WindowPlacement.Maximized -> WindowPlacement.Floating
                            WindowPlacement.Floating -> WindowPlacement.Maximized
                            else -> WindowPlacement.Maximized
                        }
                    }
                }
            }
            KuroWindowBridge.close = { exitApplication() }
            KuroWindowBridge.dragBy = { dx, dy ->
                runCatching {
                    if (windowState.placement == WindowPlacement.Floating) {
                        val loc = window.location
                        window.location = Point(loc.x + dx.toInt(), loc.y + dy.toInt())
                    }
                }
            }
            KuroWindowBridge.setFullscreen = { fullscreen ->
                runCatching {
                    if (fullscreen) {
                        if (windowState.placement != WindowPlacement.Fullscreen) {
                            previousPlacement = windowState.placement
                            windowState.placement = WindowPlacement.Fullscreen
                        }
                    } else if (windowState.placement == WindowPlacement.Fullscreen) {
                        windowState.placement = if (previousPlacement == WindowPlacement.Fullscreen) {
                            WindowPlacement.Floating
                        } else {
                            previousPlacement
                        }
                    }
                }
            }
            onDispose {
                KuroWindowBridge.minimize = null
                KuroWindowBridge.toggleMaximize = null
                KuroWindowBridge.close = null
                KuroWindowBridge.dragBy = null
                KuroWindowBridge.setFullscreen = null
            }
        }
        KuroApp(dbPath = dbPath)
    }
    }
}
