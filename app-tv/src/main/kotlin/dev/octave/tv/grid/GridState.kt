package dev.octave.tv.grid

import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.sample.SampleTitle
import java.util.Locale
import kotlin.math.abs
import dev.octave.design.R as SharedR

// The two ways into your library. `kind` chooses the words of the empty-result message.
internal enum class Collection(@StringRes val heading: Int, @StringRes val countWords: Int, val kind: String) {
    Films(SharedR.string.heading_films, SharedR.string.format_film_count, "film"),
    Shows(SharedR.string.heading_shows, SharedR.string.format_show_count, "show"),
}

// The quick filters, in their order on the row.
internal enum class Chip { All, NotWatched, InProgress, FinishBy }

internal enum class Sheet { Sort, FinishBy }

// Where focus is on the screen. Index, the sheets and the controls above the grid each return to the grid.
internal sealed interface Spot {
    data object Card : Spot

    data class Filter(val chip: Chip) : Spot

    data object SortButton : Spot

    data object Index : Spot

    data object InSheet : Spot
}

// The controls above the grid: the plate gives way to them while one has focus.
internal val Spot.isControl: Boolean
    get() = this is Spot.Filter || this == Spot.SortButton

// How the screen brings a row into view, set by the screen as it is drawn.
internal interface GridMover {
    // The row holding this title, where the focused row sits, laid out at once so its card can take focus.
    fun showTitle(index: Int)

    // The row holding this title, scrolled to while focus is in the letters.
    fun previewTitle(index: Int)

    // What sits above the grid, which scrolls away at large text.
    fun showControls()
}

private object StandingStill : GridMover {
    override fun showTitle(index: Int) = Unit

    override fun previewTitle(index: Int) = Unit

    override fun showControls() = Unit
}

