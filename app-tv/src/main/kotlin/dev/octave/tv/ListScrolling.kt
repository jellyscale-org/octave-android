package dev.octave.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState

// For a list of rows that never scrolls to chase focus: the screen scrolls it a whole row at a time.
@OptIn(ExperimentalFoundationApi::class)
internal object NoChasing : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

// For the moment focus reaches another row, before anything is drawn. A smooth scroll keeps that row on screen
// only from the row just above it, so from anywhere else the list jumps to the row's item at once. `rowAtTop`
// is where the list is heading, drawn or not: quick presses can leave a jump waiting that would hide focus.
// The caller then scrolls again, even if this is the row last drawn.
internal fun LazyListState.keepOnScreen(row: Int, item: Int, rowAtTop: Int) {
    if (row == rowAtTop + 1) return
    requestScrollToItem(item)
}

// Glides the list to the item, or with reduced motion jumps to it.
internal suspend fun LazyListState.moveToItem(index: Int, reducedMotion: Boolean) {
    if (reducedMotion) {
        scrollToItem(index)
        return
    }
    animateScrollToItem(index)
}

// Whether the item lies wholly inside the safe area, where its words are never cut.
internal fun LazyListState.showsWhole(index: Int): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return item.offset >= 0 && item.offset + item.size <= info.viewportEndOffset - info.afterContentPadding
}
