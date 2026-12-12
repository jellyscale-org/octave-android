package dev.octave.tv

import android.view.KeyEvent

// What a viewer expects to have focus, on Home and through the top bar. Written from the intended behaviour, with its own
// copy of the names and sizes: it shares nothing with the app.
// A standalone button lifts to 1.04 with focus.
internal const val LIFT_BUTTON = 1.04f

internal sealed interface Expected {
    val name: String

    // A card is read as its title and then its facts. Its sizes are in dp. A Home or grid card keeps its two lines of
    // words drawn under its picture (`captioned`); an episode card's words are its own.
    data class Card(
        override val name: String,
        val width: Int,
        val pictureHeight: Int,
        val captioned: Boolean = true,
    ) : Expected

    data class Tab(override val name: String) : Expected

    // An episode row, read as its number and title and then its facts, which hold a clock time. It is as tall as its
    // words, and never shorter than `leastHeight` dp.
    data class Row(override val name: String, val leastHeight: Int) : Expected

    // A control drawn smaller than the touch target Android reports it as, centred in it: its drawn size in dp, its
    // width that of what Android reports where none is given. A name that goes on with a clock time is matched by
    // its start (`named`). A bare control's focus room may hang `hangs` dp past the safe area's sides; on the safe
    // edge, `roomEdge` pins where its drawn room starts, so a room a step too far in fails.
    data class Control(
        override val name: String,
        val width: Int? = null,
        // The drawn height in dp, or none where it follows the words' own box.
        val height: Int? = null,
        val named: Naming = Naming.Whole,
        // How far the control lifts with focus (1.04 for a standalone button), or 1 where it does not lift.
        val lift: Float = 1f,
        val hangs: Int = 0,
        val roomEdge: Int? = null,
    ) : Expected

    // A block of words read as one, as tall as its words: the ring round what Android reports. Read by its start.
    data class Block(override val name: String) : Expected

    // A time in the Finish by sheet, the row-th below Any time. Its words depend on the clock.
    data class TimeRow(val row: Int) : Expected {
        override val name = "a time, $row below Any time"
    }

    // The picture of a film playing, with nothing drawn over it: nothing shows focus, by design, and every key acts
    // directly. Read as the film's title.
    data class Picture(override val name: String) : Expected

    data object Account : Expected {
        override val name = "Account"
    }
}

internal enum class Naming { Whole, Start }

private class Row(val width: Int, val pictureHeight: Int, val titles: List<String>)

private val ROWS = listOf(
    // Continue watching: wide cards, without the lead's title, which Home shows above them.
    Row(
        176, 99,
        listOf(
            "Nine Winters North",
            "Glasshouse",
            "Velvet Static",
            "Harbour Lights",
            "Signal Fires",
        ),
    ),
    // Recently added: row posters.
    Row(
        99, 148,
        listOf(
            "The Long Quiet",
            "East of the Orchard",
            "Paper Lanterns",
            "Hum",
            "Copper Sky",
            "Midnight Laundromat",
            "Low Tide at Marrow Bay",
            "The Cartographer’s Daughter",
            "The Understudies",
            "Atlas of Small Things",
            "Ironwood",
            "Fieldwork",
            "Pip and the Paper Boats",
            "Crumb",
            "Tape 7",
            "Snow Day",
            "The Glass Sea",
        ),
    ),
)

// The top bar from left to right. The account button follows the tabs.
private val TABS = listOf("Home", "Films", "Shows", "Search")
private const val HOME = 0
private const val FILMS = 1
private const val SHOWS = 2
private val ACCOUNT = TABS.size

internal class HomeOracle {
    // The lead's two buttons, above the rows.
    private var onLead = true
    private var onDetails = false
    private var inRows = false
    private var row = 0
    private var barStop = HOME
    private var currentTab = HOME

    // Every row keeps its own place.
    private val columns = IntArray(ROWS.size)

    // A film's or show's page, open over the screen it was opened from.
    private var page: PageOracle? = null

    // The player, open over Home from the lead's Resume or a Continue watching card.
    private var player: PlayerOracle? = null

    // Settings, a panel over the tab's screen and the top bar: while it is open, focus stays in it.
    private var settings: SettingsOracle? = null

