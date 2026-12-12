package dev.octave.tv.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleRow
import dev.octave.design.R as SharedR

// One row's place, kept above the LazyColumn: a lazy list forgets the items it is not showing.
internal class RowState(val row: SampleRow, place: Int = 0, scrolled: Int = 0, scrolledBy: Int = 0) {
    var place by mutableIntStateOf(place)
    val scroll = LazyListState(scrolled, scrolledBy)

    // One for each card, so that the place can be asked for before the card just reached is drawn.
    val cards = List(row.cards.size) { FocusRequester() }

    // A row the server couldn't give has one button in its place.
    val button = FocusRequester()

    val failed: Boolean get() = row.problem != null

    // False if the card, or a failed row's button, is not there to take focus.
    fun focusPlace(): Boolean {
        if (failed) return button.requestFocus()
        return cards[place].requestFocus(FocusDirection.Enter)
    }

    // How many steps the row's pictures have shrunk since its captions would pass the safe area: pictures give way
    // before words.
    var shrinkSteps by mutableIntStateOf(0)

    // The row's drawn height in pixels, heading and captions included, and how many steps its pictures had shrunk
    // when it was measured.
    var height by mutableIntStateOf(0)
    var heightSteps by mutableIntStateOf(0)

    fun measured(height: Int) {
        this.height = height
        heightSteps = shrinkSteps
    }
}

// What places the page, in pixels: the safe area's inset at the screen's top and foot, how far a ring reaches past
// a picture, and the gap above every row but the first. At large text every row sits at the top of the safe area, so
// the next row peeks under it.
internal data class PageMeasures(val safe: Int, val ring: Int, val rowGap: Int, val rowsAtTop: Boolean)

// Where focus is on Home: the lead's buttons, else the index of a row.
internal const val ON_LEAD = -1

