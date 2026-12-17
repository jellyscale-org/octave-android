package dev.octave.tv

import android.view.KeyEvent

internal class FilmModel(
    val title: String,
    // Each version's name, the one in use first; with fewer than two there is no More.
    val versions: List<String> = emptyList(),
    // The page has more to say under its buttons: its description cut at rest, or its cast or details.
    val hasAbout: Boolean = false,
)

private enum class FilmSpot { Play, More, About }

// A film's page: Play, then More where the film has two versions or more; where the page has more to say, Down from
// them shows the description, which takes focus, and Up returns to Play. More's menu holds Version, a step deeper the versions: choosing one
// closes the menu on More; Back steps out a level at a time. Back elsewhere closes the page. Play plays the film;
// leaving the player returns to Play.
internal class FilmOracle(private val film: FilmModel) : PageOracle {
    private val more = MoreModel(film.versions)
    private var spot = FilmSpot.Play
    private var player: PlayerOracle? = null

    // Select on Play starts the film, which only the scripted walks do.
    override val maySelect: Boolean get() = player == null && !(!more.open && spot == FilmSpot.Play)

    override val playing get() = player != null

    override val expected: Expected
        get() {
            player?.let { return it.expected }
            if (more.open) return more.expected
            return when (spot) {
                FilmSpot.Play -> Expected.Control("Play, ", height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
                FilmSpot.More -> Expected.Control("More", ROUND_BUTTON_SIZE, ROUND_BUTTON_SIZE, lift = LIFT_BUTTON)
                FilmSpot.About -> Expected.Block("${film.title}: description")
            }
        }

    override fun press(key: Int): Boolean {
        player?.let { playing ->
            if (playing.press(key)) player = null
            return false
        }
        if (more.open) {
            more.press(key)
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
        if (key != KeyEvent.KEYCODE_DPAD_LEFT || player != null || more.open) return false
        return spot != FilmSpot.More
    }

    private fun pressOnPlay(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (more.shows) spot = FilmSpot.More
            KeyEvent.KEYCODE_DPAD_DOWN -> if (film.hasAbout) spot = FilmSpot.About
            KeyEvent.KEYCODE_DPAD_CENTER -> player = PlayerOracle(film.title)
        }
    }

    private fun pressOnMore(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = FilmSpot.Play
            KeyEvent.KEYCODE_DPAD_DOWN -> if (film.hasAbout) spot = FilmSpot.About
            KeyEvent.KEYCODE_DPAD_CENTER -> more.openMenu()
        }
    }
}
