package dev.octave.tv.title

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.title.stage.Mark
import kotlin.math.roundToInt

// The safe area's share of the screen's height, and the lines kept in view as a tall description scrolls on.
private const val SAFE_SHARE = 0.9f
private const val LINES_KEPT = 2

// A title's description as its page shows it: cut after two lines with More at its end, or, once Select opens it,
// whole with Less at its end.
internal class PageDescription(val note: String?, private val glide: Glide) {
    // More and Less, one word with one place for focus.
    val word = FocusRequester()

    // Whether the lines at rest cut it, which the page hears as it sets the words. One that fits has no More.
    var cut by mutableStateOf(false)
    private var opened by mutableStateOf(false)
    val open: Boolean get() = opened && cut

    // The room above the words at rest, inside the safe area, in pixels.
    var room by mutableIntStateOf(0)
        private set

    // How much taller the title and the description are laid out now than at rest, in pixels.
    var titleGrown = 0
    var linesGrown = 0
    val grown: Int get() = titleGrown + linesGrown

    // How far it pushes what lies under it down for want of room, in pixels; once closed, how far that has yet to rise.
    private var pushed = 0
    val settling: Int get() = if (open) 0 else pushed

    // The foot of the word with its ring, and one line's height, in pixels down the page's column.
    var wordFoot = 0
    var lineHeight = 0

    // Where its lines end, in pixels down the page's column.
    var linesFoot = 0

    val scrolled: Int get() = glide.scroll.value

    private var safeTop = 0
    private var sets: Pair<SetWords, SetWords>? = null

    fun placed(room: Int, pushed: Int, safeTop: Int) {
        this.room = room
        this.pushed = pushed
        this.safeTop = safeTop
    }

    // How the page sets its words at rest and open.
    fun sets(rest: SetWords, open: SetWords, linesLeft: Int) {
        sets = rest to open
        openRight = linesLeft + open.description.size.width
    }

    // Where a mark of the page at rest goes once this opens; none where it never does.
    val whenOpen: ((Mark) -> Mark)? get() {
        val (rest, open) = sets?.takeIf { cut } ?: return null
        return OpenPlaces(rest, open, linesFoot, room, safeTop)::of
    }

    // Where its lines end across the page once open, in pixels.
    var openRight = 0
        private set

    // Opened, it shows its start; closed, More is back in view.
    fun toggle() {
        opened = !opened
        glide.to(0)
    }

    fun close() {
        opened = false
    }

    // Open and taller than the screen, it scrolls on until Less shows, and back. Answers whether it had any way to go.
    fun scrolls(down: Boolean): Boolean {
        if (!open) return false
        val screen = glide.scroll.viewportSize
        val step = (screen * SAFE_SHARE).roundToInt() - LINES_KEPT * lineHeight
        if (!down) return glide.at > 0 && glide.to(glide.at - step)
        // Its last line is drawn only once all of it shows, which may be past Less's ring.
        val lessShows = maxOf(wordFoot, linesFoot) - (screen * (1 + SAFE_SHARE) / 2).roundToInt()
        return lessShows > glide.at && glide.to(minOf(glide.at + step, lessShows))
    }
}
