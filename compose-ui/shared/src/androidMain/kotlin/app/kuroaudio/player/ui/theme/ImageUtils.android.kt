package app.kuroaudio.player.ui.theme

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

actual fun decodeCoverImageBitmap(bytes: ByteArray): ImageBitmap? = runCatching {
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}.getOrNull()

actual fun extractAccentColor(bytes: ByteArray): Color? = runCatching {
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
    val w = bmp.width
    val h = bmp.height
    if (w <= 0 || h <= 0) return@runCatching null

    val stepX = (w / 16).coerceAtLeast(1)
    val stepY = (h / 16).coerceAtLeast(1)
    var bestColor: Color? = null
    var bestScore = -1f

    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val argb = bmp.getPixel(x, y)
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            val sat = if (maxC > 0f) (maxC - minC) / maxC else 0f
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            val score = sat * (1f - kotlin.math.abs(lum - 0.55f)) * (if (lum > 0.25f) 1f else 0.2f)
            if (score > bestScore) {
                bestScore = score
                bestColor = Color(r, g, b, 1f)
            }
            x += stepX
        }
        y += stepY
    }
    bmp.recycle()
    bestColor
}.getOrNull()

actual fun extractCoverGradient(bytes: ByteArray): List<Color> = runCatching {
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching emptyList()
    val w = bmp.width
    val h = bmp.height
    if (w <= 0 || h <= 0) {
        bmp.recycle()
        return@runCatching emptyList()
    }
    // Sample a 40x40 thumbnail grid once (no realtime blur).
    val grid = 40
    val sums = Array(3) { FloatArray(3) }
    val counts = IntArray(3)
    for (gy in 0 until grid) {
        val y = (gy * (h - 1) / (grid - 1)).coerceIn(0, h - 1)
        for (gx in 0 until grid) {
            val x = (gx * (w - 1) / (grid - 1)).coerceIn(0, w - 1)
            val argb = bmp.getPixel(x, y)
            val bucket = when {
                gy < grid / 3 -> 0
                gy < grid * 2 / 3 -> 1
                else -> 2
            }
            sums[bucket][0] += ((argb shr 16) and 0xFF) / 255f
            sums[bucket][1] += ((argb shr 8) and 0xFF) / 255f
            sums[bucket][2] += (argb and 0xFF) / 255f
            counts[bucket]++
        }
    }
    bmp.recycle()
    (0..2).map { i ->
        val n = counts[i].coerceAtLeast(1).toFloat()
        Color(
            red = (sums[i][0] / n).coerceIn(0f, 1f),
            green = (sums[i][1] / n).coerceIn(0f, 1f),
            blue = (sums[i][2] / n).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }
}.getOrDefault(emptyList())
