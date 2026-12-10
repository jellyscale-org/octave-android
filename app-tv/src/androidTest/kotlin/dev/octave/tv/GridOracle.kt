package dev.octave.tv

import android.view.KeyEvent

// What a viewer expects to have focus on Films and Shows. Written from the intended behaviour (screen 02 and the TV
// supplement's focus rules) with its own copy of the titles, what has been watched, the orders and the sizes: it
// shares nothing with the app. The gate never chooses a time in Finish by: when a title ends depends on the clock.
private const val COLUMNS = 7

// In dp.
private const val POSTER_WIDTH = 104
private const val POSTER_HEIGHT = 156
private const val CHIP_HEIGHT = 32
private const val ROW_HEIGHT = 36
private const val LETTER_WIDTH = 20

private const val ALL = 0
private const val NOT_WATCHED = 1
private const val IN_PROGRESS = 2
private const val FINISH_BY = 3
private val CHIPS = listOf("All", "Not watched yet", "In progress", "Finish by: any time")

private val ORDERS = listOf("Title, A to Z", "Title, Z to A", "Newest added", "Oldest added")
private const val TITLE_ASCENDING = 0
private const val TIMES_OFFERED = 5

private val LETTERS = listOf('#') + ('A'..'Z')

// A grid's titles: by title, newest added first, and what the viewer has started and watched.
internal class Library(
    val byTitle: List<String>,
    val newest: List<String>,
    val inProgress: Set<String>,
    val watched: Set<String>,
)

internal val FILM_LIBRARY = Library(
    byTitle = listOf(
        "Bumper Cars", "The Cartographer’s Daughter", "Copper Sky", "East of the Orchard", "The Glass Sea",
        "Glasshouse", "Grandad’s 80th", "Hum", "Ironwood", "Juniper Switchboard", "Kite Season at Orrin Bay",
        "Lantern Ferry", "The Long Quiet", "Low Tide at Marrow Bay", "Midnight Laundromat", "Moth and Meridian",
        "Neon Allotment", "Nine Winters North", "Orchard Under Glass", "Paper Lanterns", "Pebble Arithmetic",
        "Picnic Weather", "Quiet Ledger Street", "Rust Valley Lullaby", "Salt Road Postcards", "Seventh Tide",
        "Slate and Saffron", "Snow Day", "Sunday League", "Tape 7", "Tidewater Hymn", "The Tin Observatory",
        "The Unabridged and Complete Account of the Winter the Harbour Clock Ran Backwards", "Under the Pylons",
        "Velvet Static", "A Weathervane for Ida", "Winter Allotment", "Yarrow Station", "潮見坂の郵便番号",
    ),
    newest = listOf(
        "The Long Quiet", "East of the Orchard", "Paper Lanterns", "Hum", "Copper Sky", "Midnight Laundromat",
        "Low Tide at Marrow Bay", "The Cartographer’s Daughter", "Ironwood", "Tape 7", "Snow Day", "The Glass Sea",
        "Picnic Weather", "Bumper Cars", "Sunday League", "Grandad’s 80th", "Glasshouse", "Nine Winters North",
        "Velvet Static", "Winter Allotment", "潮見坂の郵便番号", "Juniper Switchboard", "Rust Valley Lullaby",
        "The Unabridged and Complete Account of the Winter the Harbour Clock Ran Backwards", "Under the Pylons",
        "Kite Season at Orrin Bay", "Orchard Under Glass", "Tidewater Hymn", "Lantern Ferry", "Neon Allotment",
        "Slate and Saffron", "Seventh Tide", "Pebble Arithmetic", "Quiet Ledger Street", "Salt Road Postcards",
        "The Tin Observatory", "Moth and Meridian", "A Weathervane for Ida", "Yarrow Station",
    ),
    inProgress = setOf("Glasshouse", "Nine Winters North", "Rust Valley Lullaby", "Velvet Static"),
    watched = setOf("Ironwood", "Tape 7", "Slate and Saffron", "Seventh Tide", "Moth and Meridian"),
)

internal val SHOW_LIBRARY = Library(
    byTitle = listOf(
        "Atlas of Small Things", "Crumb", "Fieldwork", "Harbour Lights", "Ink and Estuary", "Kettle Hill Dispatch",
        "The Lamplighters’ Union", "Low Orbit Café", "Marrow Point", "Mill Pond Nocturne", "Night Bus to Calder End",
        "Orrery Lane", "Parcel Office Twelve", "Pip and the Paper Boats", "The Quarry Supper Club",
        "Rooftop Beekeepers of Elm Parade", "Saltmarsh Radio", "Signal Fires", "Sixpenny Observatory",
        "Thistle and Tram", "The Tideline Choir", "Umber Vale Surgery", "The Understudies", "Verdigris Row",
        "Wintering Hands", "A Year on Skerry Street", "Zinc Roof Diaries",
    ),
    newest = listOf(
        "The Understudies", "Atlas of Small Things", "Fieldwork", "Pip and the Paper Boats", "Crumb",
        "Saltmarsh Radio", "Signal Fires", "Harbour Lights", "Low Orbit Café", "Kettle Hill Dispatch",
        "Verdigris Row", "Night Bus to Calder End", "Thistle and Tram", "Orrery Lane", "Ink and Estuary",
        "Rooftop Beekeepers of Elm Parade", "Umber Vale Surgery", "The Lamplighters’ Union", "Zinc Roof Diaries",
        "Sixpenny Observatory", "The Quarry Supper Club", "Parcel Office Twelve", "The Tideline Choir",
        "A Year on Skerry Street", "Mill Pond Nocturne", "Marrow Point", "Wintering Hands",
    ),
    inProgress = setOf("Fieldwork", "Saltmarsh Radio", "Signal Fires", "Harbour Lights"),
    watched = setOf("Crumb", "Marrow Point", "Wintering Hands"),
)