// A new one is Home as it opens: on the lead's Resume, or with nothing to continue on the first row with cards.
// `lead` is Continue watching's first title, which its row then leaves out. `nothingToContinue` is true where there is
// no lead and Continue watching didn't fail.
internal class HomeState(
    val lead: SampleCard?,
    val nothingToContinue: Boolean,
    val rows: List<RowState>,
    topRow: Int = openingRow(lead, rows),
) {
    // The lead's buttons, or the row with focus.
    var topRow by mutableIntStateOf(topRow)
    val list = LazyListState(firstItem(topRow))

    // Counts moves between rows: the list moves after each, wherever the last drawn frame left it.
    var rowMoves by mutableIntStateOf(0)
        private set

    val resume = FocusRequester()
    val details = FocusRequester()

    // Whether Details was the lead's button last focused, so that Back from the lead's page returns to it.
    var onDetails = false

    // The drawn height of what sits above the rows: the top bar's band, and the lead or the empty message.
    var headHeight by mutableIntStateOf(0)

    // Set as the screen is drawn.
    var measures = PageMeasures(0, 0, 0, rowsAtTop = false)

    // The list moves at once to a row that isn't on screen as focus reaches it: moving there over several frames
    // would leave nothing on screen with focus. A row on screen only in part, as one peeking in at the screen's edge,
    // is first brought at once wholly inside the safe area, so its ring is in sight from the first frame, then glides
    // on to its place. At large text a row is laid out anew as it takes focus, so it goes straight to its place. The
    // lead's buttons, already on screen, are glided to.
    fun showRow(index: Int) {
        if (index == topRow) return
        topRow = index
        rowMoves++
        val item = itemOf(index)
        val shown = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == item }
        if (shown != null && index == ON_LEAD) return
        if (shown == null || measures.rowsAtTop) {
            val (target, offset) = pagePlace()
            list.requestScrollToItem(target, offset)
            return
        }
        // What the row draws: the last row's item is stretched below it.
        val gap = if (index == 0) 0 else measures.rowGap
        val top = wholeInSafeArea(shown.offset, gap + rows[index].height)
        if (top != shown.offset) list.requestScrollToItem(item, -top)
    }

    // Where an item now starting at `top`, drawing `size` pixels, would start to draw them wholly inside the safe
    // area, moving as little as it can. One taller than the safe area starts at its top.
    private fun wholeInSafeArea(top: Int, size: Int): Int {
        val foot = list.layoutInfo.viewportSize.height - measures.safe
        return top.coerceAtMost(foot - size).coerceAtLeast(measures.safe)
    }

    // The top of Home, as it opens: with Back to the top bar.
    fun showTop() = showRow(openingRow(lead, rows))

    // How far the top bar has moved up with the page, in pixels: once the band is out of view, by all of what sits
    // above the rows.
    fun barShift(): Int {
        if (list.firstVisibleItemIndex > 0) return headHeight
        return list.firstVisibleItemScrollOffset
    }

    // The list's item and offset for the place of focus. The lead's buttons show the page from its top. The first row
    // moves the page up just far enough that its captions, with a ring, end inside the safe area; any other row, and
    // at large text the first too, sits at the top of the safe area, the rows below peeking.
    fun pagePlace(): Pair<Int, Int> {
        val row = topRow
        if (row == ON_LEAD) return 0 to 0
        if (row > 0 || measures.rowsAtTop) return itemOf(row) to -measures.safe
        val foot = headHeight + (rows.firstOrNull()?.height ?: 0) + measures.ring
        val safeFoot = list.layoutInfo.viewportSize.height - measures.safe
        return 0 to maxOf(0, foot - safeFoot)
    }

    // Opening, or coming back from a page or after Android rebuilt the screen: the lead's button last focused, or the
    // card of the row with focus. Rebuilt at another text size, the row's saved scroll may not reach that card: the
    // row is brought to it and asked again in the same step, so that nothing the viewer has done since is undone.
    fun focusTopRow() {
        if (topRow == ON_LEAD && onDetails) {
            details.requestFocus()
            return
        }
        if (topRow == ON_LEAD) {
            resume.requestFocus()
            return
        }
        val row = rows[topRow]
        if (row.focusPlace() || row.failed) return
        row.scroll.jumpToRest(row.place)
        row.focusPlace()
    }

    // Down from the top bar, or from the lead: Resume from the bar where there is a lead, else the first row at the
    // card it last had.
    fun focusBelowTopBar() {
        if (lead != null) {
            resume.requestFocus()
            return
        }
        focusFirstRow()
    }

    fun focusFirstRow() {
        rows.firstOrNull()?.focusPlace()
    }

    companion object {
        fun of(shown: List<SampleRow>): HomeState {
            val lead = leadOf(shown)
            val rows = rowsUnder(lead, shown).map { RowState(it) }
            return HomeState(lead, nothingToContinue(lead, shown), rows)
        }

        // The place of focus, then each row's place and scroll, for these rows.
        fun saver(shown: List<SampleRow>): Saver<HomeState, Any> = listSaver(
            save = { home ->
                listOf(home.topRow) + home.rows.flatMap {
                    listOf(it.place, it.scroll.firstVisibleItemIndex, it.scroll.firstVisibleItemScrollOffset)
                }
            },
            restore = { saved ->
                val lead = leadOf(shown)
                val places = saved.drop(1).chunked(3)
                val rows = rowsUnder(lead, shown).zip(places) { row, (place, scrolled, scrolledBy) ->
                    RowState(row, place, scrolled, scrolledBy)
                }
                HomeState(lead, nothingToContinue(lead, shown), rows, topRow = saved.first())
            },
        )
    }
}

// The list's first item is what sits above the rows; each row follows.
private fun itemOf(row: Int): Int = if (row == ON_LEAD) 0 else row + 1

private fun firstItem(topRow: Int): Int = if (topRow <= 0) 0 else itemOf(topRow)

internal fun isContinueWatching(row: SampleRow?): Boolean = row?.heading == SharedR.string.heading_continue_watching

private fun leadOf(rows: List<SampleRow>): SampleCard? {
    val first = rows.firstOrNull()?.takeIf { isContinueWatching(it) && it.problem == null }
    return first?.cards?.firstOrNull()
}

// The rows without the lead's title; Continue watching hides itself while it holds only that.
private fun rowsUnder(lead: SampleCard?, rows: List<SampleRow>): List<SampleRow> {
    if (lead == null) return rows
    val rest = rows.first().cards.drop(1)
    if (rest.isEmpty()) return rows.drop(1)
    return listOf(rows.first().copy(cards = rest)) + rows.drop(1)
}

private fun nothingToContinue(lead: SampleCard?, rows: List<SampleRow>): Boolean =
    lead == null && !isContinueWatching(rows.firstOrNull())

private fun openingRow(lead: SampleCard?, rows: List<RowState>): Int {
    if (lead != null) return ON_LEAD
    return rows.indexOfFirst { !it.failed }
}
