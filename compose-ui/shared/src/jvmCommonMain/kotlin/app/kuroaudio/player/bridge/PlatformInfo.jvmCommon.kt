package app.kuroaudio.player.bridge

import java.util.Locale

actual fun systemLanguageCode(): String {
    val lang = runCatching { Locale.getDefault().language }.getOrDefault("en").lowercase()
    return if (lang.length >= 2) lang else "en"
}
