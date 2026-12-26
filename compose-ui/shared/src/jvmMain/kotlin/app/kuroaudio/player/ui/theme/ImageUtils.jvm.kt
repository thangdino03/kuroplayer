package app.kuroaudio.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image

actual fun decodeCoverImageBitmap(bytes: ByteArray): ImageBitmap? = runCatching {
    Image.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()

actual fun extractAccentColor(bytes: ByteArray): Color? = runCatching {
    val image = Image.makeFromEncoded(bytes)
    val bitmap = Bitmap.makeFromImage(image)
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return@runCatching null

    val stepX = (w / 16).coerceAtLeast(1)
    val stepY = (h / 16).coerceAtLeast(1)
    var bestColor: Color? = null
    var bestScore = -1f

    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val argb = bitmap.getColor(x, y)
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            val sat = if (maxC > 0f) (maxC - minC) / maxC else 0f
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            // Prefer vibrant, readable accents on #0E0E10 dark surface
            val score = sat * (1f - kotlin.math.abs(lum - 0.55f))
            if (lum > 0.25f && score > bestScore) {
                bestScore = score
                bestColor = Color(r, g, b, 1f)
            }
            x += stepX
        }
        y += stepY
    }
    bestColor
}.getOrNull()
