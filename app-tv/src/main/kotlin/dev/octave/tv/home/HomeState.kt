package dev.octave.tv.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.ui.theme.PICTURE_LIFT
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

// One row's part in the ring's hand-over while the page glides: see `HomeState.drawsRing` and `ringPlaced`.
internal class RowRing(private val home: HomeState, private val row: Int) {
    fun drawn(focused: Boolean, isPlace: Boolean) = home.drawsRing(row, isPlace, focused)

    fun placed(focused: Boolean, isPlace: Boolean, top: Float, bottom: Float) =
        home.ringPlaced(row, isPlace, focused, top, bottom, PICTURE_LIFT)
}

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

    // The row, or ON_LEAD, whose place keeps drawing the ring while the page glides to the one focus moved to; null
    // where what has focus draws it. See `ringPlaced`.
    var ringKept by mutableStateOf<Int?>(null)
        private set

    // How much of the ring kept and of the ring waiting would be on screen, as last placed, from 0 to 1.
    private var keptShown = 1f
    private var waitingShown = 0f

    // Set as the screen is drawn.
    var reducedMotion = false

    // As focus reaches a row, or the lead's buttons, the page glides to its place, and the ring stays where it was
    // until the ring waiting to be drawn is in sight: see `ringPlaced`. Focus coming back to what keeps the ring takes
    // it at once. With reduced motion the page jumps there in the frame focus moves in, so nothing keeps the ring.
    // shortcut: a failed row's button draws its own ring, so the ring is not kept moving into or out of one; add the
    // button to the hand-over if a failed row is seen to lose its ring while the page moves.
    fun showRow(index: Int) {
        if (index == topRow) return
        if (ringKept == index) ringKept = null
        val failed = rows.getOrNull(topRow)?.failed == true || rows.getOrNull(index)?.failed == true
        if (ringKept == null && !failed && !reducedMotion) keepRing(topRow)
        topRow = index
        rowMoves++
        if (!reducedMotion) return
        val (item, offset) = pagePlace()
        list.requestScrollToItem(item, offset)
    }

    private fun keepRing(row: Int) {
        ringKept = row
        keptShown = 1f
        waitingShown = 0f
    }

    fun releaseRing() {
        ringKept = null
    }

    // Whether the control at `row`, its place there or not, draws the ring: what has focus, unless the ring is kept
    // while the page glides.
    fun drawsRing(row: Int, isPlace: Boolean, focused: Boolean): Boolean {
        val kept = ringKept ?: return focused
        return kept == row && isPlace
    }

    // Told where a control is placed, its top and bottom on the screen in pixels, and how far focus lifts it. The ring
    // moves, once, from the control keeping it to the one with focus as soon as the waiting ring would show as much of
    // itself on screen as the kept one: at the default text size both are whole then, so a whole ring is always in
    // sight; at large text a picture taller than half the screen is cut by the screen's edge for part of the glide.
    fun ringPlaced(row: Int, isPlace: Boolean, focused: Boolean, top: Float, bottom: Float, lift: Float) {
        val kept = ringKept ?: return
        val keeps = kept == row && isPlace
        if (!keeps && !focused) return
        val reach = (lift - 1f) / 2f * (bottom - top) + measures.ring * lift
        val shown = shownOnScreen(top - reach, bottom + reach)
        if (keeps) keptShown = shown else waitingShown = shown
        if (waitingShown >= keptShown) ringKept = null
    }

    private fun shownOnScreen(top: Float, bottom: Float): Float {
        val height = list.layoutInfo.viewportSize.height
        val inside = minOf(bottom, height.toFloat()) - maxOf(top, 0f)
        return (inside / (bottom - top)).coerceIn(0f, 1f)
    }

    // The top of Home, as it opens: with Back to the top bar, where neither the rows nor the lead draw the ring.
    fun showTop() {
        showRow(openingRow(lead, rows))
        releaseRing()
    }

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

    // How far the list has to scroll to the place of focus, in pixels: from where the place's item is laid out, or,
    // where it is not, past the heights last measured of the items between.
    fun distanceToPlace(): Float {
        val (item, offset) = pagePlace()
        val shown = list.layoutInfo.visibleItemsInfo
        val first = shown.firstOrNull() ?: return 0f
        val last = shown.last()
        val top = shown.firstOrNull { it.index == item }?.offset ?: when {
            item > last.index -> last.offset + last.size + (last.index + 1 until item).sumOf(::itemHeight)
            else -> first.offset - (item until first.index).sumOf(::itemHeight)
        }
        return (top + offset).toFloat()
    }

    // The list's item 0 is what sits above the rows; each row after the first has the gap above it.
    private fun itemHeight(item: Int): Int = when (item) {
        0 -> headHeight
        1 -> rows[0].height
        else -> measures.rowGap + rows[item - 1].height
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
