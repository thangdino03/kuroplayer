package app.kuroaudio.player.ui.theme

actual val isWindowsPlatform: Boolean =
    (System.getProperty("os.name") ?: "").lowercase().contains("win")

actual val isDesktopPlatform: Boolean = true