    private val grids = mapOf(
        FILMS to GridOracle(FILM_LIBRARY, ::openPage),
        SHOWS to GridOracle(SHOW_LIBRARY, ::openPage),
    )
    private val grid get() = grids[currentTab]

    val inBar get() = !inRows && !onLead && settings == null

    // Whether Down from the top bar has somewhere to go.
    val hasContent get() = currentTab == HOME || grid != null

    // Select would choose a time in Finish by, or open a page the gate holds no copy of: it does neither. The
    // player is opened only by the gate's scripted walks, whose band would hide by itself after five seconds while
    // playing.
    val maySelect: Boolean
        get() {
            if (player != null) return false
            page?.let { return it.maySelect }
            if (onLead) return false
            if (!inRows) return true
            return grid?.maySelect ?: maySelectInRows()
        }

    // Whether Home's Select has opened the player.
    val playing get() = page?.playing == true || player != null

    // Elsewhere than Continue watching, Select opens the title's page, where the gate holds a copy of it.
    private fun maySelectInRows(): Boolean = row != 0 && ROWS[row].titles[columns[row]] in PAGES

    // Keys that move focus or change the screen, so checked taps mostly do something.
    val movingKeys: List<Int>
        get() {
            page?.let { return it.movingKeys }
            if (settings != null) return SETTINGS_KEYS
            if (onLead) return leadKeys()
            if (!inRows) return barKeys()
            return grid?.movingKeys ?: rowKeys()
        }