// Leading articles are ignored; anything not A to Z files under #.
private fun letterOf(title: String): Char {
    val first = title.replaceFirst(Regex("^(The|A|An) "), "").first().uppercaseChar()
    if (first in 'A'..'Z') return first
    return '#'
}

private sealed interface Spot {
    data object Card : Spot

    data class Chip(val index: Int) : Spot

    data object SortButton : Spot

    data class Letter(val letter: Char) : Spot

    data class SortRow(val order: Int) : Spot

    // 0 is Any time; then each time offered.
    data class TimeRow(val row: Int) : Spot
}

// One grid keeps its order, filters, card and last focus while the viewer is elsewhere.
// `onOpen` is told the title whose page Select opens.
internal class GridOracle(private val library: Library, private val onOpen: (String) -> Unit) {
    private var sort = TITLE_ASCENDING
    private var notWatched = false
    private var inProgress = false
    private var place = 0
    private var spot: Spot = Spot.Card
    private var returnSpot: Spot = Spot.Card

    private val shown: List<String>
        get() {
            val ordered = when (sort) {
                0 -> library.byTitle
                1 -> library.byTitle.asReversed()
                2 -> library.newest
                else -> library.newest.asReversed()
            }
            return ordered.filter { title ->
                (!notWatched || title !in library.watched) && (!inProgress || title in library.inProgress)
            }
        }

    private val byTitle get() = sort < 2
    private val column get() = place % COLUMNS
    private val lastRow get() = shown.lastIndex / COLUMNS
    private val lettersWithTitles get() = LETTERS.filter { letter -> shown.any { letterOf(it) == letter } }

    val expected: Expected
        get() = when (val at = spot) {
            Spot.Card -> Expected.Card(shown[place], POSTER_WIDTH, POSTER_HEIGHT)
            is Spot.Chip -> Expected.Control(CHIPS[at.index], height = CHIP_HEIGHT)
            Spot.SortButton -> Expected.Control("Sort: ${ORDERS[sort]}", height = CHIP_HEIGHT)
            is Spot.Letter -> Expected.Control("Jump to ${at.letter}", width = LETTER_WIDTH)
            is Spot.SortRow -> Expected.Control(ORDERS[at.order], height = ROW_HEIGHT)
            is Spot.TimeRow -> if (at.row == 0) Expected.Control("Any time", height = ROW_HEIGHT) else Expected.TimeRow(at.row)
        }

    // Select would choose a time, or open a page the gate holds no copy of: it does neither.
    val maySelect: Boolean
        get() = when (val at = spot) {
            is Spot.TimeRow -> at.row == 0
            Spot.Card -> shown[place] in PAGES
            else -> true
        }

    // Keys that move focus or change the screen, so checked taps mostly do something.
    val movingKeys: List<Int>
        get() = buildList {
            add(KeyEvent.KEYCODE_DPAD_LEFT)
            add(KeyEvent.KEYCODE_DPAD_RIGHT)
            add(KeyEvent.KEYCODE_DPAD_UP)
            add(KeyEvent.KEYCODE_DPAD_DOWN)
            add(KeyEvent.KEYCODE_BACK)
            if (maySelect) add(KeyEvent.KEYCODE_DPAD_CENTER)
        }

    // Opening the grid from its tab: the card left, or All with nothing to show.
    fun open() {
        spot = if (shown.isEmpty()) Spot.Chip(ALL) else Spot.Card
        remember()
    }

    // Down from the top bar: what had focus last.
    fun enterFromBar() {
        spot = returnSpot
        if (spot == Spot.Card && shown.isEmpty()) spot = Spot.Chip(ALL)
        remember()
    }

    // Answers whether the press left the screen for the top bar.
    fun press(key: Int): Boolean {
        val leaves = when (val at = spot) {
            Spot.Card -> pressOnCard(key)
            is Spot.Chip -> pressOnChip(at.index, key)
            Spot.SortButton -> pressOnSort(key)
            is Spot.Letter -> pressOnLetter(at.letter, key)
            is Spot.SortRow -> pressOnSortRow(at.order, key)
            is Spot.TimeRow -> pressOnTimeRow(at.row, key)
        }
        remember()
        return leaves
    }

    private fun remember() {
        val at = spot
        if (at == Spot.Card || at is Spot.Chip || at == Spot.SortButton) returnSpot = at
    }

