package dev.octave.tv.grid

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import kotlinx.coroutines.flow.filter
import java.util.Locale
import kotlin.math.abs
import dev.octave.design.R as SharedR

// The two ways into your library.
internal enum class Collection(@StringRes val heading: Int, @StringRes val countWords: Int) {
    Films(SharedR.string.heading_films, SharedR.string.format_film_count),
    Shows(SharedR.string.heading_shows, SharedR.string.format_show_count),
}

// Where focus is on the screen. The index, the sheet and the sort line each return to the grid.
internal sealed interface Spot {
    data object Card : Spot

    data object SortButton : Spot

    data object Index : Spot

    data object InSheet : Spot
}

// How the screen brings a row into view, set by the screen as it is drawn.
internal interface GridMover {
    // The row holding this title, where the focused row sits, laid out at once so its card can take focus.
    fun showTitle(index: Int)

    // The row holding this title, scrolled to while focus is in the letters.
    fun previewTitle(index: Int)

    // What sits above the grid, which scrolls away at large text.
    fun showControls()

    // True when the row holding this title is already laid out on screen.
    fun isTitleVisible(index: Int): Boolean = false
}

private object StandingStill : GridMover {
    override fun showTitle(index: Int) = Unit

    override fun previewTitle(index: Int) = Unit

    override fun showControls() = Unit
}

