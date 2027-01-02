package dev.octave.tv.title

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
// `own` answers the page's own rows as they are now, and `focusOwn` gives focus to where the viewer last was in one, or
// where that is no longer on the page, to what is left. `focusedIsGone` says whether the page no longer has what focus
// was last on in them.
internal class PageRows(
    private val gate: KeyGate,
    note: String?,
    facts: SampleFacts?,
    val shade: PageShade,
    private val own: () -> List<PageRow>,
    private val focusOwn: (PageRow) -> Unit,
    private val focusedIsGone: () -> Boolean,
) {
    // The page's column over its picture; the cast and details scroll on their own.
    val scroll = ScrollState(0)
    val glide = Glide(scroll)
    val description = PageDescription(note, glide)
    val cast = CastScreen(facts)

    // The row focus is on, or was before the rail or a menu took it.
    var at by mutableStateOf(PageRow.Buttons)
        private set

    // The row that takes focus once the page is drawn as it needs: the cast on its screen, or a row above, at the
    // page's top or back from the cast. Presses wait meanwhile, and what had focus keeps it.
    var waiting by mutableStateOf<PageRow?>(null)
        private set

    // Whether focus is on the page, rather than in the rail, a menu or the player.
    var hasFocus by mutableStateOf(false)

    // Whether the page's own rows are about to be drawn without what has focus. One that waits gives it a place itself.
    val losesFocus: Boolean
        get() = hasFocus && waiting == null && at != PageRow.Description && at != PageRow.Cast && focusedIsGone()

    val castShown: Boolean get() = at == PageRow.Cast

    // Whether Android is told of the cast rather than of the page: a frame after it shows or goes, as focus moves, so a
    // screen reader always finds what has focus.
    var castTold by mutableStateOf(false)
        private set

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
        // Closed by going to the cast, it takes the page back to its top as Less does; on the episodes focus takes it.
        if (row == PageRow.Cast && description.open) glide.to(0)
        if (row >= PageRow.Episodes) description.close()
        val backToTheWords = row < from && row <= PageRow.Buttons && from != PageRow.Cast
        when {
            row == PageRow.Cast -> showCast()
            from == PageRow.Cast -> returnFromCast(row)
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

    private fun returnFromCast(row: PageRow) {
        at = row
        shade.turn()
        // Still on its way to its top as the viewer turns back, it is there at once, before focus moves it again.
        if (glide.target != null) jumpToTheTop()
        waitFor(row)
    }

    private fun returnToTheTop(row: PageRow) {
        shade.turn()
        jumpToTheTop()
        waitFor(row)
    }

    private fun jumpToTheTop() {
        scroll.dispatchRawDelta(-scroll.value.toFloat())
    }

    private fun waitFor(row: PageRow) {
        waiting = row
        gate.close()
    }

    fun arrive() {
        val row = waiting ?: return
        castTold = row == PageRow.Cast
        focus(row)
    }

    fun arrived() {
        waiting = null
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

// Gives focus to the row the page waits for, once it is drawn, then hands on the presses held meanwhile; keeps focus on
// the page when what has it goes, as Start over does once the film has been watched; and moves the page's own column.
@Composable
internal fun RowsFocus(rows: PageRows) {
    val openGate = rememberOpenGate()
    LaunchedEffect(rows.waiting) {
        if (rows.waiting == null) return@LaunchedEffect
        // Within the frame, so what Android is told of changes in the one that moves focus.
        withFrameNanos { rows.arrive() }
        rows.arrived()
        openGate()
    }
    // Asked while what has focus is still there, and acted on as it goes, so no frame is drawn with nothing focused.
    val losesFocus = rows.losesFocus
    SideEffect { if (losesFocus) rows.focusLast() }
    Glides(rows.glide)
}
