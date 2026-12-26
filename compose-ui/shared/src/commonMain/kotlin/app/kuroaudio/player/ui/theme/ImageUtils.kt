package app.kuroaudio.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap

expect fun decodeCoverImageBitmap(bytes: ByteArray): ImageBitmap?
expect fun extractAccentColor(bytes: ByteArray): Color?
