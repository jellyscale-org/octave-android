package dev.octave.tv.title

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import dev.octave.tv.KeyGate
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.nextEpisode

// Where focus is on a show's page, outside an open menu or sheet.
internal sealed interface ShowSpot {
    // The underlined More after a note cut short.
    data object NoteMore : ShowSpot

    data object Action : ShowSpot

    // On the stage, the watched button beside the action.
    data object Watched : ShowSpot

    data class Row(val kind: ChoiceKind) : ShowSpot

    // An episode's row; on the stage, its card.
    data class Episode(val at: EpisodeAt) : ShowSpot

    // A season; on the stage, its tab.
    data class Season(val season: Int) : ShowSpot

    // The whole note, in its sheet.
    data object Note : ShowSpot

    // "No episodes yet", under an empty show's note, read as one block.
    data object NoEpisodes : ShowSpot
}

// A show's page: below 130% the stage, then the season tabs and the open season's
// episode cards; from 130% one column, the details, then the episodes with the seasons at their right. An episode's
// page opens over it from the episode menu.
internal class ShowPageState(
    val page: SampleShowPage,
    private val gate: KeyGate,
    val play: (PlayAsk) -> Unit,
) : TitlePageState {
    override val id: String get() = page.show.id
    override val name: String get() = page.show.title

    // The episode the action plays.
    val next: EpisodeAt = page.nextEpisode()

    // A show with nothing to play: no action, no choices and no seasons, only its note and the words that say so.
    val noEpisodes: Boolean = page.seasons.isEmpty()

    val source = ChoiceSource(page.tracks, qualities = page.qualities)
    val menus = titleChoices(page.tracks, versions = 0, page.qualities)
    val rows: List<ChoiceKind> = menus.kinds

    // The season whose episodes are listed: the action's, as the page opens.
    var season by mutableIntStateOf(next.season)
        private set
    var noteOpen by mutableStateOf(false)
        private set
    var spot: ShowSpot by mutableStateOf(if (noEpisodes) ShowSpot.NoEpisodes else ShowSpot.Action)
        private set

    // Set as the page is laid out: whether the note is cut short, whether it shows as a block at 200%, and the height
    // of one line of it.
    var noteCut by mutableStateOf(false)
    var noteBlockShown = false
    var lineHeight = 0f

    val action = FocusRequester()
    val watched = FocusRequester()
    val noteMore = FocusRequester()
    val noEpisodesWords = FocusRequester()
    val noteWords = FocusRequester()
    // At 200% the note as a block on the stage, where Up from Resume reads the rest of it.
    val noteBlock = FocusRequester()
    val noteBlockScroll = ScrollState(0)
    val seasons = List(page.seasons.size) { FocusRequester() }
    val noteScroll = ScrollState(0)
    private val episodes = mutableMapOf<EpisodeAt, FocusRequester>()

    // On the stage, each season's row of cards, scrolled along.
    private val cardRows = mutableMapOf<Int, ScrollState>()

    fun cardRow(season: Int): ScrollState = cardRows.getOrPut(season) { ScrollState(0) }

    // On the stage, the page moves up while the tabs or the cards have focus, and back when focus leaves them.
    val pageMovedUp: Boolean get() = inList()

    private val stageKeys = ShowStageKeys(this)

    // Episodes marked on this page, over what the server said.
    // shortcut: marking changes this page only; send it to the server once its place actions exist.
    private val marked = mutableStateMapOf<EpisodeAt, Boolean>()

    val episodeMenu = ActionSheet(gate)
    val toast = PageToast()

    // The episode whose menu is open, and its name as its row gives it.
    var menuFor: EpisodeAt? by mutableStateOf(null)
        private set
    var menuName = ""
        private set

    // An episode's page, open over this one, which episode it is, and the row Back returns to.
    var episodePage: FilmPageState? by mutableStateOf(null)
        private set
    private var pageAt: EpisodeAt? = null
    var returningTo: EpisodeAt? by mutableStateOf(null)
        private set

    // Whether the season listed last changed at once, entered before it was listed, or crossfades.
    var seasonAtOnce by mutableStateOf(false)
        private set

    // The row to focus once a season changed by entering it is drawn.
    private var pendingRow: EpisodeAt? = null

    // Where focus goes once the page has drawn what it moves to: the words come back before a target takes focus.
    private var pendingFocus: (() -> Unit)? = null

    // What opened the whole note, where Back returns: the note's More, or at 200% the note's block.
    private var noteFrom: ShowSpot = ShowSpot.NoteMore

    // A Select going down on an episode, and whether it was held long enough to open the menu.
    private var selectDownOn: EpisodeAt? = null
    private var selectHeld = false

    fun isWatched(at: EpisodeAt): Boolean = marked[at] ?: page.seasons[at.season].episodes[at.episode].watched

    // The episode whose row has focus.
    fun listFocus(): EpisodeAt? = (spot as? ShowSpot.Episode)?.at

    // Whether focus is in the seasons or the episodes, below the stage's words.
    fun inList(): Boolean = spot is ShowSpot.Episode || spot is ShowSpot.Season

    fun episode(at: EpisodeAt): FocusRequester = episodes.getOrPut(at) { FocusRequester() }

    override fun focusOpening() {
        val shown = episodePage
        if (shown == null) {
            focusTheStage()
            return
        }
        shown.focusOpening()
    }

    // An empty show opens on its note's More, or on the words that say there are none.
    private fun focusTheStage() {
        if (noEpisodes) {
            if (noteCut) noteMore.requestFocus() else noEpisodesWords.requestFocus()
            return
        }
        action.requestFocus()
    }

    fun focused(at: ShowSpot) {
        spot = at
    }

    // Select and Menu on an episode row: Select plays it, held it opens the episode menu, as Menu does. The rest of
    // a held Select goes nowhere, so the menu it opened doesn't act on it.
    override fun key(event: KeyEvent): Boolean {
        episodePage?.let { return it.key(event) }
        val native = event.nativeKeyEvent
        if (!isSelect(native.keyCode) && native.keyCode != AndroidKeyEvent.KEYCODE_MENU) return false
        if (selectHeld && isSelect(native.keyCode)) {
            if (native.action == AndroidKeyEvent.ACTION_UP) selectHeld = false
            return true
        }
        val at = listFocus()?.takeIf { !anythingOpen() } ?: return false
        if (native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
            if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) openEpisodeMenu(at, menuName(at))
            return true
        }
        return selectOnRow(at, native)
    }

    private fun selectOnRow(at: EpisodeAt, native: AndroidKeyEvent): Boolean {
        if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) {
            selectDownOn = at
            return true
        }
        if (native.action == AndroidKeyEvent.ACTION_DOWN) {
            if (selectDownOn != at) return true
            selectDownOn = null
            selectHeld = true
            openEpisodeMenu(at, menuName(at))
            return true
        }
        if (selectDownOn == at) playEpisode(at, fromPlace = true)
        selectDownOn = null
        return true
    }

    // Each row says its name as it is focused, for the menu it may open.
    private val rowNames = mutableMapOf<EpisodeAt, String>()

    fun named(at: EpisodeAt, name: String) {
        rowNames[at] = name
    }

    private fun menuName(at: EpisodeAt): String = rowNames[at].orEmpty()

    private fun anythingOpen(): Boolean = menus.open != null || episodeMenu.open || noteOpen

    override fun press(key: Key): Boolean {
        episodePage?.let { return it.press(key) }
        when {
            menus.open != null -> menus.press(key)
            episodeMenu.open -> episodeMenu.press(key)
            noteOpen -> scrollNote(key)
            noEpisodes && key == Key.DirectionLeft -> return false
            noEpisodes -> pressOnNoEpisodes(key)
            else -> return stageKeys.press(spot, key)
        }
        return true
    }

    override fun focusLast() {
        episodePage?.let { return it.focusLast() }
        when (val at = spot) {
            ShowSpot.NoteMore -> noteMore.requestFocus()
            ShowSpot.Note -> noteBlock.requestFocus()
            ShowSpot.NoEpisodes -> noEpisodesWords.requestFocus()
            ShowSpot.Action -> action.requestFocus()
            ShowSpot.Watched -> watched.requestFocus()
            is ShowSpot.Row -> focusRow(at.kind)
            is ShowSpot.Season -> focusSeason(at.season)
            is ShowSpot.Episode -> focusEpisode(at.at)
        }
    }

    // The note's More and the words under it: Down from More reads them, Up returns, and nothing else moves.
    private fun pressOnNoEpisodes(key: Key) {
        when (key) {
            Key.DirectionDown -> if (spot == ShowSpot.NoteMore) noEpisodesWords.requestFocus()
            Key.DirectionUp -> if (noteCut && spot == ShowSpot.NoEpisodes) noteMore.requestFocus()
            else -> Unit
        }
    }

    fun focusRow(kind: ChoiceKind) {
        menus.choice(kind).row.requestFocus()
    }

    fun focusEpisode(at: EpisodeAt) {
        episode(at).requestFocus()
    }

    fun focusSeason(index: Int) {
        seasons[index].requestFocus()
    }

    // Up from Resume reaches the note: its More where it is cut, or at 200% the block it is read in.
    fun focusAboveActions() {
        if (noteBlockShown) {
            noteBlock.requestFocus()
            return
        }
        if (noteCut) noteMore.requestFocus()
    }

    // Up and Down read the note's block a line at a time; Down from its last line returns to Resume.
    fun pressOnNoteBlock(key: Key) {
        when (key) {
            Key.DirectionUp -> noteBlockScroll.dispatchRawDelta(-lineHeight)
            Key.DirectionDown -> if (noteBlockScroll.canScrollForward) {
                noteBlockScroll.dispatchRawDelta(lineHeight)
            } else {
                action.requestFocus()
            }
        }
    }

    // Moves focus to what the page draws elsewhere: the tab or the card the page moves up for, or the words it comes
    // back to. The page draws the target first, then `finishPendingFocus` lets it take focus.
    fun moveTo(at: ShowSpot, focus: () -> Unit) {
        spot = at
        pendingFocus = focus
    }

    fun finishPendingFocus() {
        val focus = pendingFocus ?: return
        pendingFocus = null
        focus()
    }

    // Leaves the tabs or the cards for the words above them: the action, or the first choice.
    fun leaveTheList(at: ShowSpot) {
        moveTo(at) {
            when (at) {
                is ShowSpot.Row -> focusRow(at.kind)
                else -> action.requestFocus()
            }
        }
    }

    // Enters a season from the words: the page moves up for its tab before the tab takes focus.
    fun pickUpSeason(index: Int) {
        moveTo(ShowSpot.Season(index)) { focusSeason(index) }
    }

    private fun scrollNote(key: Key) {
        when (key) {
            Key.DirectionUp -> noteScroll.dispatchRawDelta(-lineHeight)
            Key.DirectionDown -> noteScroll.dispatchRawDelta(lineHeight)
        }
    }

    // The list at the viewer's place in that season, or its first episode. A season not yet listed is listed at
    // once, and the presses after this one wait until its rows are drawn.
    fun enterSeason(entered: Int) {
        if (page.seasons[entered].episodes.isEmpty()) return
        val target = EpisodeAt(entered, if (next.season == entered) next.episode else 0)
        if (entered == season) return moveTo(ShowSpot.Episode(target)) { focusEpisode(target) }
        seasonAtOnce = true
        season = entered
        pendingRow = target
        gate.close()
    }

    // After a season is listed: the row it was entered at, if any. Answers whether it took focus.
    fun focusPendingRow(): Boolean {
        val target = pendingRow ?: return false
        pendingRow = null
        focusEpisode(target)
        return true
    }

    // The list follows the season with focus once it rests there; a season the viewer has left never opens, even
    // where its dwell runs out after the viewer pressed on.
    fun showSeason(index: Int) {
        if (spot != ShowSpot.Season(index)) return
        seasonAtOnce = false
        season = index
    }

    fun openNote() {
        noteFrom = spot
        noteOpen = true
        noteWords.requestFocus()
    }

    fun playEpisode(at: EpisodeAt, fromPlace: Boolean) = playShowEpisode(this, at, fromPlace)

    fun openEpisodeMenu(at: EpisodeAt, name: String) {
        menuFor = at
        menuName = name
        episodeMenu.show(episodeActions(this, at))
    }

    fun mark(at: EpisodeAt, watched: Boolean) {
        marked[at] = watched
    }

    fun openEpisodePage(at: EpisodeAt, name: String) {
        pageAt = at
        episodePage = episodePageFor(this, at, gate, name)
        gate.close()
    }

    // Back from an episode's page returns to its row, once the show's page is drawn again.
    private fun closeEpisodePage() {
        returningTo = pageAt
        pageAt = null
        episodePage = null
        gate.close()
    }

    fun finishReturn() {
        val to = returningTo ?: return
        returningTo = null
        focusEpisode(to)
    }

    // Back steps out a part at a time: the episode's page, a menu or sheet, the note's block, the tabs and cards to
    // the action; then the page.
    override fun back(): Boolean {
        episodePage?.let { shown ->
            if (!shown.back()) closeEpisodePage()
            return true
        }
        if (menus.close()) return true
        if (closeSheet()) return true
        if (spot == ShowSpot.Note) {
            action.requestFocus()
            return true
        }
        return stageKeys.back()
    }

    // The watched button marks the episode the action plays, says so, and keeps focus.
    fun toggleWatched() = markAndSay(this, next, !isWatched(next))

    // A sheet closes before focus returns to what opened it: focus can't leave a sheet while it is open.
    private fun closeSheet(): Boolean {
        if (episodeMenu.open) {
            closeEpisodeMenu()
            return true
        }
        if (!noteOpen) return false
        noteOpen = false
        when (noteFrom) {
            ShowSpot.Note -> noteBlock.requestFocus()
            ShowSpot.NoEpisodes -> noEpisodesWords.requestFocus()
            else -> noteMore.requestFocus()
        }
        return true
    }

    fun closeEpisodeMenu() {
        episodeMenu.close()
        menuFor?.let(::focusEpisode)
    }
}

private fun isSelect(code: Int): Boolean =
    code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER ||
        code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
