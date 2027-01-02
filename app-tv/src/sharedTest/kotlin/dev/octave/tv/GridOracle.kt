package dev.octave.tv

import android.view.KeyEvent

// What a viewer expects to have focus on Films and Shows. Written from the intended behaviour, with its own
// copy of the titles, what has been watched, the orders and the sizes: it shares nothing with the app.
private const val COLUMNS = 6

// In dp.
private const val POSTER_WIDTH = 120
private const val POSTER_HEIGHT = 180
private const val PILL_HEIGHT = 28
private const val ROW_HEIGHT = 36
private const val LETTER_WIDTH = 20

private val ORDERS = listOf("Title, A to Z", "Title, Z to A", "Newest added", "Oldest added")
private const val TITLE_ASCENDING = 0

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

    data object NotWatchedButton : Spot

    data object SortButton : Spot

    data class Letter(val letter: Char) : Spot

    data class SortRow(val order: Int) : Spot
}

// One grid keeps its order, filters, card and last focus while the viewer is elsewhere.
// `onOpen` is told the title whose page Select opens.
internal class GridOracle(private val library: Library, private val onOpen: (String) -> Unit) {
    // The order is kept on the device, so it lasts from one run to the next. The gate starts from cleared app data, in
    // title order.
    private var sort: Int
        get() = keptSorts[library] ?: TITLE_ASCENDING
        set(order) {
            keptSorts[library] = order
        }
    private var notWatched = false
    private var place = 0
    private var lastInLine: Spot = Spot.NotWatchedButton
    private var spot: Spot = Spot.Card
    private var returnSpot: Spot = Spot.Card

    private val shown: List<String>
        get() = inOrder.filterNot { notWatched && it in library.watched }

    private val inOrder: List<String>
        get() = when (sort) {
            0 -> library.byTitle
            1 -> library.byTitle.asReversed()
            2 -> library.newest
            else -> library.newest.asReversed()
        }

    private val byTitle get() = sort < 2
    private val column get() = place % COLUMNS
    private val lastRow get() = shown.lastIndex / COLUMNS
    private val lettersWithTitles get() = LETTERS.filter { letter -> shown.any { letterOf(it) == letter } }

    val expected: Expected
        get() = when (val at = spot) {
            Spot.Card -> Expected.Card(shown[place], POSTER_WIDTH, POSTER_HEIGHT, captioned = false)
            Spot.NotWatchedButton -> Expected.Control("Not watched yet", height = PILL_HEIGHT)
            Spot.SortButton -> Expected.Control("Sort: ${ORDERS[sort]}", height = PILL_HEIGHT)
            is Spot.Letter -> Expected.Control("Jump to ${at.letter}", width = LETTER_WIDTH)
            is Spot.SortRow -> Expected.Control(ORDERS[at.order], height = ROW_HEIGHT)
        }

    // Select would open a page the gate holds no copy of: it does not. Select on a letter or on a sort row moves focus
    // to a card, so Select twice there opens that card's page, which the gate has a copy of for a few titles only.
    val maySelect: Boolean
        get() = when (spot) {
            Spot.Card -> shown[place] in PAGES
            Spot.NotWatchedButton, Spot.SortButton -> true
            is Spot.Letter, is Spot.SortRow -> false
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

    // Right from the rail: what had focus last.
    fun enterFromRail() {
        spot = returnSpot
        remember()
    }

    // Answers whether the press left the screen for the rail.
    fun press(key: Int): Boolean {
        val leaves = when (val at = spot) {
            Spot.Card -> pressOnCard(key)
            Spot.NotWatchedButton -> pressOnNotWatched(key)
            Spot.SortButton -> pressOnSort(key)
            is Spot.Letter -> pressOnLetter(at.letter, key)
            is Spot.SortRow -> pressOnSortRow(at.order, key)
        }
        remember()
        return leaves
    }

    private fun remember() {
        val at = spot
        if (at is Spot.Letter || at is Spot.SortRow) return
        returnSpot = at
        if (at != Spot.Card) lastInLine = at
    }

    private fun pressOnCard(key: Int): Boolean {
        val row = place / COLUMNS
        val rowEnd = minOf((row + 1) * COLUMNS, shown.size) - 1
        when (key) {
            // Left from the first column reaches the rail.
            KeyEvent.KEYCODE_DPAD_LEFT -> if (column > 0) place-- else return true
            // Right from the end of a row, a short last row's too, reaches the letters.
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (place == rowEnd) enterLetters() else place++
            // With none straight below, the last card of the next row.
            KeyEvent.KEYCODE_DPAD_DOWN -> if (row < lastRow) place = (place + COLUMNS).coerceAtMost(shown.lastIndex)
            KeyEvent.KEYCODE_DPAD_UP -> if (row == 0) spot = lastInLine else place -= COLUMNS
            KeyEvent.KEYCODE_BACK -> return true
            KeyEvent.KEYCODE_DPAD_CENTER -> onOpen(shown[place])
        }
        return false
    }

    // From the sort line, the letters and the sheet, Back returns to the card left.
    private fun backToGrid(): Boolean {
        spot = Spot.Card
        return false
    }

    // Not watched yet starts the line: Left leaves for the rail, and Select hides or shows the watched titles, from
    // the list's top.
    private fun pressOnNotWatched(key: Int): Boolean {
        when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> spot = Spot.SortButton
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = Spot.Card
            KeyEvent.KEYCODE_DPAD_LEFT -> return true
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                notWatched = !notWatched
                place = 0
            }
            KeyEvent.KEYCODE_BACK -> return backToGrid()
        }
        return false
    }

    // Sort ends the line: Up and Right stay on it, Down reaches the card left, Left goes to Not watched yet. The sample
    // library has no genres, so Genre isn't there.
    private fun pressOnSort(key: Int): Boolean {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT -> Unit
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = Spot.Card
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = Spot.NotWatchedButton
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
                // The order applies at once and the menu closes with focus back on the pill.
                sort = order
                place = 0
                spot = Spot.SortButton
            }
            KeyEvent.KEYCODE_BACK -> spot = Spot.SortButton
        }
        return false
    }

    private companion object {
        val keptSorts = mutableMapOf<Library, Int>()
    }
}
