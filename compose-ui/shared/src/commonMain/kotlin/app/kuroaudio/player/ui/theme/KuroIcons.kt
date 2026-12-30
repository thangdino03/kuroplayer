package app.kuroaudio.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Hand-crafted stroke/vector icons (24x24 viewport) so the app has crisp vector UI
 * on every platform without pulling in the huge material-icons-extended artifact.
 */
object KuroIcons {
    val Back: ImageVector = icon("Back") {
        stroke { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
    }

    val Play: ImageVector = icon("Play") {
        fill { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }
    }

    val Pause: ImageVector = icon("Pause") {
        fill {
            moveTo(7f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(7f, 19f); close()
            moveTo(14f, 5f); lineTo(17f, 5f); lineTo(17f, 19f); lineTo(14f, 19f); close()
        }
    }

    val Next: ImageVector = icon("Next") {
        fill {
            moveTo(6f, 5f); lineTo(15f, 12f); lineTo(6f, 19f); close()
            moveTo(16f, 5f); lineTo(18.5f, 5f); lineTo(18.5f, 19f); lineTo(16f, 19f); close()
        }
    }

    val Previous: ImageVector = icon("Previous") {
        fill {
            moveTo(18f, 5f); lineTo(9f, 12f); lineTo(18f, 19f); close()
            moveTo(5.5f, 5f); lineTo(8f, 5f); lineTo(8f, 19f); lineTo(5.5f, 19f); close()
        }
    }

    val Shuffle: ImageVector = icon("Shuffle") {
        stroke {
            moveTo(4f, 7f); lineTo(8f, 7f)
            curveTo(12f, 7f, 12f, 17f, 16f, 17f); lineTo(20f, 17f)
            moveTo(17f, 14f); lineTo(20f, 17f); lineTo(17f, 20f)
        }
        stroke {
            moveTo(4f, 17f); lineTo(8f, 17f)
            curveTo(10f, 17f, 11f, 15.6f, 12f, 14f)
            moveTo(12f, 10f)
            curveTo(13f, 8.4f, 14.2f, 7f, 16f, 7f); lineTo(20f, 7f)
            moveTo(17f, 4f); lineTo(20f, 7f); lineTo(17f, 10f)
        }
    }

    val Repeat: ImageVector = icon("Repeat") {
        stroke {
            moveTo(4f, 11f); lineTo(4f, 8f); lineTo(17f, 8f)
            moveTo(14f, 5f); lineTo(17f, 8f); lineTo(14f, 11f)
        }
        stroke {
            moveTo(20f, 13f); lineTo(20f, 16f); lineTo(7f, 16f)
            moveTo(10f, 19f); lineTo(7f, 16f); lineTo(10f, 13f)
        }
    }

    val RepeatOne: ImageVector = icon("RepeatOne") {
        stroke {
            moveTo(4f, 11f); lineTo(4f, 8f); lineTo(17f, 8f)
            moveTo(14f, 5f); lineTo(17f, 8f); lineTo(14f, 11f)
        }
        stroke {
            moveTo(20f, 13f); lineTo(20f, 16f); lineTo(7f, 16f)
            moveTo(10f, 19f); lineTo(7f, 16f); lineTo(10f, 13f)
        }
        stroke(1.6f) {
            moveTo(11f, 11.5f); lineTo(12.2f, 10.6f); lineTo(12.2f, 13.8f)
        }
    }

    val Settings: ImageVector = icon("Settings") {
        stroke { circle(12f, 12f, 3.1f) }
        stroke {
            moveTo(18.2f, 12f); lineTo(20.4f, 12f)
            moveTo(5.8f, 12f); lineTo(3.6f, 12f)
            moveTo(12f, 5.8f); lineTo(12f, 3.6f)
            moveTo(12f, 18.2f); lineTo(12f, 20.4f)
            moveTo(16.38f, 7.62f); lineTo(17.94f, 6.06f)
            moveTo(7.62f, 16.38f); lineTo(6.06f, 17.94f)
            moveTo(7.62f, 7.62f); lineTo(6.06f, 6.06f)
            moveTo(16.38f, 16.38f); lineTo(17.94f, 17.94f)
        }
    }

    val Queue: ImageVector = icon("Queue") {
        stroke {
            moveTo(4f, 7f); lineTo(16f, 7f)
            moveTo(4f, 12f); lineTo(16f, 12f)
            moveTo(4f, 17f); lineTo(11f, 17f)
        }
        stroke {
            moveTo(18f, 10f); lineTo(18f, 18f)
            circle(16f, 18f, 1.8f)
            moveTo(18f, 10f); lineTo(21f, 9f); lineTo(21f, 12f)
        }
    }

    val Eq: ImageVector = icon("Eq") {
        stroke {
            moveTo(6f, 4f); lineTo(6f, 20f)
            moveTo(12f, 4f); lineTo(12f, 20f)
            moveTo(18f, 4f); lineTo(18f, 20f)
        }
        stroke {
            circle(6f, 9f, 2f)
            circle(12f, 15f, 2f)
            circle(18f, 8f, 2f)
        }
    }

    val Fullscreen: ImageVector = icon("Fullscreen") {
        stroke {
            moveTo(4f, 9f); lineTo(4f, 4f); lineTo(9f, 4f)
            moveTo(15f, 4f); lineTo(20f, 4f); lineTo(20f, 9f)
            moveTo(20f, 15f); lineTo(20f, 20f); lineTo(15f, 20f)
            moveTo(9f, 20f); lineTo(4f, 20f); lineTo(4f, 15f)
        }
    }

    val FullscreenExit: ImageVector = icon("FullscreenExit") {
        stroke {
            moveTo(9f, 4f); lineTo(9f, 9f); lineTo(4f, 9f)
            moveTo(15f, 4f); lineTo(15f, 9f); lineTo(20f, 9f)
            moveTo(20f, 15f); lineTo(15f, 15f); lineTo(15f, 20f)
            moveTo(4f, 15f); lineTo(9f, 15f); lineTo(9f, 20f)
        }
    }

    /** Four outward corner brackets — open the dedicated full-screen lyrics page. */
    val OpenInFull: ImageVector = icon("OpenInFull") {
        stroke {
            moveTo(4f, 9f); lineTo(4f, 4f); lineTo(9f, 4f)
            moveTo(15f, 4f); lineTo(20f, 4f); lineTo(20f, 9f)
            moveTo(20f, 15f); lineTo(20f, 20f); lineTo(15f, 20f)
            moveTo(9f, 20f); lineTo(4f, 20f); lineTo(4f, 15f)
        }
    }

    val Minimize: ImageVector = icon("Minimize") {
        stroke { moveTo(5f, 12f); lineTo(19f, 12f) }
    }

    val Maximize: ImageVector = icon("Maximize") {
        stroke { moveTo(5f, 5f); lineTo(19f, 5f); lineTo(19f, 19f); lineTo(5f, 19f); close() }
    }

    val Close: ImageVector = icon("Close") {
        stroke {
            moveTo(6f, 6f); lineTo(18f, 18f)
            moveTo(18f, 6f); lineTo(6f, 18f)
        }
    }

    val Folder: ImageVector = icon("Folder") {
        stroke {
            moveTo(3f, 8f)
            curveTo(3f, 6.9f, 3.9f, 6f, 5f, 6f)
            lineTo(9f, 6f); lineTo(11f, 8f); lineTo(19f, 8f)
            curveTo(20.1f, 8f, 21f, 8.9f, 21f, 10f)
            lineTo(21f, 17f)
            curveTo(21f, 18.1f, 20.1f, 19f, 19f, 19f)
            lineTo(5f, 19f)
            curveTo(3.9f, 19f, 3f, 18.1f, 3f, 17f)
            close()
        }
    }

    val Plus: ImageVector = icon("Plus") {
        stroke {
            moveTo(12f, 5f); lineTo(12f, 19f)
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    val Refresh: ImageVector = icon("Refresh") {
        stroke {
            moveTo(20f, 12f)
            curveTo(20f, 16.4f, 16.4f, 20f, 12f, 20f)
            curveTo(7.6f, 20f, 4f, 16.4f, 4f, 12f)
            curveTo(4f, 7.6f, 7.6f, 4f, 12f, 4f)
            curveTo(14.7f, 4f, 17.1f, 5.3f, 18.6f, 7.3f)
            moveTo(19f, 3f); lineTo(19f, 8f); lineTo(14f, 8f)
        }
    }

    val Delete: ImageVector = icon("Delete") {
        stroke {
            moveTo(5f, 7f); lineTo(19f, 7f)
            moveTo(9f, 7f); lineTo(9f, 4.5f); lineTo(15f, 4.5f); lineTo(15f, 7f)
            moveTo(7f, 7f); lineTo(8f, 20f); lineTo(16f, 20f); lineTo(17f, 7f)
            moveTo(10f, 11f); lineTo(10f, 16f)
            moveTo(14f, 11f); lineTo(14f, 16f)
        }
    }

    val Translate: ImageVector = icon("Translate") {
        stroke {
            moveTo(4f, 17f); lineTo(8f, 5f); lineTo(12f, 17f)
            moveTo(5.5f, 13f); lineTo(10.5f, 13f)
        }
        stroke {
            moveTo(13.5f, 9f); lineTo(20.5f, 9f)
            moveTo(17f, 5.5f); lineTo(17f, 9f)
            moveTo(17f, 9f)
            curveTo(17f, 12.5f, 15.4f, 15.5f, 13f, 17.5f)
            moveTo(15f, 12f)
            curveTo(16f, 14f, 17.5f, 16f, 20.5f, 18.5f)
        }
    }

    /** Speech bubble with text lines — lyrics tab. */
    val Lyrics: ImageVector = icon("Lyrics") {
        stroke {
            moveTo(5f, 5f); lineTo(19f, 5f)
            curveTo(20.1f, 5f, 21f, 5.9f, 21f, 7f)
            lineTo(21f, 15f)
            curveTo(21f, 16.1f, 20.1f, 17f, 19f, 17f)
            lineTo(11f, 17f)
            lineTo(7f, 21f)
            lineTo(7f, 17f)
            lineTo(5f, 17f)
            curveTo(3.9f, 17f, 3f, 16.1f, 3f, 15f)
            lineTo(3f, 7f)
            curveTo(3f, 5.9f, 3.9f, 5f, 5f, 5f)
            close()
        }
        stroke {
            moveTo(7f, 10f); lineTo(17f, 10f)
            moveTo(7f, 13.5f); lineTo(13.5f, 13.5f)
        }
    }

    /** Plain letter A — original lyrics. */
    val TextOriginal: ImageVector = icon("TextOriginal") {
        stroke {
            moveTo(5.5f, 19f); lineTo(12f, 5f); lineTo(18.5f, 19f)
            moveTo(8f, 14.5f); lineTo(16f, 14.5f)
        }
    }

    /** Letter A with sound waves — transliteration / pronunciation. */
    val Pronunciation: ImageVector = icon("Pronunciation") {
        stroke {
            moveTo(3.5f, 19f); lineTo(8f, 6f); lineTo(12.5f, 19f)
            moveTo(5f, 15f); lineTo(11f, 15f)
        }
        stroke(1.5f) {
            moveTo(15.5f, 10f)
            curveTo(17.2f, 11.5f, 17.2f, 14.5f, 15.5f, 16f)
            moveTo(18.5f, 7.5f)
            curveTo(21.2f, 10.5f, 21.2f, 15.5f, 18.5f, 18.5f)
        }
    }

    val TextDecrease: ImageVector = icon("TextDecrease") {
        stroke {
            moveTo(3.5f, 19f); lineTo(8.5f, 6f); lineTo(13.5f, 19f)
            moveTo(5.5f, 15f); lineTo(11.5f, 15f)
            moveTo(15.5f, 17f); lineTo(20.5f, 17f)
        }
    }

    val TextIncrease: ImageVector = icon("TextIncrease") {
        stroke {
            moveTo(3.5f, 19f); lineTo(8.5f, 6f); lineTo(13.5f, 19f)
            moveTo(5.5f, 15f); lineTo(11.5f, 15f)
            moveTo(15.5f, 17f); lineTo(20.5f, 17f)
            moveTo(18f, 14.5f); lineTo(18f, 19.5f)
        }
    }

    val Minus: ImageVector = icon("Minus") {
        stroke { moveTo(5f, 12f); lineTo(19f, 12f) }
    }

    /** Lightning bolt — exclusive output mode. */
    val Exclusive: ImageVector = icon("Exclusive") {
        stroke {
            moveTo(13f, 3f); lineTo(6f, 13f); lineTo(11.5f, 13f)
            lineTo(11f, 21f); lineTo(18f, 11f); lineTo(12.5f, 11f)
            close()
        }
    }

    /** Connected nodes — shared output mode. */
    val Shared: ImageVector = icon("Shared") {
        stroke {
            circle(6f, 12f, 2.4f)
            circle(18f, 6f, 2.4f)
            circle(18f, 18f, 2.4f)
            moveTo(8.1f, 10.9f); lineTo(15.9f, 7.1f)
            moveTo(8.1f, 13.1f); lineTo(15.9f, 16.9f)
        }
    }

    /** Equalizer / lossless waveform — audio quality indicator. */
    val Waveform: ImageVector = icon("Waveform") {
        stroke(2f) {
            moveTo(4f, 11f); lineTo(4f, 13f)
            moveTo(8f, 7.5f); lineTo(8f, 16.5f)
            moveTo(12f, 4.5f); lineTo(12f, 19.5f)
            moveTo(16f, 8f); lineTo(16f, 16f)
            moveTo(20f, 10.5f); lineTo(20f, 13.5f)
        }
    }

    val Clock: ImageVector = icon("Clock") {
        stroke { circle(12f, 12f, 8f) }
        stroke {
            moveTo(12f, 7.5f); lineTo(12f, 12f); lineTo(15.5f, 14.2f)
        }
    }

    val Search: ImageVector = icon("Search") {
        stroke { circle(11f, 11f, 6.2f) }
        stroke { moveTo(15.6f, 15.6f); lineTo(20f, 20f) }
    }

    val MusicNote: ImageVector = icon("MusicNote") {
        stroke {
            moveTo(9f, 18f); lineTo(9f, 6f); lineTo(18f, 4f); lineTo(18f, 16f)
            circle(7f, 18f, 2f)
            circle(16f, 16f, 2f)
        }
    }

    val Check: ImageVector = icon("Check") {
        stroke { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    }

    val More: ImageVector = icon("More") {
        fill {
            circle(12f, 5.5f, 1.5f)
            circle(12f, 12f, 1.5f)
            circle(12f, 18.5f, 1.5f)
        }
    }

    val ChevronDown: ImageVector = icon("ChevronDown") {
        stroke { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
    }

    val Volume: ImageVector = icon("Volume") {
        stroke {
            moveTo(4f, 10f); lineTo(8f, 10f); lineTo(13f, 6f); lineTo(13f, 18f); lineTo(8f, 14f); lineTo(4f, 14f); close()
        }
        stroke {
            moveTo(16f, 9f)
            curveTo(17.4f, 10.4f, 17.4f, 13.6f, 16f, 15f)
            moveTo(18.5f, 6.5f)
            curveTo(21.2f, 9.2f, 21.2f, 14.8f, 18.5f, 17.5f)
        }
    }
}

private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

private fun ImageVector.Builder.stroke(
    strokeWidth: Float = 1.8f,
    block: PathBuilder.() -> Unit,
) {
    path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = strokeWidth,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    )
}

private fun ImageVector.Builder.fill(block: PathBuilder.() -> Unit) {
    path(
        fill = SolidColor(Color.Black),
        stroke = null,
        pathBuilder = block,
    )
}

private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
    val k = r * 0.5523f
    moveTo(cx - r, cy)
    curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
    curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
    curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
    curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
    close()
}
