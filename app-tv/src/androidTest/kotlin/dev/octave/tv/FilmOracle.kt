package dev.octave.tv

import android.view.KeyEvent

private const val ROUND_SIZE = 36

internal class FilmModel(
    val title: String,
    // Resume or Play, as a screen reader names it, up to when it ends, which depends on the clock.
    val primary: String,
    // Whether the description is cut, so that its More shows.
    val descriptionCut: Boolean,
    val rows: List<ChoiceModel>,
    // What More holds; with nothing, there is no More.
    val more: List<String>,
    // How About's reading starts.
    val about: String,
    // How many choices each line of the choices holds, where they wrap; null, all on one line.
    val choiceLines: List<Int>? = null,
    // How Cast and crew's reading starts; null where the film has no people.
    val cast: String? = null,
)

private sealed interface FilmSpot {
    data object DescriptionMore : FilmSpot

    data class Button(val index: Int) : FilmSpot

    data class Row(val index: Int) : FilmSpot

    data object Cast : FilmSpot
}

// A film's page, or an episode's, on its stage: the description's More above a row of Resume or Play, the watched
// button and More; the choices on a row under them, wrapping onto more lines; Cast and crew below the stage as one
// item. Each choice's menu, More's sheet and About open over it. Back closes a menu or sheet, returns from Cast and
// crew to Resume or Play, then closes the page. Resume, Play and Start over play the film; leaving the player returns
// to Resume or Play.
internal class FilmOracle(private val film: FilmModel) : PageOracle {
    private val buttons = listOfNotNull(film.primary, "Watched", "More".takeIf { film.more.isNotEmpty() })
    private val lines = choiceLines()
    private var spot: FilmSpot = FilmSpot.Button(0)
    private var menu: MenuModel? = null
    private var sheet: SheetModel? = null
    private var about = false
    private var player: PlayerOracle? = null

    override val maySelect: Boolean
        get() {
            if (player != null || spot == FilmSpot.Button(0)) return false
            return sheet?.focused != START_OVER
        }

    override val playing get() = player != null

    override val expected: Expected
        get() {
            player?.let { return it.expected }
            menu?.let { return it.expected() }
            sheet?.let { return it.expected() }
            if (about) return Expected.Block(film.about)
            return when (val at = spot) {
                FilmSpot.DescriptionMore -> Expected.Control("More", height = PAGE_BUTTON_HEIGHT)
                is FilmSpot.Button -> buttonExpected(at.index)
                is FilmSpot.Row -> film.rows[at.index].stageExpected()
                FilmSpot.Cast -> Expected.Block(film.cast.orEmpty())
            }
        }

    private fun buttonExpected(index: Int): Expected {
        if (index == 0) return Expected.Control(film.primary, height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
        return Expected.Control(buttons[index], ROUND_SIZE, ROUND_SIZE, lift = LIFT_BUTTON)
    }

    override fun press(key: Int): Boolean {
        player?.let { playing ->
            if (playing.press(key)) leavePlayer()
            return false
        }
        menu?.let { shown ->
            if (shown.press(key)) menu = null
            return false
        }
        sheet?.let { shown ->
            pressInSheet(shown, key)
            return false
        }
        if (about) {
            if (key == KeyEvent.KEYCODE_BACK) about = false
            return false
        }
        if (key == KeyEvent.KEYCODE_BACK) return back()
        when (val at = spot) {
            FilmSpot.DescriptionMore -> pressOnMore(key)
            is FilmSpot.Button -> pressOnButton(at.index, key)
            is FilmSpot.Row -> pressOnRow(at.index, key)
            FilmSpot.Cast -> pressOnCast(key)
        }
        return false
    }

    // Resume or Play, the first choice, the description's More and Cast and crew have nothing to their left.
    override fun leavesForRail(key: Int): Boolean {
        if (key != KeyEvent.KEYCODE_DPAD_LEFT) return false
        if (player != null || menu != null || sheet != null || about) return false
        return when (val at = spot) {
            is FilmSpot.Button -> at.index == 0
            is FilmSpot.Row -> at.index == 0
            FilmSpot.DescriptionMore, FilmSpot.Cast -> true
        }
    }

    // From Cast and crew, Back returns to Resume or Play; from anywhere else the page closes.
    private fun back(): Boolean {
        if (spot != FilmSpot.Cast) return true
        spot = FilmSpot.Button(0)
        return false
    }

    private fun leavePlayer() {
        player = null
        spot = FilmSpot.Button(0)
    }

    private fun pressOnMore(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = FilmSpot.Button(0)
            KeyEvent.KEYCODE_DPAD_CENTER -> about = true
        }
    }

    // Along the row of buttons; Up to the description's More where it is cut; Down to the first choice.
    private fun pressOnButton(index: Int, key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> if (film.descriptionCut) spot = FilmSpot.DescriptionMore
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = if (film.rows.isNotEmpty()) FilmSpot.Row(0) else castOr(spot)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (index > 0) spot = FilmSpot.Button(index - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (index < buttons.lastIndex) spot = FilmSpot.Button(index + 1)
            KeyEvent.KEYCODE_DPAD_CENTER -> selectButton(index)
        }
    }

    // Resume plays; the watched button changes in place; More opens its sheet on its first action.
    private fun selectButton(index: Int) {
        when (buttons[index]) {
            film.primary -> player = PlayerOracle(film.title)
            "More" -> sheet = SheetModel(film.more)
        }
    }

    // Left and Right in order; Up and Down between wrapped lines, to the choice at the same place in the line or the
    // line's last; Up from the first line to Resume or Play, Down from the last to Cast and crew.
    private fun pressOnRow(index: Int, key: Int) {
        val line = lines.indexOfFirst { index in it }
        val place = lines[line].indexOf(index)
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (index > 0) spot = FilmSpot.Row(index - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (index < film.rows.lastIndex) spot = FilmSpot.Row(index + 1)
            KeyEvent.KEYCODE_DPAD_UP -> spot = lines.getOrNull(line - 1)?.let { onLine(it, place) } ?: FilmSpot.Button(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = lines.getOrNull(line + 1)?.let { onLine(it, place) } ?: castOr(spot)
            KeyEvent.KEYCODE_DPAD_CENTER -> if (film.rows[index].opens) menu = MenuModel(film.rows[index])
        }
    }

    private fun onLine(line: List<Int>, place: Int) = FilmSpot.Row(line[place.coerceAtMost(line.lastIndex)])

    // Up returns to the first choice; Select opens About at its people.
    private fun pressOnCast(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = if (film.rows.isNotEmpty()) FilmSpot.Row(0) else FilmSpot.Button(0)
            KeyEvent.KEYCODE_DPAD_CENTER -> about = true
        }
    }

    private fun castOr(stay: FilmSpot): FilmSpot = if (film.cast != null) FilmSpot.Cast else stay

    private fun choiceLines(): List<List<Int>> {
        val sizes = film.choiceLines ?: listOf(film.rows.size)
        var start = 0
        return sizes.map { size -> (start until start + size).toList().also { start += size } }
    }

    // Start over plays from the start; Back closes the sheet on More.
    private fun pressInSheet(shown: SheetModel, key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                sheet = null
                if (shown.focused == START_OVER) player = PlayerOracle(film.title)
            }
            KeyEvent.KEYCODE_BACK -> sheet = null
            else -> shown.move(key)
        }
    }
}
