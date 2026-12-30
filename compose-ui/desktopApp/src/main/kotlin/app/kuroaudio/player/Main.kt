package app.kuroaudio.player

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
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
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import javax.imageio.ImageIO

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
                if (KuroEngine.getSetting("ui_defaults_v3", "false") != "true") {
                    KuroEngine.setSetting("start_fullscreen", "false")
                    KuroEngine.setSetting("custom_window_controls", "true")
                    KuroEngine.setSetting("ui_defaults_v3", "true")
                }
                val customTitleBar = isWindowsPlatform &&
                    KuroEngine.getSetting("custom_window_controls", "true") == "true"
                val fullscreen = KuroEngine.getSetting("start_fullscreen", "false") == "true"
                Pair(customTitleBar, fullscreen)
            }.getOrDefault(Pair(false, false))
        }
        val launchCustomTitleBar = launchPrefs.first
        val launchFullscreen = launchPrefs.second

        val windowState = rememberWindowState(
            placement = if (launchFullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating,
            size = DpSize(1280.dp, 760.dp),
        )

        var previousPlacement by remember { mutableStateOf(WindowPlacement.Floating) }

        Window(
            onCloseRequest = ::exitApplication,
            title = "KuroAudio",
            undecorated = launchCustomTitleBar,
            state = windowState,
            onPreviewKeyEvent = { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else when (event.key) {
                    Key.F11 -> {
                        KuroWindowBridge.setFullscreen?.invoke(windowState.placement != WindowPlacement.Fullscreen)
                        true
                    }
                    Key.Escape -> {
                        if (windowState.placement == WindowPlacement.Fullscreen) {
                            KuroWindowBridge.setFullscreen?.invoke(false)
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            },
        ) {
            DisposableEffect(window) {
                runCatching {
                    val iconStream = Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")
                    if (iconStream != null) {
                        iconStream.use { window.iconImage = ImageIO.read(it) }
                    }
                }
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
            var dragStartMouse: Point? = null
            var dragStartWin: Point? = null
            var lastDragAtNs = 0L
            KuroWindowBridge.dragBy = { _, _ ->
                runCatching {
                    if (windowState.placement == WindowPlacement.Floating) {
                        val now = System.nanoTime()
                        val curMouse = MouseInfo.getPointerInfo()?.location
                        if (curMouse != null) {
                            if (dragStartMouse == null || dragStartWin == null || (now - lastDragAtNs) > 150_000_000L) {
                                dragStartMouse = curMouse
                                dragStartWin = window.location
                            }
                            lastDragAtNs = now
                            val startM = dragStartMouse!!
                            val startW = dragStartWin!!
                            val rawX = startW.x + (curMouse.x - startM.x)
                            val rawY = startW.y + (curMouse.y - startM.y)
                            val screens = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
                            val unionBounds = screens.fold(Rectangle()) { acc, dev ->
                                val b = dev.defaultConfiguration.bounds
                                if (acc.isEmpty) Rectangle(b) else acc.union(b)
                            }
                            val (clampedX, clampedY) = if (!unionBounds.isEmpty) {
                                val minX = unionBounds.x - window.width + 120
                                val maxX = unionBounds.x + unionBounds.width - 120
                                val minY = unionBounds.y
                                val maxY = unionBounds.y + unionBounds.height - 40
                                rawX.coerceIn(minX, maxX.coerceAtLeast(minX)) to
                                    rawY.coerceIn(minY, maxY.coerceAtLeast(minY))
                            } else {
                                rawX to rawY
                            }
                            window.setLocation(clampedX, clampedY)
                        }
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
