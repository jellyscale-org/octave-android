package dev.octave.tv.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.playback.FilmChapter
import dev.octave.tv.showsWhole

// The film's chapters, and where focus and the scroll are among them.
internal class ChapterStripState {
    var chapters by mutableStateOf<List<FilmChapter>>(emptyList())

    // The names of the chapters' pictures that are on the disk, ready to draw.
    var downloaded by mutableStateOf(emptySet<String>())

    // The place in `chapters` of the one with focus, or that had it last.
    var focused by mutableIntStateOf(0)

    // Where the strip's solid ground begins, down the screen; null until it is laid out.
    var top by mutableStateOf<Float?>(null)

    val scroll = LazyListState()
    private val requesters = HashMap<Int, FocusRequester>()

    fun requester(index: Int): FocusRequester = requesters.getOrPut(index) { FocusRequester() }

    // A chapter off the screen may not be composed yet, so the strip jumps to it, and it takes focus as it comes.
    fun focus(index: Int) {
        focused = index
        if (!scroll.showsWhole(index)) scroll.requestScrollToItem(restsAt(index))
        requester(index).requestFocus()
    }

    // After the chapters or the player changed under the open strip: on the same place, or the last.
    fun focusAgain() = focus(focused.coerceAtMost(chapters.lastIndex))

    fun press(key: Key, onPlay: (FilmChapter) -> Unit): Boolean {
        when (key) {
            in SELECT_KEYS -> chapters.getOrNull(focused)?.let(onPlay)
            Key.DirectionLeft -> if (focused > 0) focus(focused - 1)
            Key.DirectionRight -> if (focused < chapters.lastIndex) focus(focused + 1)
            Key.DirectionUp, Key.DirectionDown -> Unit
            else -> return false
        }
        return true
    }
}

// The chapter at the left edge while the one at `index` has focus, which stands second.
internal fun restsAt(index: Int): Int = (index - 1).coerceAtLeast(0)
