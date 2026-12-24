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

// One row's place, kept above the LazyColumn: a lazy list forgets the items it is not showing.
internal class RowState(val row: SampleRow, place: Int = 0, scrolled: Int = 0, scrolledBy: Int = 0) {
    var place by mutableIntStateOf(place)
    val scroll = LazyListState(scrolled, scrolledBy)

    // One for each card, so that the place can be asked for before the card just reached is drawn.
    val cards = List(row.cards.size) { FocusRequester() }

    // False if the card is not there to take focus.
    fun focusPlace(): Boolean = cards[place].requestFocus(FocusDirection.Enter)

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

    // The row's height in pixels, heading included, as it would end with captions of two title lines and the year
    // under its pictures, whether they show or not; 0 until it is laid out.
    var captionedHeight by mutableIntStateOf(0)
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

// A new one is Home as it opens: on the lead's Play, or without a lead on the first row with cards. `lead` is one of
// the first row's titles, with what its Play needs, which its row then leaves out.
internal class HomeState(
    val lead: SampleCard?,
    val rows: List<RowState>,
    topRow: Int = openingRow(lead),
) {
    // The lead's buttons, or the row with focus.
    var topRow by mutableIntStateOf(topRow)
    val list = LazyListState(firstItem(topRow))

    // Counts moves between rows: the list moves after each, wherever the last drawn frame left it.
    var rowMoves by mutableIntStateOf(0)
        private set

    // The lead's Play.
    val play = FocusRequester()

    val details = FocusRequester()

    // Whether Details was the lead's button last focused, so that Back from the lead's page returns to it.
    var onDetails = false

    // Try again under the lead, where Continue watching didn't load, and whether it has focus.
    val tryAgain = FocusRequester()
    var onTryAgain = false

    // The drawn height of what sits above the rows: the band, and the lead or the empty message.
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
    fun showRow(index: Int) {
        if (index == topRow) return
        if (ringKept == index) ringKept = null
        // Try again draws its own ring, which no row or lead button can keep.
        val keeps = !(topRow == ON_LEAD && onTryAgain)
        if (ringKept == null && !reducedMotion && keeps) keepRing(topRow)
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

    // Whether the first row, at rest under the lead with captions of two title lines and the year, ends inside the safe
    // area: then it is in full view and shows its captions; otherwise it peeks, its pictures alone, until focus brings
    // it up.
    fun firstRowFitsUnderLead(): Boolean {
        val row = rows.firstOrNull() ?: return false
        if (row.captionedHeight == 0) return false
        val safeFoot = list.layoutInfo.viewportSize.height - measures.safe
        return headHeight + row.captionedHeight <= safeFoot
    }

    // The list's item and offset for the place of focus. The lead's buttons show the page from its top. The first row
    // leaves the page still where it is in full view under the lead; where it is not, it moves the page up just far
    // enough that its captions, with a ring, end inside the safe area. Any other row, and at large text the first too,
    // sits at the top of the safe area, the rows below peeking.
    fun pagePlace(): Pair<Int, Int> {
        val row = topRow
        if (row == ON_LEAD) return 0 to 0
        if (row > 0 || measures.rowsAtTop) return itemOf(row) to -measures.safe
        if (firstRowFitsUnderLead()) return 0 to 0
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

    // Opening, or coming back from a page, from the rail or after Android rebuilt the screen: Try again or the lead's
    // button last focused, or the card of the row with focus. Try again gone since, the lead's button takes focus.
    // Rebuilt at another text size, the row's saved scroll may not reach that card: the row is brought to it and asked
    // again in the same step, so that nothing the viewer has done since is undone.
    fun focusTopRow() {
        if (topRow == ON_LEAD && onTryAgain && tryAgain.requestFocus()) return
        if (topRow == ON_LEAD && onDetails) {
            details.requestFocus()
            return
        }
        if (topRow == ON_LEAD) {
            play.requestFocus()
            return
        }
        val row = rows[topRow]
        if (row.focusPlace()) return
        row.scroll.jumpToRest(row.place)
        row.focusPlace()
    }

    fun focusFirstRow() {
        rows.firstOrNull()?.focusPlace()
    }

    companion object {
        // `onRows` opens Home on its first row's first card, rather than on the lead.
        fun of(shown: List<SampleRow>, lead: SampleCard? = leadOf(shown), onRows: Boolean = false): HomeState {
            val rows = rowsUnder(lead, shown).map { RowState(it) }
            if (onRows && rows.isNotEmpty()) return HomeState(lead, rows, topRow = 0)
            return HomeState(lead, rows)
        }

        // The place of focus, then each row's place and scroll, for these rows under this lead.
        fun saver(shown: List<SampleRow>, lead: SampleCard?): Saver<HomeState, Any> = listSaver(
            save = { home ->
                listOf(home.topRow) + home.rows.flatMap {
                    listOf(it.place, it.scroll.firstVisibleItemIndex, it.scroll.firstVisibleItemScrollOffset)
                }
            },
            restore = { saved ->
                val places = saved.drop(1).chunked(3)
                val rows = rowsUnder(lead, shown).zip(places) { row, (place, scrolled, scrolledBy) ->
                    RowState(row, place, scrolled, scrolledBy)
                }
                HomeState(lead, rows, topRow = saved.first())
            },
        )
    }
}

// The list's first item is what sits above the rows; each row follows.
private fun itemOf(row: Int): Int = if (row == ON_LEAD) 0 else row + 1

private fun firstItem(topRow: Int): Int = if (topRow <= 0) 0 else itemOf(topRow)

private fun leadOf(rows: List<SampleRow>): SampleCard? = rows.firstOrNull()?.cards?.firstOrNull()

// The rows without the lead's card, the first with its title: Continue watching can hold a show twice, for an
// episode and a special. A row hides itself while it holds only the lead.
private fun rowsUnder(lead: SampleCard?, rows: List<SampleRow>): List<SampleRow> {
    if (lead == null) return rows
    val cards = rows.first().cards
    val leads = cards.indexOfFirst { it.id == lead.id }
    val rest = cards.filterIndexed { index, _ -> index != leads }
    if (rest.isEmpty()) return rows.drop(1)
    return listOf(rows.first().copy(cards = rest)) + rows.drop(1)
}

private fun openingRow(lead: SampleCard?): Int = if (lead != null) ON_LEAD else 0
