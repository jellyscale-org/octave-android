package dev.octave.tv.title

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
import dev.octave.tv.sample.allInSdr
import dev.octave.tv.title.stage.PageShade

// A film's buttons, side by side.
internal enum class FilmSpot { Play, StartOver, Watched, More }

// A film's page: its description, the buttons under it, then the cast and details on their own screen. Back closes an
// open menu, or the description from Less; otherwise the page leaves.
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

    // A place in a film not yet watched to the end; cleared locally when marked watched so Resume becomes Play.
    var watched by mutableStateOf(page.film.watched)
        private set
    private var placeCleared by mutableStateOf(false)
    var offersWatched by mutableStateOf(false)

    val hasPlace: Boolean get() = WATCH_CONTROLS_OFFERED && !placeCleared && film.place != null && !watched

    // Where Continue watching has the film: Resume, in Play's place, starts there unless cleared by marking watched.
    val resume: SampleProgress? get() = if (placeCleared) null else continuing(id)?.progress?.takeIf { it.started }

    // Start over follows Resume whenever there is a saved place to restart from.
    val hasStartOver: Boolean get() = !noVersionPlays && (resume != null || hasPlace)

    val playButton = FocusRequester()
    val startOverButton = FocusRequester()
    val watchedButton = FocusRequester()
    val moreButton = FocusRequester()

    fun applyWatched(next: Boolean) {
        watched = next
        placeCleared = true
    }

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

    // The button focus is on, or was before it left them.
    private var spot by mutableStateOf(FilmSpot.Play)

    val rows = PageRows(
        gate,
        page.note,
        page.facts,
        PageShade(),
        own = { listOf(PageRow.Buttons) },
        focusOwn = { focusButton() },
    )

    private fun focusButton() = when (spot) {
        FilmSpot.StartOver -> if (hasStartOver) startOverButton.requestFocus() else playButton.requestFocus()
        FilmSpot.Watched -> if (offersWatched) watchedButton.requestFocus() else playButton.requestFocus()
        FilmSpot.More -> if (hasMore) moreButton.requestFocus() else playButton.requestFocus()
        FilmSpot.Play -> playButton.requestFocus()
    }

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
        rows.focusLast()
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
        rows.focused(PageRow.Buttons)
    }

    // Plays from the start; Resume from the place once the release that shows places comes. A film the server says
    // can't play yet opens nothing.
    // shortcut: no approved design says how a page shows that a film can't play yet; until one does, Select on Play
    // does nothing, as it does where the library plays nothing.
    fun startOver() = playFromPlay(fromStart = true)

    fun playFromPlay(fromStart: Boolean = false) {
        if (!page.playable) return
        val watched = if (fromStart) null else resume?.watched ?: film.place?.watched?.takeIf { hasPlace }
        val mayPlay = taken?.let(::listOf) ?: page.versions.filter { it.playsHere != false }
        val ask = PlayAsk(
            name,
            id,
            KIND_FILM,
            watched,
            fromStart = fromStart,
            art = page.art,
            versionId = taken?.id,
            versionPicked = more.picked != null,
            triedVersionIds = tried,
            readyVersionIds = page.versions.mapNotNull { it.id },
            versionChoiceOffered = true,
            listedSdr = mayPlay.allInSdr(),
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
        val onButtons = rows.at == PageRow.Buttons
        val buttons = listOfNotNull(
            playButton,
            startOverButton.takeIf { hasStartOver },
            watchedButton.takeIf { offersWatched },
            moreButton.takeIf { hasMore },
        )
        val currentRequester = when (spot) {
            FilmSpot.Play -> playButton
            FilmSpot.StartOver -> if (hasStartOver) startOverButton else playButton
            FilmSpot.Watched -> if (offersWatched) watchedButton else playButton
            FilmSpot.More -> if (hasMore) moreButton else playButton
        }
        val currentIndex = buttons.indexOf(currentRequester).coerceAtLeast(0)
        when (key) {
            Key.DirectionLeft -> {
                if (!onButtons || currentIndex <= 0) return false
                buttons[currentIndex - 1].requestFocus()
            }
            Key.DirectionRight -> {
                if (onButtons && currentIndex < buttons.lastIndex) {
                    buttons[currentIndex + 1].requestFocus()
                }
            }
            else -> rows.press(key)
        }
        return true
    }

    // Back closes the reason, More's menu a level at a time, or the description from Less; otherwise the page leaves.
    override fun back(): Boolean = why.back() || more.back() || rows.back()
}
