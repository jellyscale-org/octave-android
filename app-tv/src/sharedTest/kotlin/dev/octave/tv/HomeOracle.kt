package dev.octave.tv

import android.view.KeyEvent

// What a viewer expects to have focus, on Home and through the side menu. Written from the intended behaviour, with its
// own copy of the names and sizes: it shares nothing with the app.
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

    // A row of the side menu, open while it has focus, read as its name.
    data class RailButton(override val name: String) : Expected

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

    // A read-only panel, or a page's cast and details, that holds focus with no ring drawn. Read by its start.
    data class ReadOnlyPanel(override val name: String) : Expected

    // A profile on Who's watching?, read as its name: its disc, `size` dp across at the top of what Android reports,
    // lifts and rings, and the name under it does not.
    data class Disc(override val name: String, val size: Int) : Expected
}

internal enum class Naming { Whole, Start }

// A row of cards, each `width` by `pictureHeight` dp; Select on one opens its title's page, or where the row `plays`, plays
// it from the viewer's place.
private class Row(
    val width: Int,
    val pictureHeight: Int,
    val titles: List<String>,
    val plays: Boolean = false,
    val captioned: Boolean = false,
)

// The buttons above Continue watching, in order. Start over appears only when the card has been started.
private enum class LeadButton { Play, StartOver, Details }

// The Continue watching titles not yet started, which show Play and Details with no Start over.
private val UNSTARTED = setOf("Signal Fires")

// What Play/Resume begins with for each Continue watching title.
private val PLAY_PREFIX = mapOf(
    "Saltmarsh Radio" to "Resume “The Night Ferry”, ",
    "Harbour Lights" to "Resume “Slack Water”, ",
    "Signal Fires" to "Play “The Last Beacon”, ",
)

// The player names a show's episode by its own name.
private val EPISODES = mapOf(
    "Saltmarsh Radio" to "The Night Ferry",
    "Harbour Lights" to "Slack Water",
    "Signal Fires" to "The Last Beacon",
)

private val ROWS = listOf(
    // Continue watching: wide cards, 352 by 198 px (176 by 99 dp), keeping the first title, with no captions.
    Row(
        176, 99,
        listOf("Saltmarsh Radio", "Nine Winters North", "Glasshouse", "Velvet Static", "Harbour Lights", "Signal Fires"),
        plays = true,
        captioned = false,
    ),
    // Recently added: posters, 240 by 360 px (120 by 180 dp), with no captions.
    Row(
        120, 180,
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
        captioned = false,
    ),
)

// The side menu from the top, under the profile's row: Search, the screens, then Settings.
private val RAIL = listOf("Search", "Home", "Films", "Shows", "Settings")

private const val PROFILE = 0
private const val SEARCH = 1
private const val HOME = 2
private const val FILMS = 3
private const val SHOWS = 4
private val SETTINGS = RAIL.size

// Home as `profile`, which the side menu's first row names.
internal class HomeOracle(private var profile: String) {
    // The buttons above Continue watching (belonging to Continue watching's last focused card).
    private var onLead = true
    private var leadIndex = 0
    private var row = 0
    private var currentTab = HOME

    private val leadTitle get() = ROWS[0].titles[columns[0]]
    private val leadButtons
        get() = if (leadTitle in UNSTARTED) {
            listOf(LeadButton.Play, LeadButton.Details)
        } else {
            listOf(LeadButton.Play, LeadButton.StartOver, LeadButton.Details)
        }
    private val currentLeadButton get() = leadButtons[leadIndex.coerceIn(0, leadButtons.lastIndex)]

    // The menu's row with focus; none while the screen or a page has it, which keeps its place meanwhile.
    private var railButton: Int? = null

    // Every row keeps its own place.
    private val columns = IntArray(ROWS.size)

    // A film's or show's page, open over the screen it was opened from.
    private var page: PageOracle? = null

    // The player, open over Home from the lead's Resume or a Continue watching card.
    private var player: PlayerOracle? = null

    // Settings, in place of the screen: while it is open, focus stays in it, or on the menu, Left or Back from its
    // sections.
    private var settings: SettingsOracle? = null