// One grid's order, filters and the card the viewer left, kept while the grid is away. `titles` is newest added first;
// `tonight` is shared by both grids.
internal class GridState(
    val collection: Collection,
    val titles: List<SampleTitle>,
    val tonight: Tonight,
    sort: Sort = Sort.TitleAscending,
    toggles: Set<Toggle> = emptySet(),
    place: Int = 0,
) {
    var sort by mutableStateOf(sort)
        private set
    var toggles by mutableStateOf(toggles)
        private set

    // The focused card's place in the list as shown, or the card left.
    var place by mutableIntStateOf(place)
        private set

    // The letter last jumped to by switching to title order, said under the count until the next change.
    var switchedFor by mutableStateOf<Char?>(null)
        private set
    var sheet by mutableStateOf<Sheet?>(null)
        private set

    // The letter focus is on in the index.
    var indexLetter by mutableStateOf<Char?>(null)
        private set

    val shown: List<SampleTitle> by derivedStateOf {
        browse(titles, this.sort, this.toggles, Locale.getDefault()) { tonight.fits(it.minutesToGo) }
    }
    val letterStarts: Map<Char, Int> by derivedStateOf { letterStarts(shown) }

    // The rose letter: the focused card's, while the list is in a title order.
    val currentLetter: Char? by derivedStateOf {
        if (!this.sort.byTitle) return@derivedStateOf null
        shown.getOrNull(this.place)?.let { letterOf(it.title) }
    }

    val filtering: Boolean get() = toggles.isNotEmpty() || tonight.finishBy != null

    // Where focus is now, and where Down from the top bar returns to.
    var spot by mutableStateOf<Spot>(Spot.Card)
        private set
    private var returnSpot: Spot = Spot.Card

    // The controls above the grid, rather than the plate, are what the screen shows: while one has focus, and while a
    // sheet opened from one covers them. A sheet keeps what was behind it, its chips under its scrim.
    val atControls: Boolean
        get() = spot.isControl || (spot == Spot.InSheet && returnSpot.isControl)

    // The title the plate above the grid shows: the focused card's, once focus has rested on it.
    var resting by mutableStateOf<SampleTitle?>(null)
        private set

    fun restOn(title: SampleTitle) {
        resting = title
    }

    init {
        // Opening, the plate shows the card the viewer left.
        resting = shown.getOrNull(place)
    }

    var mover: GridMover = StandingStill

    // One for each control, so that one can be asked for before it is drawn where it was just brought.
    val cards = titles.associate { it.id to FocusRequester() }
    val chips = Chip.entries.associateWith { FocusRequester() }
    val sortButton = FocusRequester()
    val letters = LETTERS.associateWith { FocusRequester() }
    val sortRows = Sort.entries.associateWith { FocusRequester() }

    // Any time, then each time offered, then the time in use where the offered ones have moved past it.
    val finishRows = List(TIMES_IN_SHEET) { FocusRequester() }

    fun isOn(chip: Chip): Boolean = when (chip) {
        Chip.All -> !filtering
        Chip.NotWatched -> Toggle.NotWatched in toggles
        Chip.InProgress -> Toggle.InProgress in toggles
        Chip.FinishBy -> tonight.finishBy != null
    }

    // Up from the grid: the first filter in use, or All.
    fun focusFilters() {
        focusChip(Chip.entries.drop(1).firstOrNull(::isOn) ?: Chip.All)
    }

    // A control above the grid, brought back first where it scrolls away at large text.
    fun focusChip(chip: Chip) = focusControl(chips.getValue(chip))

    private fun focusControl(control: FocusRequester) {
        mover.showControls()
        control.requestFocus()
    }

    fun focused(at: Spot) {
        spot = at
        if (at == Spot.Index || at == Spot.InSheet) return
        returnSpot = at
    }

    fun focusedCard(index: Int) {
        place = index
        focused(Spot.Card)
    }

    // Opening the screen or its tab: the card the viewer left, or All with nothing to show.
    fun focusPlace() {
        if (shown.isEmpty()) return focusChip(Chip.All)
        focusCard(place)
    }

    // Down from the top bar: what had focus last.
    fun focusLast() {
        when (val last = returnSpot) {
            Spot.Card -> focusPlace()
            is Spot.Filter -> focusChip(last.chip)
            Spot.SortButton -> focusControl(sortButton)
            Spot.Index, Spot.InSheet -> focusPlace()
        }
    }

    // Down from the quick filters: the card last focused, else the first.
    fun focusCard(index: Int) {
        if (shown.isEmpty()) return
        val at = index.coerceIn(0, shown.lastIndex)
        mover.showTitle(at)
        cards.getValue(shown[at].id).requestFocus()
    }

    // Answers whether Back stays on this screen: from a sheet, the controls or the letters, it returns to the grid.
    fun back(): Boolean {
        if (spot == Spot.InSheet) {
            closeSheet()
            return true
        }
        if (spot == Spot.Card || shown.isEmpty()) return false
        focusCard(place)
        return true
    }

    fun choose(chip: Chip) {
        when (chip) {
            Chip.All -> filter(emptySet(), finishBy = null)
            Chip.NotWatched -> filter(toggles.flip(Toggle.NotWatched), tonight.finishBy)
            Chip.InProgress -> filter(toggles.flip(Toggle.InProgress), tonight.finishBy)
            Chip.FinishBy -> openSheet(Sheet.FinishBy)
        }
    }

    // A changed list starts again at its first card. Focus stays on the filter, unless nothing is left: then All.
    private fun filter(chosen: Set<Toggle>, finishBy: Long?) {
        if (chosen == toggles && finishBy == tonight.finishBy) return
        toggles = chosen
        tonight.finishBy = finishBy
        startAgain()
        if (shown.isEmpty()) focusChip(Chip.All)
    }

    private fun startAgain() {
        switchedFor = null
        place = 0
        mover.showTitle(0)
    }

    fun openSheet(which: Sheet) {
        sheet = which
        sheetOpening().requestFocus()
    }

    // A list of choices opens on the one in use.
    private fun sheetOpening(): FocusRequester {
        if (sheet == Sheet.Sort) return sortRows.getValue(sort)
        val chosen = tonight.finishBy ?: return finishRows.first()
        return finishRows[tonight.times.indexOf(chosen) + 1]
    }

    // Back from a sheet changes nothing: focus returns to what opened it. The sheet closes first, so that focus may
    // leave it.
    fun closeSheet() {
        val closing = sheet ?: return
        sheet = null
        when (closing) {
            Sheet.Sort -> focusControl(sortButton)
            Sheet.FinishBy -> focusChip(Chip.FinishBy)
        }
    }

    // Sort applies, and focus goes to the first card.
    fun chooseSort(chosen: Sort) {
        sort = chosen
        sheet = null
        startAgain()
        focusPlace()
    }

    // Choosing a time closes the sheet on Finish by. `time` is null for any time.
    fun chooseFinishBy(time: Long?) {
        if (time != tonight.finishBy) {
            tonight.finishBy = time
            startAgain()
        }
        closeSheet()
        if (shown.isEmpty()) focusChip(Chip.All)
    }

    // Right from the end of a row: the focused title's letter in a title order, else the first with titles.
    fun indexEntry(): FocusRequester? {
        val letter = currentLetter ?: LETTERS.firstOrNull { it in letterStarts } ?: return null
        return letters.getValue(letter)
    }

    // In a title order the grid follows the letters.
    fun focusedLetter(letter: Char) {
        focused(Spot.Index)
        indexLetter = letter
        if (!sort.byTitle) return
        letterStarts[letter]?.let(mover::previewTitle)
    }

    // Up and Down move between the letters that have titles, and stop at the ends.
    fun moveInIndex(step: Int) {
        val letter = indexLetter ?: return
        val withTitles = LETTERS.filter { it in letterStarts }
        val next = withTitles.getOrNull(withTitles.indexOf(letter) + step) ?: return
        letters.getValue(next).requestFocus()
    }

    // At large text, where the letters fold into columns, Right and Left move along a row of the fold: to that row's
    // letter in the next column with titles, or the nearest one with titles there, the earlier on a tie. Left from the
    // first column leaves, as Left does in one column.
    fun moveAcrossIndex(columns: List<List<Char>>, step: Int) {
        val letter = indexLetter ?: return
        val from = columns.indexOfFirst { letter in it }
        val row = columns[from].indexOf(letter)
        val landing = generateSequence(from + step) { it + step }
            .takeWhile { it in columns.indices }
            .firstNotNullOfOrNull { nearestWithTitles(columns[it], row) }
        if (landing != null) {
            letters.getValue(landing).requestFocus()
            return
        }
        if (step < 0) leaveIndex()
    }

    private fun nearestWithTitles(column: List<Char>, row: Int): Char? = column.withIndex()
        .filter { it.value in letterStarts }
        .minByOrNull { abs(it.index - row) }
        ?.value

    // Choosing a letter focuses its first title, first switching to title order where the list is in another.
    fun chooseLetter(letter: Char) {
        if (!sort.byTitle) {
            sort = Sort.TitleAscending
            switchedFor = letter
        }
        val first = letterStarts[letter] ?: return
        focusCard(first)
    }

    // Left from the letters: in a title order it chooses, as Select does; in another it returns to the card left, as
    // Back does, so a press that only meant to leave never changes the order.
    fun leaveIndex() {
        val letter = indexLetter
        if (sort.byTitle && letter != null) return chooseLetter(letter)
        focusCard(place)
    }

    // The clock moved on: a title that no longer fits by the chosen time goes. A focused card that stays keeps
    // focus; one that went gives it to the card in its place.
    fun keepPlace(before: List<SampleTitle>) {
        val left = before.getOrNull(place)?.id
        val kept = shown.indexOfFirst { it.id == left }
        place = if (kept >= 0) kept else place.coerceIn(0, (shown.size - 1).coerceAtLeast(0))
        if (spot != Spot.Card) return
        if (shown.isEmpty()) return focusChip(Chip.All)
        focusCard(place)
    }

    companion object {
        private const val TIMES_IN_SHEET = 7

        // shortcut: the order and filters are kept while Octave is open, as saved screen state, not on the device
        // across a restart as the design asks; store them once a server's lists replace the sample.
        fun saver(collection: Collection, titles: List<SampleTitle>, tonight: Tonight): Saver<GridState, List<Int>> = Saver(
            save = { grid ->
                listOf(grid.place, grid.sort.ordinal) + Toggle.entries.map { if (it in grid.toggles) 1 else 0 }
            },
            restore = { saved ->
                val toggles = Toggle.entries.filterIndexed { index, _ -> saved[2 + index] == 1 }.toSet()
                GridState(collection, titles, tonight, Sort.entries[saved[1]], toggles, saved[0])
            },
        )
    }
}

private fun Set<Toggle>.flip(toggle: Toggle): Set<Toggle> = if (toggle in this) this - toggle else this + toggle
