package dev.octave.tv.grid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TitleList
import dev.octave.tv.library.readyValue
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import kotlinx.coroutines.flow.filter
import java.util.Locale
import kotlin.math.abs

// One grid's order, the card the viewer left and the control they used last, kept while the grid is away and as its
// filters change the titles in `list`, which are newest added first.
internal class GridState(
    val collection: Collection,
    val list: TitleList,
    sort: Sort = Sort.TitleAscending,
    place: Int = 0,
) {
    var sort by mutableStateOf(sort)
        private set

    // The focused card's place in the list as shown, or the card left.
    var place by mutableIntStateOf(place)
        private set

    // The pill whose menu is open, and where each pill sits, for its menu to hang under it.
    var openMenu by mutableStateOf<Pill?>(null)
        private set
    private val pillBounds = mutableStateMapOf<Pill, Rect>()

    // The letter focus is on in the index.
    var indexLetter by mutableStateOf<Char?>(null)
        private set

    val shown: List<SampleTitle> by derivedStateOf {
        browse(list.titles.readyValue().orEmpty(), this.sort, Locale.getDefault())
    }
    val isLoading: Boolean get() = list.titles == Loaded.Loading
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

    // The pill focus was on last, which Up from the grid returns to.
    private var lastPill = Pill.NotWatched

    // Whether the first title takes focus as it comes: Down was pressed while there was none yet.
    private var firstTitleTakesFocus = false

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

    // One for each card and control, so that one can be asked for before it is drawn where it was just brought. A
    // card's outlives the filters that hide it: its row may be drawn once more before it goes.
    private val cards = mutableMapOf<String, FocusRequester>()
    val pills = Pill.entries.associateWith { FocusRequester() }
    val action = FocusRequester()
    val letters = LETTERS.associateWith { FocusRequester() }
    val sortRows = Sort.entries.associateWith { FocusRequester() }

    fun card(id: String): FocusRequester = cards.getOrPut(id) { FocusRequester() }

    // Up from the grid: the line of controls, brought back first where it scrolls away at large text.
    fun focusLine() {
        mover.showControls()
        pills.getValue(lastPill).requestFocus()
    }

    fun focused(at: Spot) {
        if (at != Spot.Card) letterHold.cancel()
        firstTitleTakesFocus = false
        spot = at
        if (at == Spot.Index || at == Spot.InMenu) return
        returnSpot = at
    }

    fun focusedPill(pill: Pill) {
        lastPill = pill
        focused(Spot.Line)
    }

    fun focusedCard(index: Int) {
        place = index
        letterHold.onCardFocused(index)
        focused(Spot.Card)
    }

    // Opening the screen or its tab: the card the viewer left, or the controls where the filters show none.
    fun focusPlace() {
        if (shown.isEmpty()) return focusLine()
        focusCard(place)
    }

    // Right from the rail: what had focus last.
    fun focusLast() {
        when (returnSpot) {
            Spot.Line -> focusLine()
            Spot.Action -> if (offersAction) action.requestFocus() else focusPlace()
            Spot.Card, Spot.Index, Spot.InMenu -> focusPlace()
        }
    }

    // Whether words and a button stand where the titles would: the filters left none, or they couldn't be loaded.
    private val offersAction: Boolean get() = !isLoading && shown.isEmpty()

    // The pill beside this one, or none past the line's ends. Genre is missing where no genres are known.
    fun pillBeside(pill: Pill, step: Int): Pill? {
        val standing = Pill.entries.filter { it != Pill.Genre || list.genres.isNotEmpty() }
        return standing.getOrNull(standing.indexOf(pill) + step)
    }

    // Down from the line: the card last focused, else the button under the words in its place. While the titles load
    // the press waits for the first of them.
    fun leaveLineDown() {
        if (isLoading) {
            firstTitleTakesFocus = true
            return
        }
        if (offersAction) action.requestFocus() else focusCard(place)
    }

    // Up from the line goes nowhere, but takes back a Down that still waits.
    fun stayInLine() {
        firstTitleTakesFocus = false
    }

    fun focusCard(index: Int) {
        if (shown.isEmpty()) return
        val at = index.coerceIn(0, shown.lastIndex)
        mover.showTitle(at)
        card(shown[at].id).requestFocus()
    }

    // Moves to a letter's first title during a hold, jumping with reduced motion or when the row is not yet composed.
    fun focusCardFromHold(index: Int, reducedMotion: Boolean) {
        if (shown.isEmpty()) return
        val at = index.coerceIn(0, shown.lastIndex)
        if (reducedMotion || !mover.isTitleVisible(at)) {
            mover.showTitle(at)
        }
        card(shown[at].id).requestFocus()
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

    // Answers whether Back stays on this screen: from a menu, the line or the letters, it returns to the grid.
    fun back(): Boolean {
        if (spot == Spot.InMenu) {
            closeMenu()
            return true
        }
        if (spot == Spot.Card || shown.isEmpty()) return false
        focusCard(place)
        return true
    }

    fun pillAt(pill: Pill, bounds: Rect) {
        pillBounds[pill] = bounds
    }

    fun boundsOf(pill: Pill): Rect? = pillBounds[pill]

    fun openSort() {
        openMenu = Pill.Sort
        sortRows.getValue(sort).requestFocus()
    }

    // The genres' menu takes focus itself, once it is drawn.
    fun openGenres() {
        firstTitleTakesFocus = false
        openMenu = Pill.Genre
    }

    // Back from a menu changes nothing: focus returns to the pill that opened it. The menu closes first, so that
    // focus may leave it.
    fun closeMenu() {
        val opener = openMenu ?: return
        openMenu = null
        mover.showControls()
        pills.getValue(opener).requestFocus()
    }

    // The order applies at once, the menu closes, and focus returns to the pill that opened it, as the Designer rules
    // for a TV menu.
    fun chooseSort(chosen: Sort) {
        letterHold.cancel()
        sort = chosen
        place = 0
        mover.showTitle(0)
        closeMenu()
    }

    fun chooseGenre(genre: String?) {
        closeMenu()
        if (genre != list.filters.genre) narrow(list.filters.copy(genre = genre))
    }

    fun toggleNotWatched() = narrow(list.filters.copy(notWatched = !list.filters.notWatched))

    // Show all films turns both filters off. Its button goes with the words, so focus waits on the line for the titles.
    fun showAll() {
        focusLine()
        narrow(ListFilters())
        firstTitleTakesFocus = true
    }

    // Try again, under a list that couldn't be loaded.
    fun retry() {
        focusLine()
        list.load()
        firstTitleTakesFocus = true
    }

    // The list starts again from its top; focus stays where it is.
    private fun narrow(filters: ListFilters) {
        letterHold.cancel()
        firstTitleTakesFocus = false
        place = 0
        resting = null
        mover.showTitle(0)
        list.filter(filters)
    }

    // The titles, or a refusal, have come: a Down that waited goes on to the first title, and Try again takes focus
    // unless a menu has it. Where the filters leave nothing, focus stays on the one just used.
    fun answered(takesFocus: () -> Boolean) {
        val waited = firstTitleTakesFocus
        firstTitleTakesFocus = false
        if (openMenu != null) return
        when (list.titles) {
            Loaded.Loading -> return
            is Loaded.Problem -> if (takesFocus()) action.requestFocus()
            is Loaded.Ready -> if (waited && shown.isNotEmpty() && takesFocus()) focusCard(0)
        }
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
        // The filters are not kept, nor is a place in the titles they left.
        fun saver(collection: Collection, list: TitleList): Saver<GridState, List<Int>> = Saver(
            save = { grid -> listOf(if (list.filters.any) 0 else grid.place, grid.sort.ordinal) },
            restore = { saved -> GridState(collection, list, Sort.entries[saved[1]], saved[0]) },
        )
    }
}

// A collection's grid once its titles have come, and there are some: it opens in the order kept on this device, and
// each order chosen is kept for the next time Octave opens. It stays as its filters change, whatever they leave.
@Composable
internal fun rememberGrid(
    collection: Collection,
    list: TitleList,
    kept: () -> KeptChoices,
    store: KeptSettings,
): GridState? {
    if (!list.hasTitles) return null
    val grid = rememberSaveable(list, saver = GridState.saver(collection, list)) {
        GridState(collection, list, kept().sortOf(collection))
    }
    // Watched, not read as the screen is drawn: an order chosen redraws only the grid.
    LaunchedEffect(grid) {
        snapshotFlow { grid.sort }
            .filter { it != kept().sortOf(collection) }
            .collect { store.keepSort(collection, it) }
    }
    return grid
}
