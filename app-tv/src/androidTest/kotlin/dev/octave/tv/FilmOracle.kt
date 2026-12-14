package dev.octave.tv

import android.view.KeyEvent

private const val ROUND_SIZE = 36

// A row of More's menu, a control tall.
private const val MENU_ROW_HEIGHT = 36

internal class FilmModel(
    val title: String,
    // Each version's name, the one in use first; with fewer than two there is no More.
    val versions: List<String> = emptyList(),
)

private enum class FilmSpot { Play, More, About }

// More's menu: its Version row, or the versions.
private enum class MenuLevel { Version, Versions }

// A film's page: Play, then More where the film has two versions or more; Down from them shows the description,
// which takes focus, and Up returns to Play. More's menu holds Version, a step deeper the versions: choosing one
// closes the menu on More; Back steps out a level at a time. Back elsewhere closes the page. Play plays the film;
// leaving the player returns to Play.
internal class FilmOracle(private val film: FilmModel) : PageOracle {
    private val hasMore = film.versions.size > 1
    private var spot = FilmSpot.Play
    private var menu: MenuLevel? = null
    private var chosen = 0
    private var at = 0
    private var player: PlayerOracle? = null

    // Select on Play starts the film, which only the scripted walks do.
    override val maySelect: Boolean get() = player == null && !(menu == null && spot == FilmSpot.Play)

    override val playing get() = player != null

    override val expected: Expected
        get() {
            player?.let { return it.expected }
            when (menu) {
                MenuLevel.Version ->
                    // Its name over its value: as tall as its words.
                    return Expected.Control("Version, ${film.versions[chosen]}")
                MenuLevel.Versions -> return Expected.Control(film.versions[at], height = MENU_ROW_HEIGHT)
                null -> Unit
            }
            return when (spot) {
                FilmSpot.Play -> Expected.Control("Play, ", height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
                FilmSpot.More -> Expected.Control("More", ROUND_SIZE, ROUND_SIZE, lift = LIFT_BUTTON)
                FilmSpot.About -> Expected.Block("${film.title}: description")
            }
        }

    override fun press(key: Int): Boolean {
        player?.let { playing ->
            if (playing.press(key)) player = null
            return false
        }
        if (menu != null) {
            pressInMenu(key)
            return false
        }
        if (key == KeyEvent.KEYCODE_BACK) return true
        when (spot) {
            FilmSpot.Play -> pressOnPlay(key)
            FilmSpot.More -> pressOnMore(key)
            FilmSpot.About -> if (key == KeyEvent.KEYCODE_DPAD_UP) spot = FilmSpot.Play
        }
        return false
    }

    // Play and the description have nothing to their left.
    override fun leavesForRail(key: Int): Boolean {
        if (key != KeyEvent.KEYCODE_DPAD_LEFT || player != null || menu != null) return false
        return spot != FilmSpot.More
    }

    private fun pressOnPlay(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (hasMore) spot = FilmSpot.More
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = FilmSpot.About
            KeyEvent.KEYCODE_DPAD_CENTER -> player = PlayerOracle(film.title)
        }
    }

    private fun pressOnMore(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = FilmSpot.Play
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = FilmSpot.About
            KeyEvent.KEYCODE_DPAD_CENTER -> menu = MenuLevel.Version
        }
    }

    // The Version row steps into the versions, which open on the one in use; Up and Down along them stop at their
    // ends; choosing one closes the menu on More.
    private fun pressInMenu(key: Int) {
        when (menu) {
            MenuLevel.Version -> when (key) {
                KeyEvent.KEYCODE_DPAD_CENTER -> {
                    menu = MenuLevel.Versions
                    at = chosen
                }
                KeyEvent.KEYCODE_BACK -> menu = null
            }
            MenuLevel.Versions -> when (key) {
                KeyEvent.KEYCODE_DPAD_UP -> at = (at - 1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_DOWN -> at = (at + 1).coerceAtMost(film.versions.lastIndex)
                KeyEvent.KEYCODE_DPAD_CENTER -> {
                    chosen = at
                    menu = null
                }
                KeyEvent.KEYCODE_BACK -> menu = MenuLevel.Version
            }
            null -> Unit
        }
    }
}