    // Who's watching?, over the whole screen, which keeps its place meanwhile.
    private var whosWatching: WhosWatchingOracle? = null

    private var grids = newGrids()
    private val grid get() = grids[currentTab]

    private fun newGrids() = mapOf(
        FILMS to GridOracle(FILM_LIBRARY, ::openPage),
        SHOWS to GridOracle(SHOW_LIBRARY, ::openPage),
    )

    val onRail get() = railButton != null

    // Select would choose a time in Finish by, or open a page the gate holds no copy of: it does neither. The
    // player, from the lead or a Continue watching card, is opened only by the gate's scripted walks, whose band would
    // hide by itself after five seconds while playing.
    val maySelect: Boolean
        get() {
            if (player != null) return false
            // A profile opens Home for a second Select to play from, and Add an account opens sign-in.
            if (whosWatching != null) return false
            if (railButton != null) return true
            settings?.let { return it.maySelect }
            page?.let { return it.maySelect }
            grid?.let { return it.maySelect }
            // Only the scripted walks press Select on the lead's Resume and Details.
            if (onLead) return false
            return maySelectInRows()
        }

    // Whether Home's Select has opened the player.
    val playing get() = page?.playing == true || player != null

    // Whether a title's cast and details have the screen: they keep it while focus is on the rail beside them.
    val castShown get() = page?.castShown == true

    // Select on a card opens the title's page, where the gate holds a copy of it; on a Continue watching card it plays.
    private fun maySelectInRows(): Boolean = !ROWS[row].plays && ROWS[row].titles[columns[row]] in PAGES

    // Keys that move focus or change the screen, so checked taps mostly do something.
    val movingKeys: List<Int>
        get() {
            if (whosWatching != null) return WHOS_WATCHING_KEYS
            railButton?.let { return railKeys(it) }
            settings?.let { shown ->
                return SETTINGS_KEYS.filter { it != KeyEvent.KEYCODE_DPAD_CENTER || shown.maySelect }
            }
            page?.let { return it.movingKeys }
            grid?.let { return it.movingKeys }
            if (onLead) return leadKeys()
            return rowKeys()
        }

