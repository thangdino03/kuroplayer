package app.kuroaudio.player.ui.screens

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.abs

/**
 * Scrolls a lyrics [LazyListState] so the item at [index] sits centred in the viewport.
 *
 * The position is computed from the item's real measured height instead of a fixed
 * line-height estimate, so wrapped lines and optional transliteration / translation rows
 * stay visible when the user zooms the lyrics font. Items taller than the viewport are
 * aligned to their top edge so the first line is never pushed off-screen.
 */
internal suspend fun LazyListState.centerOnItem(
    index: Int,
    itemCount: Int,
    animate: Boolean = true,
) {
    if (index !in 0 until itemCount) return

    // Let the current layout pass (new font scale / toggles / wrapped heights) settle
    // before reading measured bounds.
    withFrameNanos { }

    var shouldAnimate = animate
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) {
        // Off-screen: jump next to the item first, then fine-tune with the real layout.
        scrollToItem(index)
        snapshotFlow { layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } }
            .filterNotNull()
            .first()
        shouldAnimate = false
    }

    val info = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val viewportStart = layoutInfo.viewportStartOffset
    val viewportSize = layoutInfo.viewportEndOffset - viewportStart
    if (viewportSize <= 0) return

    val top = info.offset - viewportStart
    val desiredTop = if (info.size >= viewportSize) 0 else (viewportSize - info.size) / 2
    val delta = (top - desiredTop).toFloat()
    if (abs(delta) < 1f) return

    if (shouldAnimate) animateScrollBy(delta) else scrollBy(delta)
}
