package dev.octave.tv.title

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.tv.KeyGate
import dev.octave.tv.grid.WATCH_CONTROLS_OFFERED
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.title.stage.PageShade

// Where focus is on a film's page, outside More's menu: Play, More, or the description, facts and cast under them.
internal enum class FilmSpot { Play, More, About }

// A film's page. Down from the buttons shows the description, facts and cast under
// them, and Up returns to the buttons. Back closes More's menu, else leaves the page.
internal class FilmPageState(
    val page: SampleFilmPage,
    private val gate: KeyGate,
    private val play: (PlayAsk) -> Unit,
    versionChoice: VersionChoice? = null,
    // The title's card in Continue watching, by its id, read as the page is drawn; none where it isn't there.
    private val continuing: (String) -> SampleCard? = { null },
) : TitlePageState {
    override val id: String get() = page.film.id
    override val name: String get() = page.film.title
    override val kind get() = TitleKind.Film

    private val film get() = page.film

    // A place in a film not yet watched to the end; the first release shows none.
    val hasPlace: Boolean get() = WATCH_CONTROLS_OFFERED && film.place != null && !film.watched

    // Where Continue watching has the film: Resume, in Play's place, starts there.
    val resume: SampleProgress? get() = continuing(id)?.progress?.takeIf { it.started }

    val playButton = FocusRequester()
    val moreButton = FocusRequester()
    // One for each section under the buttons, which take focus in turn.
    val aboutRequesters = List(aboutParts(PageAbout(page.note, page.facts))) { FocusRequester() }
    var aboutAt = 0
        private set

    private val someCantPlay = page.versions.any { it.playsHere == false }

    // Where a version can't play on this TV, the one to take in its place: the first the server says does, else the
    // only one it did not refuse. Two or more left unanswered are for the server to rank.
    private val standIn = (
        page.versions.firstOrNull { it.playsHere == true }
            ?: page.versions.singleOrNull { it.playsHere != false }
        ).takeIf { someCantPlay }

    // A pill that opens the reason stands in Play's place.
    val noVersionPlays = page.versions.isNotEmpty() && page.versions.all { it.playsHere == false }
    val why = ReasonMenu(gate)

    // The version in use, which Choose another version's page takes up again unless it can't play here.
    private val current = versionChoice?.currentVersionId
        ?.let { id -> page.versions.firstOrNull { it.id == id } }
        ?.takeIf { it.playsHere != false }

    // The version More shows as in use: never one that can't play on this TV.
    private val shownInUse = current ?: standIn ?: page.versions.firstOrNull { it.playsHere != false }

    // More holds Version, and shows only where there are two versions or more.
    val more = MoreMenu(
        page.versions,
        gate,
        initialChosen = choosingIndex(shownInUse?.id),
        initialPicked = current,
        openAt = choosingIndex(versionChoice?.focusVersionId).takeIf { versionChoice?.focusVersionId != null },
    )
    val hasMore: Boolean get() = page.versions.size > 1

    // The versions this play has tried, while the page was opened by Choose another version.
    private var tried by mutableStateOf(versionChoice?.triedVersionIds.orEmpty())

    private fun choosingIndex(versionId: String?): Int =
        page.versions.indexOfFirst { it.id == versionId }.takeIf { it >= 0 } ?: 0

    // The version Play asks for: the one chosen in More, else the stand-in; with neither, the server picks.
    private val taken: SampleVersion? get() = more.picked ?: standIn

    // The version Play's line names: the one it takes, where some version can't play.
    val namedVersion: SampleVersion? get() = taken.takeIf { someCantPlay }

    // Whether the description at rest is cut short, which the page hears once it has laid the description out.
    var descriptionCut by mutableStateOf(false)

    // Whether anything waits under the buttons: more of the description than shows at rest, or any fact from the
    // server's source, whose address at least waits there. Without either, Down does nothing.
    val hasAbout: Boolean get() = descriptionCut || page.facts != null

    var spot by mutableStateOf(FilmSpot.Play)
        private set

    // With the description, facts and cast shown, the title shrinks and the description moves under the buttons.
    val aboutShown: Boolean get() = spot == FilmSpot.About

    // The page's column, and the shade over its picture.
    val scroll = ScrollState(0)
    val shade = PageShade()

    override fun focusOpening() {
        playButton.requestFocus()
    }

    override fun focusLast() {
        if (why.open) {
            why.panel.requestFocus()
            return
        }
        if (more.open) {
            more.focusLevel(moreButton)
            return
        }
        when (spot) {
            FilmSpot.Play -> playButton.requestFocus()
            FilmSpot.More -> moreButton.requestFocus()
            FilmSpot.About -> aboutRequesters[aboutAt].requestFocus()
        }
    }

    override fun openVersionChoice(choice: VersionChoice): Boolean {
        tried = choice.triedVersionIds
        val index = page.versions.indexOfFirst { it.id == choice.focusVersionId }
        if (!hasMore || index < 0) return false
        more.openVersionsAt(index)
        return true
    }

    fun focused(at: FilmSpot) {
        spot = at
    }

    fun focusedAbout(section: Int) {
        aboutAt = section
        spot = FilmSpot.About
    }

    // Plays from the start; Resume from the place once the release that shows places comes. A film the server says
    // can't play yet opens nothing.
    // shortcut: no approved design says how a page shows that a film can't play yet; until one does, Select on Play
    // does nothing, as it does where the library plays nothing.
    fun playFromPlay() {
        if (!page.playable) return
        val watched = resume?.watched ?: film.place?.watched?.takeIf { hasPlace }
        val ask = PlayAsk(
            name,
            id,
            KIND_FILM,
            watched,
            fromStart = false,
            art = page.art,
            versionId = taken?.id,
            triedVersionIds = tried,
            readyVersionIds = page.versions.mapNotNull { it.id },
            versionChoiceOffered = true,
        )
        tried = emptyList()
        play(ask)
    }

    // Every direction stays on the page, but Left from its leftmost item, which answers false.
    override fun press(key: Key): Boolean {
        if (why.open) {
            why.press(key)
            return true
        }
        if (more.open) {
            more.press(key)
            return true
        }
        if (key == Key.DirectionLeft && spot != FilmSpot.More) return false
        when (spot) {
            FilmSpot.Play -> pressOnButtons(key, right = { if (hasMore) moreButton.requestFocus() })
            FilmSpot.More -> pressOnButtons(key, left = { playButton.requestFocus() })
            FilmSpot.About -> pressOnAbout(key)
        }
        return true
    }

    private fun pressOnButtons(key: Key, left: () -> Unit = {}, right: () -> Unit = {}) {
        when (key) {
            Key.DirectionLeft -> left()
            Key.DirectionRight -> right()
            Key.DirectionDown -> showAbout()
            else -> Unit
        }
    }

    // The first section takes focus once the page has drawn it under the buttons; presses wait meanwhile.
    private fun showAbout() {
        if (!hasAbout) return
        shade.turn()
        aboutAt = 0
        spot = FilmSpot.About
        gate.close()
    }

    // Up returns to Play, the page scrolling back; Down moves focus on to the next section, the page bringing it into
    // view.
    private fun pressOnAbout(key: Key) {
        when (key) {
            Key.DirectionUp -> leaveAbout()
            Key.DirectionDown -> aboutRequesters.getOrNull(aboutAt + 1)?.requestFocus()
            else -> Unit
        }
    }

    // Whether Up has left the sections under the buttons: presses wait until the page is drawn at rest again, Play
    // focused where it then stands.
    var leavingAbout = false
        private set

    // Play takes focus at once, before the sections leave, so no frame is drawn with nothing focused.
    private fun leaveAbout() {
        shade.turn()
        scroll.dispatchRawDelta(-scroll.value.toFloat())
        playButton.requestFocus()
        spot = FilmSpot.Play
        leavingAbout = true
        gate.close()
    }

    fun focusAfterAbout() {
        leavingAbout = false
        playButton.requestFocus()
    }

    // Back closes the reason, or More's menu a level at a time; otherwise the page leaves.
    override fun back(): Boolean = why.back() || more.back()
}