    // Right moves along Play/Resume -> (Start over) -> Details; Left steps back, then enters the menu; Down enters
    // Continue watching. Up from the buttons does nothing.
    private fun leadKeys() = buildList {
        add(KeyEvent.KEYCODE_DPAD_DOWN)
        add(KeyEvent.KEYCODE_DPAD_LEFT)
        if (leadIndex < leadButtons.lastIndex) add(KeyEvent.KEYCODE_DPAD_RIGHT)
        add(KeyEvent.KEYCODE_BACK)
        if (maySelect) add(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    // Left from a row's first card reaches the menu.
    private fun rowKeys() = buildList {
        add(KeyEvent.KEYCODE_DPAD_LEFT)
        if (columns[row] < ROWS[row].titles.lastIndex) add(KeyEvent.KEYCODE_DPAD_RIGHT)
        if (row < ROWS.lastIndex) add(KeyEvent.KEYCODE_DPAD_DOWN)
        add(KeyEvent.KEYCODE_DPAD_UP)
        add(KeyEvent.KEYCODE_BACK)
        if (maySelectInRows()) add(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    // Back on the menu on Home leaves Octave, which ends the run, unless it closes a page or Settings. The gate holds
    // no copy of Search, so it never chooses it.
    private fun railKeys(button: Int) = buildList {
        if (button > 0) add(KeyEvent.KEYCODE_DPAD_UP)
        if (button < SETTINGS) add(KeyEvent.KEYCODE_DPAD_DOWN)
        add(KeyEvent.KEYCODE_DPAD_RIGHT)
        if (button != SEARCH) add(KeyEvent.KEYCODE_DPAD_CENTER)
        if (page != null || currentTab != HOME || settings != null) add(KeyEvent.KEYCODE_BACK)
    }

    val expected: Expected
        get() {
            player?.let { return it.expected }
            whosWatching?.let { return it.expected }
            railButton?.let { return Expected.RailButton(railName(it)) }
            settings?.let { return it.expected }
            page?.let { return it.expected }
            // Home keeps its place while a grid is shown.
            grid?.let { return it.expected }
            if (onLead) {
                return when (currentLeadButton) {
                    LeadButton.StartOver ->
                        Expected.Control("Start over", ROUND_BUTTON_SIZE, ROUND_BUTTON_SIZE, lift = LIFT_BUTTON)
                    LeadButton.Details ->
                        Expected.Control("Details", ROUND_BUTTON_SIZE, ROUND_BUTTON_SIZE, lift = LIFT_BUTTON)
                    LeadButton.Play -> {
                        val prefix = PLAY_PREFIX[leadTitle] ?: "Resume"
                        Expected.Control(prefix, height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
                    }
                }
            }
            val shown = ROWS[row]
            return Expected.Card(shown.titles[columns[row]], shown.width, shown.pictureHeight, captioned = shown.captioned)
        }

    private fun railName(button: Int): String = if (button == PROFILE) profile else RAIL[button - 1]

    fun press(key: Int) {
        val shownPlayer = player
        if (shownPlayer != null) {
            // Back from the player returns Home to the lead's Resume or the card that opened it.
            if (shownPlayer.press(key)) player = null
            return
        }
        val shownDiscs = whosWatching
        if (shownDiscs != null) {
            shownDiscs.press(key)
            return
        }
        val shownSettings = settings
        if (shownSettings != null && railButton == null) {
            if (shownSettings.press(key) == SettingsPress.ToRail) railButton = SETTINGS
            return
        }
        railButton?.let { return pressOnRail(it, key) }
        val shownPage = page
        if (shownPage != null) {
            if (shownPage.leavesForRail(key)) {
                railButton = currentTab
                return
            }
            // Back from a page returns to the button or card that opened it.
            if (shownPage.press(key)) page = null
            return
        }
        val shownGrid = grid
        if (shownGrid != null) return pressInGrid(shownGrid, key)
        if (onLead) return pressOnLead(key)
        pressInRows(key)
    }

    // Resume/Play plays the focused Continue watching card, Start over plays it from 0:00, Details opens its page.
    private fun pressOnLead(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (leadIndex > 0) leadIndex-- else railButton = HOME
            KeyEvent.KEYCODE_DPAD_RIGHT -> leadIndex = (leadIndex + 1).coerceAtMost(leadButtons.lastIndex)
            KeyEvent.KEYCODE_DPAD_DOWN -> enterRows()
            KeyEvent.KEYCODE_BACK -> backToRail()
            KeyEvent.KEYCODE_DPAD_CENTER -> when (currentLeadButton) {
                LeadButton.Details -> openPage(leadTitle)
                LeadButton.Play, LeadButton.StartOver -> playLead()
            }
        }
    }

    // The player over Home, showing the focused Continue watching title's episode; Back returns where it started.
    private fun playLead() {
        player = PlayerOracle(EPISODES[leadTitle] ?: leadTitle)
    }

    private fun enterRows() {
        onLead = false
        leadIndex = 0
        row = 0
    }

    // Back and Left from the grid's first column leave it for the menu.
    private fun pressInGrid(shownGrid: GridOracle, key: Int) {
        if (shownGrid.press(key)) railButton = currentTab
    }

    private fun pressInRows(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (columns[row] > 0) columns[row]-- else railButton = HOME
            KeyEvent.KEYCODE_DPAD_RIGHT ->
                columns[row] = (columns[row] + 1).coerceAtMost(ROWS[row].titles.lastIndex)
            KeyEvent.KEYCODE_DPAD_DOWN -> row = (row + 1).coerceAtMost(ROWS.lastIndex)
            KeyEvent.KEYCODE_DPAD_UP -> up()
            KeyEvent.KEYCODE_BACK -> backToRail()
            KeyEvent.KEYCODE_DPAD_CENTER -> selectCard(ROWS[row], ROWS[row].titles[columns[row]])
        }
    }

    private fun selectCard(shown: Row, title: String) {
        if (shown.plays) {
            player = PlayerOracle(EPISODES[title] ?: title)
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
        if (railButton != null) return
        page?.holdSelect()
    }

    private fun up() {
        if (row == 0) {
            onLead = true
            leadIndex = 0
            return
        }
        row -= 1
    }

    // Back from Home's lead or rows opens the menu: the place stays where it is, and Right returns there.
    private fun backToRail() {
        railButton = HOME
    }

    // Up and Down along the menu, stopping at its ends and loading nothing; Right back to where the screen, page or
    // Settings had focus; Back closes a page, back to what opened it, or on Films, Shows or Settings opens Home on its
    // row.
    private fun pressOnRail(button: Int, key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> railButton = (button - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> railButton = (button + 1).coerceAtMost(SETTINGS)
            KeyEvent.KEYCODE_DPAD_RIGHT -> backToScreen()
            KeyEvent.KEYCODE_DPAD_CENTER -> select(button)
            KeyEvent.KEYCODE_BACK -> backFromRail()
        }
    }

    private fun backToScreen() {
        railButton = null
        if (settings != null) return
        if (page == null) grid?.enterFromRail()
    }

    // Back on the menu on Home leaves Octave, which ends the run: the gate never sends it there without Settings or a
    // page to close.
    private fun backFromRail() {
        if (settings != null) return closeSettings()
        if (page != null) {
            page = null
            railButton = null
            return
        }
        check(currentTab != HOME) { "the gate pressed Back on Home's menu" }
        currentTab = HOME
        railButton = HOME
    }

    // Back on the menu beside Settings opens Home, with focus kept on Home's row.
    private fun closeSettings() {
        settings = null
        currentTab = HOME
        railButton = HOME
    }

    // Select on a row moves focus off the menu. The profile's opens Who's watching? over whatever is open.
    // Settings opens in place of any page or screen, on its first section, or, open already, returns to where it was.
    // A screen's row closes Settings or any page and opens the screen, focus moving into it where the viewer left it.
    private fun select(button: Int) {
        railButton = null
        when (button) {
            PROFILE -> openWhosWatching()
            SETTINGS -> openSettings()
            else -> choose(button)
        }
    }

    // Back shows what was open again, with focus on the profile's row.
    private fun openWhosWatching() {
        whosWatching = WhosWatchingOracle(
            profile,
            onBack = {
                whosWatching = null
                railButton = PROFILE
            },
            onChosen = ::openHomeAs,
        )
    }

    // A profile chosen, the one in use too, opens Home afresh: nothing of what was open before is left.
    private fun openHomeAs(chosen: String) {
        profile = chosen
        whosWatching = null
        settings = null
        page = null
        currentTab = HOME
        onLead = true
        leadIndex = 0
        row = 0
        columns.fill(0)
        grids = newGrids()
    }

    private fun openSettings() {
        if (settings != null) return
        page = null
        settings = SettingsOracle(profile)
    }

    private fun choose(tab: Int) {
        settings = null
        page = null
        currentTab = tab
        grid?.enterFromRail()
    }

    companion object {
        // Presses that reach past the end of any row or of the menu.
        val ROW_SIZES = ROWS.map { it.titles.size }
        val RAIL_SIZE = RAIL.size + 1

        // Every key but Select, on Who's watching?.
        private val WHOS_WATCHING_KEYS = listOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BACK,
        )

        // Every key does something, or nothing harmless, in Settings; Back from its sections opens the menu.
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

// Tells the oracle of a step's keys, and answers whether any of them showed a title's cast or left it. A held Select is
// one press past the long-press time, not a run of Selects.
internal fun HomeOracle.tell(step: Step): Boolean {
    if (step is Step.Hold && step.key == KeyEvent.KEYCODE_DPAD_CENTER) {
        holdSelect()
        return false
    }
    val shown = listOf(castShown) + step.keys.map { key ->
        press(key)
        castShown
    }
    return shown.zipWithNext().any { (before, after) -> before != after }
}