// One grid's order and the card the viewer left, kept while the grid is away. `titles` is newest added first.
internal class GridState(
    val collection: Collection,
    val titles: List<SampleTitle>,
    sort: Sort = Sort.TitleAscending,
    place: Int = 0,
) {
    var sort by mutableStateOf(sort)
        private set

    // The focused card's place in the list as shown, or the card left.
    var place by mutableIntStateOf(place)
        private set

    // Whether the list of orders is open, and where the pill that opens it sits, for the menu to hang under it.
    var sortOpen by mutableStateOf(false)
        private set
    var sortPill by mutableStateOf<Rect?>(null)
        private set

    // The letter focus is on in the index.
    var indexLetter by mutableStateOf<Char?>(null)
        private set

    val shown: List<SampleTitle> by derivedStateOf {
        browse(titles, this.sort, Locale.getDefault())
    }
    val letterStarts: Map<Char, Int> by derivedStateOf { letterStarts(shown) }
    val letterCounts: Map<Char, Int> by derivedStateOf { letterCounts(shown) }

    val letterHold = LetterHoldController()

    // The rose letter: the held letter while stepping, otherwise the focused card's, while the list is in a title order.
    val currentLetter: Char? by derivedStateOf {
        if (!this.sort.byTitle) return@derivedStateOf null
        letterHold.shownLetter?.letter ?: shown.getOrNull(this.place)?.let { letterOf(it.title) }
    }

    // Where focus is now, and where Right from the rail returns to.
    var spot by mutableStateOf<Spot>(Spot.Card)
        private set
    private var returnSpot: Spot = Spot.Card

    // The title the plate above the grid shows: the focused card's, once focus has rested on it.
    var resting by mutableStateOf<SampleTitle?>(null)
        private set

    // Whether a wide picture is drawn behind the closed side menu on this grid.
    var showsPicture by mutableStateOf(false)

    fun restOn(title: SampleTitle) {
        resting = title
    }

    init {
        // Opening, the plate shows the card the viewer left.
        resting = shown.getOrNull(place)
    }

    var mover: GridMover = StandingStill

    // One for each card and control, so that one can be asked for before it is drawn where it was just brought.
    val cards = titles.associate { it.id to FocusRequester() }
    val sortButton = FocusRequester()
    val letters = LETTERS.associateWith { FocusRequester() }
    val sortRows = Sort.entries.associateWith { FocusRequester() }

    // Up from the grid: the sort line, brought back first where it scrolls away at large text.
    fun focusLine() {
        mover.showControls()
        sortButton.requestFocus()
    }

    fun focused(at: Spot) {
        if (at != Spot.Card) letterHold.cancel()
        spot = at
        if (at == Spot.Index || at == Spot.InSheet) return
        returnSpot = at
    }

    fun focusedCard(index: Int) {
        place = index
        letterHold.onCardFocused(index)
        focused(Spot.Card)
    }

    // Opening the screen or its tab: the card the viewer left.
    fun focusPlace() {
        if (shown.isEmpty()) return
        focusCard(place)
    }

    // Right from the rail: what had focus last.
    fun focusLast() {
        when (val last = returnSpot) {
            Spot.Card -> focusPlace()
            Spot.SortButton -> focusLine()
            Spot.Index, Spot.InSheet -> focusPlace()
        }
    }

    // Down from the sort line: the card last focused, else the first.
    fun focusCard(index: Int) {
        if (shown.isEmpty()) return
        val at = index.coerceIn(0, shown.lastIndex)
        mover.showTitle(at)
        cards.getValue(shown[at].id).requestFocus()
    }

    // Moves to a letter's first title during a hold, jumping with reduced motion or when the row is not yet composed.
    fun focusCardFromHold(index: Int, reducedMotion: Boolean) {
        if (shown.isEmpty()) return
        val at = index.coerceIn(0, shown.lastIndex)
        if (reducedMotion || !mover.isTitleVisible(at)) {
            mover.showTitle(at)
        }
        cards.getValue(shown[at].id).requestFocus()
    }

    // Advances one letter step while holding Up or Down. With a screen reader on, leaves real focus until release so
    // intermediate titles are not read aloud.
    fun stepLetterByHold(
        direction: Int,
        columns: Int,
        reducedMotion: Boolean,
        screenReader: Boolean,
    ): Pair<HeldLetter, Int>? {
        if (!sort.byTitle) return null
        val target = nextLetterByHold(shown, letterStarts, place, direction, columns) ?: return null
        val letter = letterOf(shown[target].title)
        val count = letterCounts[letter] ?: return null
        if (screenReader) {
            place = target
            if (reducedMotion) mover.showTitle(target) else mover.previewTitle(target)
        } else {
            focusCardFromHold(target, reducedMotion)
        }
        return HeldLetter(letter, count) to target
    }

    // Moves one letter per press of Rewind or Fast-forward in a title order, showing the letter and count above the grid.
    fun stepLetterByMediaKey(
        direction: Int,
        reducedMotion: Boolean,
        screenReader: Boolean,
    ): Boolean {
        if (!sort.byTitle) return false
        val target = nextLetterByMediaKey(shown, letterStarts, place, direction) ?: return true
        val letter = letterOf(shown[target].title)
        val count = letterCounts[letter] ?: return true
        letterHold.showMediaStep(HeldLetter(letter, count), target, deferFocus = screenReader)
        if (screenReader) {
            place = target
            if (reducedMotion) mover.showTitle(target) else mover.previewTitle(target)
        } else {
            focusCardFromHold(target, reducedMotion)
        }
        return true
    }

    // Answers whether Back stays on this screen: from the sheet, the sort line or the letters, it returns to the grid.
    fun back(): Boolean {
        if (spot == Spot.InSheet) {
            closeSheet()
            return true
        }
        if (spot == Spot.Card || shown.isEmpty()) return false
        focusCard(place)
        return true
    }

    fun pillAt(bounds: Rect) {
        sortPill = bounds
    }

    fun openSheet() {
        sortOpen = true
        sortRows.getValue(sort).requestFocus()
    }

    // Back from the sheet changes nothing: focus returns to the line that opened it. The sheet closes first, so that
    // focus may leave it.
    fun closeSheet() {
        sortOpen = false
        mover.showControls()
        sortButton.requestFocus()
    }

    // Sort applies, and focus goes to the first card.
    // The order applies at once, the menu closes, and focus returns to the pill that opened it, as the Designer rules
    // for a TV menu.
    fun chooseSort(chosen: Sort) {
        letterHold.cancel()
        sort = chosen
        sortOpen = false
        place = 0
        mover.showTitle(0)
        focused(Spot.SortButton)
        sortButton.requestFocus()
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
        if (!sort.byTitle) sort = Sort.TitleAscending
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

    companion object {
        // While Octave is open the order is kept as saved screen state; across a restart, on the device (rememberGrid).
        fun saver(collection: Collection, titles: List<SampleTitle>): Saver<GridState, List<Int>> = Saver(
            save = { grid -> listOf(grid.place, grid.sort.ordinal) },
            restore = { saved -> GridState(collection, titles, Sort.entries[saved[1]], saved[0]) },
        )
    }
}

// A collection's grid once its titles have come, and there are some: it opens in the order kept on this device, and
// each order chosen is kept for the next time Octave opens.
@Composable
internal fun rememberGrid(
    collection: Collection,
    titles: List<SampleTitle>?,
    kept: () -> KeptChoices,
    store: KeptSettings,
): GridState? {
    val shown = titles?.takeIf { it.isNotEmpty() } ?: return null
    val grid = rememberSaveable(shown, saver = GridState.saver(collection, shown)) {
        GridState(collection, shown, kept().sortOf(collection))
    }
    // Watched, not read as the screen is drawn: an order chosen redraws only the grid.
    LaunchedEffect(grid) {
        snapshotFlow { grid.sort }
            .filter { it != kept().sortOf(collection) }
            .collect { store.keepSort(collection, it) }
    }
    return grid
}
