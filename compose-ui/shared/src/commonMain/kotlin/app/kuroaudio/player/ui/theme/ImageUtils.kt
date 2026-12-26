package app.kuroaudio.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap

expect fun decodeCoverImageBitmap(bytes: ByteArray): ImageBitmap?

/** Picks a vibrant, readable accent color from cover art. */
expect fun extractAccentColor(bytes: ByteArray): Color?

/**
 * Extracts a static 3-stop gradient palette from a tiny (32–64px sampled) cover thumbnail.
 * The UI blurs it once via a static gradient overlay on top of #0E0E10 — no realtime shader.
 */
expect fun extractCoverGradient(bytes: ByteArray): List<Color>
