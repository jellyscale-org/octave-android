package dev.octave.tv.title

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.key.Key
import dev.octave.tv.KeyGate
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sample.SampleFacts
import dev.octave.tv.title.stage.PageShade

// The rows of a title's page, from its top. A page has only those with something in them to reach.
internal enum class PageRow { Description, Buttons, Seasons, Episodes, Cast }

// Where Up and Down take focus through a title's page: always to the row beside, so Up goes back the way Down came.
// The description's More comes first where it is cut, then the page's own rows, then the cast and details.
// `own` answers the page's own rows as they are now, and `focusOwn` gives focus to where the viewer last was in one.
internal class PageRows(
    private val gate: KeyGate,
    note: String?,
    facts: SampleFacts?,
    val shade: PageShade,
    private val own: () -> List<PageRow>,
    private val focusOwn: (PageRow) -> Unit,
) {
    // The page's column over its picture; the cast and details scroll on their own.
    val scroll = ScrollState(0)
    val glide = Glide(scroll)
    val description = PageDescription(note, glide)
    val cast = CastScreen(facts)

    // The row focus is on, or was before the rail or a menu took it.
    var at by mutableStateOf(PageRow.Buttons)
        private set

    // The row that takes focus once the page is drawn as it needs: the cast on its screen, or a row above at the
    // page's top. Presses wait meanwhile.
    var waiting by mutableStateOf<PageRow?>(null)
        private set

    val castShown: Boolean get() = at == PageRow.Cast

    fun focused(row: PageRow) {
        at = row
    }

    fun press(key: Key) {
        when (key) {
            Key.DirectionDown -> step(down = true)
            Key.DirectionUp -> step(down = false)
            else -> Unit
        }
    }

    private fun step(down: Boolean) {
        if (at == PageRow.Description && description.scrolls(down)) return
        if (at == PageRow.Cast && cast.moves(down)) return
        val rows = rows()
        val beside = rows.indexOf(at) + if (down) 1 else -1
        rows.getOrNull(beside)?.let(::enter)
    }

    private fun rows(): List<PageRow> = listOfNotNull(PageRow.Description.takeIf { description.cut }) +
        own() +
        listOfNotNull(PageRow.Cast.takeIf { cast.any })

    fun enter(row: PageRow) {
        val from = at
        if (row >= PageRow.Episodes) description.close()
        val backToTheWords = row < from && row <= PageRow.Buttons && from != PageRow.Cast
        when {
            row == PageRow.Cast -> showCast()
            from == PageRow.Cast -> leaveCast(row)
            // A page scrolled down shows its title again; an open description stays where it has been read to.
            backToTheWords && scroll.value > 0 && !description.open -> returnToTheTop(row)
            else -> focus(row)
        }
    }

    private fun showCast() {
        at = PageRow.Cast
        cast.start()
        shade.turn()
        waitFor(PageRow.Cast)
    }

    // The row left stands where it did, under the cast, and takes focus at once: no frame has nothing focused.
    private fun leaveCast(row: PageRow) {
        shade.turn()
        focus(row)
    }

    private fun returnToTheTop(row: PageRow) {
        shade.turn()
        scroll.dispatchRawDelta(-scroll.value.toFloat())
        waitFor(row)
    }

    private fun waitFor(row: PageRow) {
        waiting = row
        gate.close()
    }

    fun arrive() {
        val row = waiting ?: return
        waiting = null
        focus(row)
    }

    fun focusLast() = focus(at)

    private fun focus(row: PageRow) = when (row) {
        PageRow.Description -> description.word.requestFocus()
        PageRow.Cast -> cast.focusLast()
        else -> focusOwn(row)
    }

    // Back on Less closes the description; answers false where Back leaves the page.
    fun back(): Boolean {
        if (at != PageRow.Description || !description.open) return false
        description.toggle()
        return true
    }
}

// Gives focus to the row the page waits for, once it is drawn, then hands on the presses held meanwhile; and moves the
// page's own column.
@Composable
internal fun RowsFocus(rows: PageRows) {
    val openGate = rememberOpenGate()
    LaunchedEffect(rows.waiting) {
        if (rows.waiting == null) return@LaunchedEffect
        withFrameNanos {}
        rows.arrive()
        openGate()
    }
    Glides(rows.glide)
}
