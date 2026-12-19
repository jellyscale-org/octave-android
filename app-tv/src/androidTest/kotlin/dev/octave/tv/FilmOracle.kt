package dev.octave.tv

import android.view.KeyEvent

internal class FilmModel(
    val title: String,
    // Each version's name, the one in use first; with fewer than two there is no More.
    val versions: List<String> = emptyList(),
    // What the page says under its buttons, each section as its name starts: the description, cut at rest, then its
    // cast and details. With none, Down does nothing.
    val about: List<String> = emptyList(),
    // Whether the viewer is part-way through it, so Resume stands in Play's place.
    val resumes: Boolean = false,
)

private sealed interface FilmSpot {
    data object Play : FilmSpot

    data object More : FilmSpot

    data class About(val section: Int) : FilmSpot
}

// A film's page: Play, then More where the film has two versions or more; where the page has more to say, Down from
// them shows the description, which takes focus, Down again moves focus through the sections under it, and Up from
// any returns to Play. More's menu holds Version, a step deeper the versions: choosing one closes the menu on More;
// Back steps out a level at a time. Back elsewhere closes the page. Play plays the film; leaving the player returns to
// Play.
internal class FilmOracle(private val film: FilmModel) : PageOracle {
    private val more = MoreModel(film.versions)
    private var spot: FilmSpot = FilmSpot.Play
    private var player: PlayerOracle? = null

    // Select on Play starts the film, which only the scripted walks do.
    override val maySelect: Boolean get() = player == null && !(!more.open && spot == FilmSpot.Play)

    override val playing get() = player != null

    // Play's name goes on with the time left, or the running time, and when it ends.
    private val playName = if (film.resumes) "Resume, " else "Play, "

    override val expected: Expected
        get() {
            player?.let { return it.expected }
            if (more.open) return more.expected
            return when (val at = spot) {
                FilmSpot.Play -> Expected.Control(playName, height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
                FilmSpot.More -> Expected.Control("More", ROUND_BUTTON_SIZE, ROUND_BUTTON_SIZE, lift = LIFT_BUTTON)
                is FilmSpot.About -> Expected.Block(film.about[at.section])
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
        when (val at = spot) {
            FilmSpot.Play -> pressOnPlay(key)
            FilmSpot.More -> pressOnMore(key)
            is FilmSpot.About -> pressOnAbout(at.section, key)
        }
        return false
    }

    // Play and the sections under the buttons have nothing to their left.
    override fun leavesForRail(key: Int): Boolean {
        if (key != KeyEvent.KEYCODE_DPAD_LEFT || player != null || more.open) return false
        return spot != FilmSpot.More
    }

    private fun pressOnPlay(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (more.shows) spot = FilmSpot.More
            KeyEvent.KEYCODE_DPAD_DOWN -> if (film.about.isNotEmpty()) spot = FilmSpot.About(0)
            KeyEvent.KEYCODE_DPAD_CENTER -> player = PlayerOracle(film.title)
        }
    }

    private fun pressOnMore(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = FilmSpot.Play
            KeyEvent.KEYCODE_DPAD_DOWN -> if (film.about.isNotEmpty()) spot = FilmSpot.About(0)
            KeyEvent.KEYCODE_DPAD_CENTER -> more.openMenu()
        }
    }

    // Down to the next section, where there is one; Up to Play.
    private fun pressOnAbout(section: Int, key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = FilmSpot.Play
            KeyEvent.KEYCODE_DPAD_DOWN -> if (section < film.about.lastIndex) spot = FilmSpot.About(section + 1)
        }
    }
}