    // Right from Resume reaches Details; Down leaves for the first row, Up for the top bar.
    private fun leadKeys() = buildList {
        add(KeyEvent.KEYCODE_DPAD_UP)
        add(KeyEvent.KEYCODE_DPAD_DOWN)
        add(if (onDetails) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
        add(KeyEvent.KEYCODE_BACK)
        if (maySelect) add(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private fun rowKeys() = buildList {
        if (columns[row] > 0) add(KeyEvent.KEYCODE_DPAD_LEFT)
        if (columns[row] < ROWS[row].titles.lastIndex) add(KeyEvent.KEYCODE_DPAD_RIGHT)
        if (row < ROWS.lastIndex) add(KeyEvent.KEYCODE_DPAD_DOWN)
        add(KeyEvent.KEYCODE_DPAD_UP)
        add(KeyEvent.KEYCODE_BACK)
        if (maySelectInRows()) add(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private fun barKeys() = buildList {
        if (barStop > 0) add(KeyEvent.KEYCODE_DPAD_LEFT)
        if (barStop < ACCOUNT) add(KeyEvent.KEYCODE_DPAD_RIGHT)
        if (hasContent) add(KeyEvent.KEYCODE_DPAD_DOWN)
        add(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    val expected: Expected
        get() {
            player?.let { return it.expected }
            page?.let { return it.expected }
            settings?.let { return it.expected }
            if (onLead) {
                if (onDetails) return Expected.Control("Details", height = DETAILS_HEIGHT, lift = LIFT_BUTTON)
                // Resume's name adds the place's words, which hold a clock time.
                return Expected.Control("Resume, ", height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
            }
            if (inRows) {
                grid?.let { return it.expected }
                return Expected.Card(ROWS[row].titles[columns[row]], ROWS[row].width, ROWS[row].pictureHeight)
            }
            if (barStop == ACCOUNT) return Expected.Account
            return Expected.Tab(TABS[barStop])
        }

    fun press(key: Int) {
        val shownPlayer = player
        if (shownPlayer != null) {
            // Back from the player returns Home to the lead's button, or the card, that opened it.
            if (shownPlayer.press(key)) player = null
            return
        }
        val shownPage = page
        if (shownPage != null) {
            // Back from a page returns to the button or card that opened it.
            if (shownPage.press(key)) page = null
            return
        }
        val shownSettings = settings
        if (shownSettings != null) {
            if (shownSettings.press(key)) closeSettings()
            return
        }
        val shownGrid = grid
        if (inRows && shownGrid != null) return pressInGrid(shownGrid, key)
        if (onLead) return pressOnLead(key)
        if (inRows) return pressInRows(key)
        pressInBar(key)
    }

    // Resume plays the lead, Details opens its page: Down to the first row, Up to the bar.
    private fun pressOnLead(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> onDetails = false
            KeyEvent.KEYCODE_DPAD_RIGHT -> onDetails = true
            KeyEvent.KEYCODE_DPAD_DOWN -> enterRows()
            KeyEvent.KEYCODE_DPAD_UP -> enterBar()
            KeyEvent.KEYCODE_BACK -> enterBar()
            KeyEvent.KEYCODE_DPAD_CENTER -> if (onDetails) openPage("Saltmarsh Radio") else playLead()
        }
    }

    // The player over Home, showing the lead's title; Back returns to Resume.
    private fun playLead() {
        player = PlayerOracle("Saltmarsh Radio")
    }

    private fun enterRows() {
        onLead = false
        onDetails = false
        inRows = true
        row = 0
    }

    private fun pressInGrid(shownGrid: GridOracle, key: Int) {
        if (shownGrid.press(key)) enterBar()
    }

    private fun pressInRows(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> columns[row] = (columns[row] - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT ->
                columns[row] = (columns[row] + 1).coerceAtMost(ROWS[row].titles.lastIndex)
            KeyEvent.KEYCODE_DPAD_DOWN -> row = (row + 1).coerceAtMost(ROWS.lastIndex)
            KeyEvent.KEYCODE_DPAD_UP -> up()
            KeyEvent.KEYCODE_BACK -> enterBar()
            KeyEvent.KEYCODE_DPAD_CENTER -> selectCard(ROWS[row].titles[columns[row]])
        }
    }

    // Continue watching's cards play their title; any other card opens its page.
    private fun selectCard(title: String) {
        if (row == 0) {
            player = PlayerOracle(title)
            return
        }
        openPage(title)
    }

    private fun openPage(title: String) {
        val opened = PAGES[title] ?: error("the gate opened the page of $title, which it holds no copy of")
        page = opened()
    }

    // Focus has rested after a step.
    fun settle() {
        page?.settle()
    }

    // Select held past the long-press time: only an episode row on a show's page takes it.
    fun holdSelect() {
        page?.holdSelect()
    }

    private fun up() {
        if (row == 0) {
            onLead = true
            inRows = false
            return
        }
        row -= 1
    }

    private fun enterBar() {
        onLead = false
        inRows = false
        barStop = currentTab
    }

    private fun pressInBar(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> barStop = (barStop - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> barStop = (barStop + 1).coerceAtMost(ACCOUNT)
            KeyEvent.KEYCODE_DPAD_DOWN -> down()
            KeyEvent.KEYCODE_DPAD_CENTER -> select()
            // Back on the top bar leaves Octave, which ends the run: the gate never sends it.
            KeyEvent.KEYCODE_BACK -> error("the gate pressed Back on the top bar")
        }
    }

    // Back from Settings' groups closes the panel, on the account button.
    private fun closeSettings() {
        settings = null
        inRows = false
        barStop = ACCOUNT
    }

    // Down from the top bar enters Home's lead, or a grid at what it had focused last. Search has nothing to press.
    private fun down() {
        if (!hasContent) return
        if (currentTab == HOME) {
            onLead = true
            onDetails = false
            inRows = false
            return
        }
        inRows = true
        row = 0
        grid?.enterFromBar()
    }

    // The account button opens Settings on its first group.
    private fun select() {
        if (barStop == ACCOUNT) {
            settings = SettingsOracle()
            return
        }
        currentTab = barStop
        // A grid opens on the card the viewer left.
        grid?.let {
            it.open()
            inRows = true
            return
        }
        if (currentTab != HOME) return
        // Choosing Home opens it afresh, on its lead.
        columns.fill(0)
        row = 0
        inRows = false
        onLead = true
        onDetails = false
    }

    companion object {
        // Presses that reach past the end of any row or of the top bar.
        val ROW_SIZES = ROWS.map { it.titles.size }
        val BAR_SIZE = TABS.size + 1

        // Every key does something, or nothing harmless, in Settings; Back from its groups closes it.
        private val SETTINGS_KEYS = listOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_BACK,
        )
    }
}