    private fun pressOnCard(key: Int): Boolean {
        val row = place / COLUMNS
        val rowEnd = minOf((row + 1) * COLUMNS, shown.size) - 1
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (column > 0) place--
            // Right from the end of a row, a short last row's too, reaches the letters.
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (place == rowEnd) enterLetters() else place++
            // With none straight below, the last card of the next row.
            KeyEvent.KEYCODE_DPAD_DOWN -> if (row < lastRow) place = (place + COLUMNS).coerceAtMost(shown.lastIndex)
            KeyEvent.KEYCODE_DPAD_UP -> if (row == 0) spot = Spot.Chip(firstFilterInUse()) else place -= COLUMNS
            KeyEvent.KEYCODE_BACK -> return true
            KeyEvent.KEYCODE_DPAD_CENTER -> onOpen(shown[place])
        }
        return false
    }

    private fun firstFilterInUse(): Int = when {
        notWatched -> NOT_WATCHED
        inProgress -> IN_PROGRESS
        else -> ALL
    }

    // Sort is the line's last stop, so Right from the last filter reaches it, and Up leaves the line for the bar.
    private fun pressOnChip(index: Int, key: Int): Boolean {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (index > 0) spot = Spot.Chip(index - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (index < CHIPS.lastIndex) spot = Spot.Chip(index + 1) else spot = Spot.SortButton
            }
            KeyEvent.KEYCODE_DPAD_UP -> return true
            KeyEvent.KEYCODE_DPAD_DOWN -> if (shown.isNotEmpty()) spot = Spot.Card
            KeyEvent.KEYCODE_DPAD_CENTER -> choose(index)
            KeyEvent.KEYCODE_BACK -> return backToGrid()
        }
        return false
    }

    // A filter applies at once and the list starts again at its first card; focus stays on the filter.
    private fun choose(chip: Int) {
        when (chip) {
            ALL -> {
                if (!notWatched && !inProgress) return
                notWatched = false
                inProgress = false
            }
            NOT_WATCHED -> notWatched = !notWatched
            IN_PROGRESS -> inProgress = !inProgress
            FINISH_BY -> {
                spot = Spot.TimeRow(0)
                return
            }
        }
        place = 0
        if (shown.isEmpty()) spot = Spot.Chip(ALL)
    }

    // From the controls, the letters and the sheets, Back returns to the card left; with no card, to the top bar.
    private fun backToGrid(): Boolean {
        if (shown.isEmpty()) return true
        spot = Spot.Card
        return false
    }

    // Sort ends the filter line: Left reaches the last filter, Right goes nowhere, and Up leaves for the bar.
    private fun pressOnSort(key: Int): Boolean {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = Spot.Chip(CHIPS.lastIndex)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (shown.isNotEmpty()) spot = Spot.Card
            KeyEvent.KEYCODE_DPAD_UP -> return true
            KeyEvent.KEYCODE_DPAD_CENTER -> spot = Spot.SortRow(sort)
            KeyEvent.KEYCODE_BACK -> return backToGrid()
        }
        return false
    }

    // The letters open at the current one in a title order, else at the first with titles.
    private fun enterLetters() {
        val current = if (byTitle) letterOf(shown[place]) else lettersWithTitles.first()
        spot = Spot.Letter(current)
    }

    private fun pressOnLetter(letter: Char, key: Int): Boolean {
        val letters = lettersWithTitles
        val at = letters.indexOf(letter)
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> letters.getOrNull(at - 1)?.let { spot = Spot.Letter(it) }
            KeyEvent.KEYCODE_DPAD_DOWN -> letters.getOrNull(at + 1)?.let { spot = Spot.Letter(it) }
            // In another order Left leaves the letters unchanged, as Back does.
            KeyEvent.KEYCODE_DPAD_LEFT -> if (byTitle) chooseLetter(letter) else spot = Spot.Card
            KeyEvent.KEYCODE_DPAD_CENTER -> chooseLetter(letter)
            KeyEvent.KEYCODE_BACK -> spot = Spot.Card
        }
        return false
    }

    // Choosing a letter in another order first switches to title order.
    private fun chooseLetter(letter: Char) {
        if (!byTitle) sort = TITLE_ASCENDING
        place = shown.indexOfFirst { letterOf(it) == letter }
        spot = Spot.Card
    }

    private fun pressOnSortRow(order: Int, key: Int): Boolean {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> if (order > 0) spot = Spot.SortRow(order - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (order < ORDERS.lastIndex) spot = Spot.SortRow(order + 1)
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                sort = order
                place = 0
                spot = Spot.Card
            }
            KeyEvent.KEYCODE_BACK -> spot = Spot.SortButton
        }
        return false
    }

    private fun pressOnTimeRow(row: Int, key: Int): Boolean {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> if (row > 0) spot = Spot.TimeRow(row - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (row < TIMES_OFFERED) spot = Spot.TimeRow(row + 1)
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                check(row == 0) { "the gate chose a time" }
                spot = Spot.Chip(FINISH_BY)
            }
            KeyEvent.KEYCODE_BACK -> spot = Spot.Chip(FINISH_BY)
        }
        return false
    }
}
