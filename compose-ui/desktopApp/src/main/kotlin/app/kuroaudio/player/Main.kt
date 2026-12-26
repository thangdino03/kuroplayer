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
import java.awt.Point

fun main() = application {
    val dbPath = remember { defaultLibraryDbPath() }

    // Read launch-time preferences once, before the window is created. Undecorated windows
    // must be decided before the AWT frame becomes displayable.
    val launchPrefs = remember {
        runCatching {
            KuroEngine.initLibrary(dbPath)
            val customTitleBar = isWindowsPlatform &&
                KuroEngine.getSetting("custom_window_controls", "true") != "false"
            val fullscreen = KuroEngine.getSetting("start_fullscreen", "false") == "true"
            Pair(customTitleBar, fullscreen)
        }.getOrDefault(Pair(isWindowsPlatform, false))
    }
    val launchCustomTitleBar = launchPrefs.first
    val launchFullscreen = launchPrefs.second

    val windowState = rememberWindowState(
        placement = if (launchFullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating,
        size = DpSize(1180.dp, 760.dp),
    )
    var previousPlacement by remember { mutableStateOf(WindowPlacement.Floating) }

    Window(
        onCloseRequest = ::exitApplication,
        title = "KuroAudio",
        undecorated = launchCustomTitleBar,
        state = windowState,
    ) {
        DisposableEffect(window) {
            KuroWindowBridge.minimize = {
                runCatching { windowState.isMinimized = true }
            }
            KuroWindowBridge.toggleMaximize = {
                runCatching {
                    windowState.placement = when (windowState.placement) {
                        WindowPlacement.Fullscreen -> WindowPlacement.Fullscreen
                        WindowPlacement.Maximized -> WindowPlacement.Floating
                        WindowPlacement.Floating -> WindowPlacement.Maximized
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
