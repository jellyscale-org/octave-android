package dev.octave.tv.title

import androidx.compose.ui.geometry.Rect
import dev.octave.tv.title.stage.Mark
import dev.octave.tv.title.stage.WORDS_RATIO

// Where the words and rings of a page at rest go once its description opens, worked out before it does, so the shade
// they need there is known by then. All in pixels: the lines at rest end at `linesFoot`, and the words have `room` over
// them inside the safe area, whose top is `safeTop`.
internal class OpenPlaces(
    private val rest: SetWords,
    private val open: SetWords,
    private val linesFoot: Int,
    room: Int,
    private val safeTop: Int,
) {
    private val pushed = maxOf(open.height - rest.height - room, 0)
    private val linesTop = linesFoot - rest.description.size.height
    private val openLinesTop = linesFoot + pushed - open.description.size.height
    private val up = openLinesTop - linesTop

    // Pushed down, the page scrolls by as much: a word or ring counts wherever that takes it inside the safe area.
    fun of(mark: Mark): Mark {
        val box = opened(mark)
        val scrolled = maxOf(box.top - pushed, safeTop.toFloat())
        return mark.copy(box = box.copy(top = minOf(box.top, scrolled)))
    }

    private fun opened(mark: Mark): Rect {
        val box = mark.box
        val middle = box.center.y
        val isWords = mark.ratio >= WORDS_RATIO
        return when {
            middle > linesFoot -> box.edgesMoved(top = pushed, bottom = pushed)
            // The ring of More, at Less.
            middle > linesTop && !isWords -> wordsRing(box)
            middle > linesTop -> box.edgesMoved(
                top = up,
                right = open.description.size.width - rest.description.size.width,
                bottom = pushed,
            )
            // The meta line.
            isWords -> box.edgesMoved(top = up, bottom = up)
            else -> box.edgesMoved(
                top = up - (open.titleSize.height - rest.titleSize.height),
                right = open.titleSize.width - rest.titleSize.width,
                bottom = up,
            )
        }
    }

    private fun wordsRing(box: Rect): Rect {
        val from = rest.description.word ?: return box
        val to = open.description.word ?: return box
        return Rect(
            box.left + to.left - from.left,
            box.top + up + to.top - from.top,
            box.right + to.right - from.right,
            box.bottom + up + to.bottom - from.bottom,
        )
    }
}

private fun Rect.edgesMoved(top: Int = 0, right: Int = 0, bottom: Int = 0): Rect =
    Rect(left, this.top + top, this.right + right, this.bottom + bottom)
