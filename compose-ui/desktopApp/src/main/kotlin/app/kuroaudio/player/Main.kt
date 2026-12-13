package app.kuroaudio.player

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.kuroaudio.player.ui.KuroApp

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "KuroAudio",
        state = rememberWindowState(width = 960.dp, height = 640.dp),
    ) {
        KuroApp()
    }
}
