package dev.octave.tv.title

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.tv.KeyGate
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.design.R as SharedR

// The actions, left to right: Resume (or Play), the watched button and More. On the stage they share a row; from 130%
// Resume has its own line, the others under it.
internal enum class FilmButton { Primary, Watched, More }

// Where focus is on a film's or an episode's page, outside an open menu or sheet.
internal sealed interface FilmSpot {
    // The underlined More after a description cut short.
    data object DescriptionMore : FilmSpot

    // At the largest text, the description as one block, where it doesn't all show.
    data object Description : FilmSpot

    data class Button(val button: FilmButton) : FilmSpot

    data class Row(val kind: ChoiceKind) : FilmSpot

    // Below the stage, Cast and crew as one item.
    data object Cast : FilmSpot
}

// About's stops for its people's rows are keyed by the row's place, the first row 0.
internal const val FIRST_PEOPLE_ROW = 0

// Which episode an episode's page is, for the line above its title.
internal data class EpisodeOf(val show: String, val season: Int, val episode: Int)

// A film's page, or an episode's laid out as one. `onMarked` hears
// the watched button change.
internal class FilmPageState(
    val page: SampleFilmPage,
    private val gate: KeyGate,
    private val play: (PlayAsk) -> Unit,
    val episode: EpisodeOf? = null,
    private val onMarked: (Boolean) -> Unit = {},
) : TitlePageState {
    override val id: String get() = page.film.id
    override val name: String get() = page.film.title

    private val film get() = page.film

    // A place in a film not yet watched to the end.
    val hasPlace: Boolean get() = film.place != null && !film.watched

    // shortcut: marking changes this page only; send it to the server once its place actions exist.
    var watched by mutableStateOf(film.watched)
        private set

    val source = ChoiceSource(page.tracks, page.versions, page.qualities)
    val menus = titleChoices(page.tracks, page.versions.size, page.qualities)
    private val rows: List<ChoiceKind> = menus.kinds

    // More holds Start over while there is a place, and shows only while it holds something. Trailer joins it once
    // jellyscale serves trailers, and the place actions once the server has them (SheetAction).
    val moreActions: List<SheetAction> = listOfNotNull(SheetAction.StartOver.takeIf { hasPlace })
    val underPlay: List<FilmButton> = listOfNotNull(
        FilmButton.Watched,
        FilmButton.More.takeIf { moreActions.isNotEmpty() },
    )
    val buttonRequesters = (listOf(FilmButton.Primary) + underPlay).associateWith { FocusRequester() }

    val descriptionMore = FocusRequester()
    val description = FocusRequester()
    val cast = FocusRequester()
    val about = FocusRequester()

    // Whether Cast and crew shows below the stage.
    val hasCast: Boolean get() = !page.extras?.people.isNullOrEmpty()

    val more = ActionSheet(gate)
    val toast = PageToast()

    // Set as the page is laid out: whether the description is cut, whether the action buttons took the line under
    // Resume by measure, whether the description is the largest text's reading block, and the layout.
    var descriptionCut by mutableStateOf(false)
    var actionsSplit by mutableStateOf(false)
    var descriptionBlock by mutableStateOf(false)
    var large = false
    val descriptionScroll = ScrollState(0)

    // The distance Up or Down scrolls a block of words: one line of the description.
    var lineHeight = 0f

    // About: open, how many times it opened, its scroll, and the places it stops: its lines and rows of people.
    var aboutOpen by mutableStateOf(false)
        private set
    var aboutOpened by mutableIntStateOf(0)
        private set

    // What opened About, where Back returns: the description's More, or at large text the description or the people
    // and facts.
    private var aboutFrom: FilmSpot = FilmSpot.DescriptionMore

    // Whether About opens at its people, as from Cast and crew, rather than at its top.
    var aboutAtPeople = false
        private set
    val aboutScroll = ScrollState(0)
    val aboutStops = mutableMapOf<Any, List<Int>>()

    var spot: FilmSpot by mutableStateOf(FilmSpot.Button(FilmButton.Primary))
        private set

    // On the stage, the page moves up while Cast and crew has focus, and back when focus leaves it.
    val pageMovedUp: Boolean get() = spot == FilmSpot.Cast

    override fun focusOpening() {
        focusButton(FilmButton.Primary)
    }

    fun focused(at: FilmSpot) {
        spot = at
    }

    // Resume from the place, or Play from the start where there is none; from the server, its place for the viewer.
    // shortcut: the page's Audio, Subtitles, Version and Quality choices don't reach the player.
    fun playPrimary() = startPlaying(film.place?.watched?.takeIf { hasPlace }, fromStart = false)

    // A film the server says can't play yet opens nothing.
    // shortcut: no approved design says how a page shows that a film can't play yet; until one does, the page looks
    // as it always has and Select does nothing, as it does where the library plays nothing.
    private fun startPlaying(watched: Float?, fromStart: Boolean) {
        if (!page.playable) return
        val kind = if (episode == null) KIND_FILM else KIND_EPISODE
        play(PlayAsk(name, id, kind, watched, fromStart, art = page.art, showName = episode?.show))
    }

    // Marks it watched, or not, at once, says so, and keeps focus on the button.
    fun toggleWatched() {
        watched = !watched
        toast.show(if (watched) SharedR.string.toast_marked_watched else SharedR.string.toast_marked_not_watched)
        onMarked(watched)
    }

    fun openMore() = more.show(moreActions)

    // Start over, More's one action, closes it and plays from the start.
    fun act(action: SheetAction) {
        more.close()
        if (action == SheetAction.StartOver) startPlaying(null, fromStart = true)
    }

    // About opens over the page at its top, or from Cast and crew at its people, from what has focus; presses wait
    // until it has focus.
    fun openAbout() {
        aboutFrom = spot
        aboutAtPeople = spot == FilmSpot.Cast
        aboutOpen = true
        aboutOpened++
        gate.close()
    }

    // Every direction stays on the page, but Left from its leftmost item, which answers false.
    override fun press(key: Key): Boolean {
        when {
            menus.open != null -> menus.press(key)
            more.open -> more.press(key)
            aboutOpen -> scrollAbout(key)
            key == Key.DirectionLeft && isLeftmost(spot) -> return false
            else -> pressOn(spot, key)
        }
        return true
    }

    override fun focusLast() = focusSpot(spot)

    // Whether nothing lies left of a spot: Resume, the first button on its line, the first choice, and the words.
    private fun isLeftmost(at: FilmSpot): Boolean = when (at) {
        is FilmSpot.Button -> at.button == FilmButton.Primary || (actionsSplit && at.button == underPlay.first())
        is FilmSpot.Row -> at.kind == rows.first()
        FilmSpot.DescriptionMore, FilmSpot.Description, FilmSpot.Cast -> true
    }

    private fun pressOn(at: FilmSpot, key: Key) {
        when (at) {
            FilmSpot.DescriptionMore -> if (key == Key.DirectionDown) focusButton(FilmButton.Primary)
            FilmSpot.Description -> pressOnDescription(key)
            is FilmSpot.Button -> pressOnButton(at.button, key)
            is FilmSpot.Row -> pressOnChoice(at.kind, key)
            FilmSpot.Cast -> if (key == Key.DirectionUp) focusUnderCast()
        }
    }

    // Resume, the watched button and More: on one row while they fit, else the round buttons on the line under
    // Resume. Down from them reaches the first choice; below the choices, Cast and crew.
    private fun pressOnButton(button: FilmButton, key: Key) {
        // On its own line, Resume has nothing beside it: Right and Left keep focus where it is.
        if (button == FilmButton.Primary && actionsSplit) {
            when (key) {
                Key.DirectionUp -> focusAboveActions()
                Key.DirectionDown -> focusButton(underPlay.first())
            }
            return
        }
        val buttons = if (actionsSplit) underPlay else listOf(FilmButton.Primary) + underPlay
        val index = buttons.indexOf(button)
        when (key) {
            Key.DirectionUp -> if (button == FilmButton.Primary || !actionsSplit) {
                focusAboveActions()
            } else {
                focusButton(FilmButton.Primary)
            }
            Key.DirectionDown -> if (button == FilmButton.Primary && actionsSplit) {
                focusButton(underPlay.first())
            } else {
                focusBelowActions()
            }
            Key.DirectionLeft -> buttons.getOrNull(index - 1)?.let(::focusButton)
            Key.DirectionRight -> buttons.getOrNull(index + 1)?.let(::focusButton)
        }
    }

    // The description where more of it follows: its More when it is held to lines, else the block itself.
    private fun focusAboveActions() {
        if (descriptionBlock) {
            description.requestFocus()
            return
        }
        if (descriptionCut) descriptionMore.requestFocus()
    }

    // The first choice, else Cast and crew.
    private fun focusBelowActions() {
        val row = rows.firstOrNull() ?: return focusCast()
        focusRow(row)
    }

    // Along the choices, and between their lines where they wrap; Up from the first line to Resume, Down from the last
    // to Cast and crew.
    private fun pressOnChoice(kind: ChoiceKind, key: Key) {
        val index = rows.indexOf(kind)
        when (key) {
            Key.DirectionLeft -> rows.getOrNull(index - 1)?.let(::focusRow)
            Key.DirectionRight -> rows.getOrNull(index + 1)?.let(::focusRow)
            Key.DirectionUp -> menus.onLine(kind, step = -1)?.let(::focusRow) ?: focusButton(FilmButton.Primary)
            Key.DirectionDown -> menus.onLine(kind, step = 1)?.let(::focusRow) ?: focusCast()
        }
    }

    private fun focusCast() {
        if (hasCast) cast.requestFocus()
    }

    // From Cast and crew, the first choice, else Resume.
    private fun focusUnderCast() {
        rows.firstOrNull()?.let { return focusRow(it) }
        focusButton(FilmButton.Primary)
    }

    private fun focusSpot(at: FilmSpot) {
        when (at) {
            FilmSpot.DescriptionMore -> descriptionMore.requestFocus()
            FilmSpot.Description -> description.requestFocus()
            FilmSpot.Cast -> cast.requestFocus()
            is FilmSpot.Button -> focusButton(at.button)
            is FilmSpot.Row -> focusRow(at.kind)
        }
    }

    fun focusButton(button: FilmButton) {
        buttonRequesters[button]?.requestFocus()
    }

    private fun focusRow(kind: ChoiceKind) {
        menus.choice(kind).row.requestFocus()
    }

    // At large text: Up and Down scroll the description a line at a time; Down from its last line returns to Resume.
    private fun pressOnDescription(key: Key) {
        when (key) {
            Key.DirectionUp -> descriptionScroll.dispatchRawDelta(-lineHeight)
            Key.DirectionDown -> if (descriptionScroll.canScrollForward) {
                descriptionScroll.dispatchRawDelta(lineHeight)
            } else {
                focusButton(FilmButton.Primary)
            }
        }
    }

    // Opened from Cast and crew, About shows its people from its top: its first row of them.
    fun scrollAboutToPeople() {
        val top = aboutStops[FIRST_PEOPLE_ROW]?.firstOrNull() ?: return
        aboutScroll.dispatchRawDelta((top - aboutScroll.value).toFloat())
    }

    // Up and Down move About by its stops: whole lines and whole rows of people.
    private fun scrollAbout(key: Key) {
        val scrolled = aboutScroll.value
        val stops = aboutStops.values.flatten().filter { it > 0 }.sorted()
        when (key) {
            Key.DirectionUp -> {
                val above = stops.lastOrNull { it < scrolled } ?: 0
                aboutScroll.dispatchRawDelta((above - scrolled).toFloat())
            }
            Key.DirectionDown -> {
                val below = stops.firstOrNull { it > scrolled } ?: aboutScroll.maxValue
                aboutScroll.dispatchRawDelta((below.coerceAtMost(aboutScroll.maxValue) - scrolled).toFloat())
            }
        }
    }

    // Back closes an open menu or sheet; from the description or Cast and crew it returns to Resume.
    // Otherwise the page leaves.
    override fun back(): Boolean {
        if (menus.close()) return true
        if (more.open) {
            more.close()
            focusButton(FilmButton.More)
            return true
        }
        if (aboutOpen) {
            aboutOpen = false
            aboutScroll.dispatchRawDelta(-aboutScroll.value.toFloat())
            focusSpot(aboutFrom)
            return true
        }
        if (spot != FilmSpot.Description && spot != FilmSpot.Cast) return false
        focusButton(FilmButton.Primary)
        return true
    }
}
