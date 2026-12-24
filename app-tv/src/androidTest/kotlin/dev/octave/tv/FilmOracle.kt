package dev.octave.tv

import android.view.KeyEvent

internal class FilmModel(
    val title: String,
    // Each version's name, the one in use first; with fewer than two there is no More.
    val versions: List<String> = emptyList(),
    // Whether two lines cut its description, so More stands at their end.
    val cutDescription: Boolean = false,
    // How the name of its cast and details starts. With none, Down does nothing.
    val cast: String? = null,
    // Whether the viewer is part-way through it, so Resume stands in Play's place.
    val resumes: Boolean = false,
)

private enum class FilmSpot { Description, Play, More, Cast }

// A film's page: Play, then More where the film has two versions or more. Up from either reaches the description's
// own More, where it is cut; Down from either shows the cast and details, one screen with no ring; and the way back
// from both is to the button they were left from. More's menu holds Version, a step deeper the versions: choosing one
// closes the menu on More; Back steps out a level at a time. Back on an open description closes it, and elsewhere
// closes the page. Play plays the film; leaving the player returns to Play.
internal class FilmOracle(private val film: FilmModel) : PageOracle {
    private val more = MoreModel(film.versions)
    private val description = DescriptionModel(film.cutDescription)
    private var spot = FilmSpot.Play

    // Play or More, whichever had focus last.
    private var button = FilmSpot.Play
    private var player: PlayerOracle? = null

    // Select on Play starts the film, which only the scripted walks do.
    override val maySelect: Boolean get() = player == null && !(!more.open && spot == FilmSpot.Play)

    override val playing get() = player != null

    override val castShown get() = spot == FilmSpot.Cast

    // Play's name goes on with the time left, or the running time, and when it ends.
    private val playName = if (film.resumes) "Resume, " else "Play, "

    override val expected: Expected
        get() {
            player?.let { return it.expected }
            if (more.open) return more.expected
            return when (spot) {
                FilmSpot.Description -> description.expected
                FilmSpot.Play -> Expected.Control(playName, height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
                FilmSpot.More -> Expected.Control("More", ROUND_BUTTON_SIZE, ROUND_BUTTON_SIZE, lift = LIFT_BUTTON)
                FilmSpot.Cast -> Expected.ReadOnlyPanel(checkNotNull(film.cast))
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
        if (key == KeyEvent.KEYCODE_BACK) return back()
        when (spot) {
            FilmSpot.Description -> pressOnDescription(key)
            FilmSpot.Play -> pressOnPlay(key)
            FilmSpot.More -> pressOnMore(key)
            FilmSpot.Cast -> if (key == KeyEvent.KEYCODE_DPAD_UP) spot = button
        }
        return false
    }

    // Answers whether it closed the page.
    private fun back(): Boolean {
        if (spot != FilmSpot.Description || !description.open) return true
        description.close()
        return false
    }

    // Only the round More has something to its left.
    override fun leavesForRail(key: Int): Boolean {
        if (key != KeyEvent.KEYCODE_DPAD_LEFT || player != null || more.open) return false
        return spot != FilmSpot.More
    }

    private fun pressOnPlay(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (more.shows) spot = FilmSpot.More
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> leaveButtons(key)
            KeyEvent.KEYCODE_DPAD_CENTER -> player = PlayerOracle(film.title)
        }
    }

    private fun pressOnMore(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = FilmSpot.Play
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> leaveButtons(key)
            KeyEvent.KEYCODE_DPAD_CENTER -> more.openMenu()
        }
    }

    // Up to the description where it is cut; Down to the cast and details where there are any, which closes it.
    private fun leaveButtons(key: Int) {
        button = spot
        if (key == KeyEvent.KEYCODE_DPAD_UP && description.cut) spot = FilmSpot.Description
        if (key == KeyEvent.KEYCODE_DPAD_DOWN && film.cast != null) {
            spot = FilmSpot.Cast
            description.close()
        }
    }

    private fun pressOnDescription(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = button
            KeyEvent.KEYCODE_DPAD_CENTER -> description.toggle()
        }
    }
}
