package dev.octave.tv.title

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.tv.KeyGate
import dev.octave.tv.grid.WATCH_CONTROLS_OFFERED
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.episode
import dev.octave.tv.sample.firstReady
import dev.octave.tv.sample.nextEpisode
import dev.octave.tv.title.stage.PageShade

// A season keeps one shape: still cards where any of its episodes has a still, else text tiles.
internal val SampleSeason.hasStills: Boolean get() = episodes.any { !it.still.isNullOrBlank() }

// Where focus is on a show's page.
internal sealed interface ShowSpot {
    data object Play : ShowSpot

    // More, beside Play where the episode Play plays has two versions or more.
    data object More : ShowSpot

    data class Season(val season: Int) : ShowSpot

    data class Episode(val at: EpisodeAt) : ShowSpot

    // The description, facts and cast under the episodes.
    data object About : ShowSpot

    // "No episodes yet", in Play's place on a show with none, read as one block.
    data object NoEpisodes : ShowSpot
}

// A show's page: Play, then Down to the season tabs, the open season's episodes, and the description, facts and
// cast under them. A season opens as soon as its tab has focus. Select on an episode plays it. Back leaves the page.
internal class ShowPageState(
    val page: SampleShowPage,
    private val gate: KeyGate,
    val play: (PlayAsk) -> Unit,
    versionChoice: VersionChoice? = null,
    // The title's card in Continue watching, by its id, read as the page is drawn; none where it isn't there.
    private val continuing: (String) -> SampleCard? = { null },
) : TitlePageState {
    override val id: String get() = page.show.id
    override val name: String get() = page.show.title
    override val kind get() = TitleKind.Show

    // A show with nothing to play: no Play, no seasons, only its words and the words that say so.
    val noEpisodes: Boolean = page.seasons.isEmpty()

    // The episode Play plays: the first ready to play, until the release that shows places names the next one.
    val first: EpisodeAt = if (WATCH_CONTROLS_OFFERED && !noEpisodes) page.nextEpisode() else page.firstReady() ?: EpisodeAt(0, 0)

    // The season whose episodes are listed: Play's or Resume's as the page opens, then the tab with focus.
    var season by mutableIntStateOf((resumeAt ?: first).season)
        private set

    // Where Continue watching has the show: the place in its episode, and that episode, which Resume plays in Play's
    // place. None where it hasn't, or this page doesn't list the episode or lists it as not ready to play.
    val resume: SampleCard? get() = continuing(page.show.id)?.takeIf { resumeAt != null }
    val resumeAt: EpisodeAt?
        get() = continuing(page.show.id)?.firstEpisode?.let(page::resumeEpisode)?.takeIf { page.episode(it).ready }

    var spot: ShowSpot by mutableStateOf(if (noEpisodes) ShowSpot.NoEpisodes else ShowSpot.Play)
        private set

    val aboutShown: Boolean get() = spot == ShowSpot.About

    val playButton = FocusRequester()
    val moreButton = FocusRequester()

    // More holds the versions of the episode Play plays, and shows only where it has two or more.
    val more = MoreMenu(
        page.versions,
        gate,
        initialChosen = choosingIndex(versionChoice?.currentVersionId),
        initialPicked = versionChoice?.currentVersionId?.let { id -> page.versions.firstOrNull { it.id == id } },
        openAt = choosingIndex(versionChoice?.focusVersionId).takeIf { versionChoice?.focusVersionId != null },
    )
    // The versions are the first ready episode's, so More shows only where Play plays that one.
    val hasMore: Boolean get() = page.versions.size > 1 && (resumeAt ?: first) == first

    // The versions this play has tried, while the page was opened by Choose another version.
    private var tried by mutableStateOf(versionChoice?.triedVersionIds.orEmpty())

    private fun choosingIndex(versionId: String?): Int =
        page.versions.indexOfFirst { it.id == versionId }.takeIf { it >= 0 } ?: 0
    val noEpisodesWords = FocusRequester()
    // One for each section under the episodes, which take focus in turn.
    val aboutRequesters = List(aboutParts(PageAbout(page.note, page.facts))) { FocusRequester() }
    var aboutAt = 0
        private set
    val seasons = List(page.seasons.size) { FocusRequester() }
    private val episodes = mutableMapOf<EpisodeAt, FocusRequester>()
    private val episodesInView = mutableMapOf<EpisodeAt, BringIntoViewRequester>()

    // Each season's row of episodes, scrolled along, and the episode last focused in it: at first, in the resumed
    // season, the episode Resume plays.
    private val rows = mutableMapOf<Int, ScrollState>()
    private val lastInSeason = resumeAt?.let { mutableMapOf(it.season to it.episode) } ?: mutableMapOf()

    // Whether any season's episodes show stills: its cards scroll the page, and the words over the picture with it.
    val hasStills: Boolean = page.seasons.any { it.hasStills }

    // The page's column, and the shade over its picture.
    val scroll = ScrollState(0)
    val shade = PageShade(wordsRise = hasStills)

    // Whether the description at rest is cut short, which the page hears once it has laid the description out.
    var descriptionCut by mutableStateOf(false)

    // Whether anything waits under the episodes: more of the description than shows at rest, or any fact from the
    // server's source, whose address at least waits there. Without either, Down does nothing.
    val hasAbout: Boolean get() = descriptionCut || page.facts != null

    fun row(season: Int): ScrollState = rows.getOrPut(season) { ScrollState(0) }

    fun episode(at: EpisodeAt): FocusRequester = episodes.getOrPut(at) { FocusRequester() }

    fun episodeInView(at: EpisodeAt): BringIntoViewRequester = episodesInView.getOrPut(at) { BringIntoViewRequester() }

    override fun focusOpening() {
        focusAtRest()
    }

    // Play, or on a show with no episodes the words that say so.
    private fun focusAtRest() {
        if (noEpisodes) noEpisodesWords.requestFocus() else playButton.requestFocus()
    }

    override fun focusLast() {
        if (more.open) {
            more.focusLevel(moreButton)
            return
        }
        when (val at = spot) {
            ShowSpot.Play, ShowSpot.NoEpisodes -> focusAtRest()
            ShowSpot.More -> moreButton.requestFocus()
            ShowSpot.About -> aboutRequesters[aboutAt].requestFocus()
            is ShowSpot.Season -> seasons[at.season].requestFocus()
            is ShowSpot.Episode -> episode(at.at).requestFocus()
        }
    }

    override fun openVersionChoice(choice: VersionChoice): Boolean {
        tried = choice.triedVersionIds
        val index = page.versions.indexOfFirst { it.id == choice.focusVersionId }
        if (!hasMore || index < 0) return false
        more.openVersionsAt(index)
        return true
    }

    // Whether a season has just opened: presses wait until its episodes are drawn, so Down can reach them.
    var seasonOpening by mutableStateOf(false)
        private set

    // A season's tab with focus opens its season at once. While Up leaves the description, focus may pass through
    // whatever stands first on the page as the description goes; that opens nothing.
    fun focused(at: ShowSpot) {
        if (leavingAbout) return
        spot = at
        if (at is ShowSpot.Episode) lastInSeason[at.at.season] = at.at.episode
        if (at !is ShowSpot.Season || at.season == season) return
        season = at.season
        seasonOpening = true
        gate.close()
    }

    fun focusedAbout(section: Int) {
        if (leavingAbout) return
        aboutAt = section
        spot = ShowSpot.About
    }

    fun seasonOpened() {
        seasonOpening = false
    }

    // Play plays its episode in the version chosen in More, where one was chosen.
    // Resume plays Continue watching's episode from its place.
    fun playFirst() {
        val at = resumeAt ?: first
        playEpisode(at, more.picked?.id?.takeIf { at == first })
    }

    // Plays an episode from its start, from its place once the release that shows places comes; `versionId` none lets
    // the server choose. More's Version belongs only to the episode Play plays, so only that one offers a version
    // choice.
    fun playEpisode(at: EpisodeAt, versionId: String? = null) {
        val facts = page.episode(at)
        // An episode not ready yet doesn't play.
        if (!facts.ready) return
        val place = facts.place?.takeIf { WATCH_CONTROLS_OFFERED && !facts.watched }
        val resuming = at == resumeAt
        val offersChoice = at == first && hasMore
        val ask = PlayAsk(
            facts.title ?: page.show.title,
            // The server's id, or for a sample episode one made from where it is.
            facts.id ?: "${page.show.id}/${at.season}/${at.episode}",
            KIND_EPISODE,
            resume?.progress?.watched?.takeIf { resuming } ?: place?.watched,
            fromStart = !resuming && place == null,
            art = page.art,
            showName = page.show.title,
            versionId = versionId,
            seasonNumber = page.seasons[at.season].number,
            episodeNumber = facts.number,
            showId = page.show.id,
            triedVersionIds = if (at == first) tried else emptyList(),
            readyVersionIds = if (at == first) page.versions.mapNotNull { it.id } else null,
            versionChoiceOffered = offersChoice,
        )
        tried = emptyList()
        play(ask)
    }

    // Every direction stays on the page, but Left from its leftmost item, which answers false.
    override fun press(key: Key): Boolean {
        if (more.open) {
            more.press(key)
            return true
        }
        return pressOn(spot, key)
    }

    private fun pressOn(at: ShowSpot, key: Key): Boolean = when (at) {
        ShowSpot.Play -> pressOnPlay(key)
        ShowSpot.More -> pressOnMore(key)
        ShowSpot.NoEpisodes -> pressOnNoEpisodes(key)
        ShowSpot.About -> pressOnAbout(key)
        is ShowSpot.Season -> pressOnTab(at.season, key)
        is ShowSpot.Episode -> pressOnEpisode(at.at, key)
    }

    private fun pressOnPlay(key: Key): Boolean {
        when (key) {
            Key.DirectionLeft -> return false
            Key.DirectionRight -> if (hasMore) moreButton.requestFocus()
            Key.DirectionDown -> focusSeason(season)
        }
        return true
    }

    // Left to Play, Down to the seasons.
    private fun pressOnMore(key: Key): Boolean {
        when (key) {
            Key.DirectionLeft -> playButton.requestFocus()
            Key.DirectionDown -> focusSeason(season)
        }
        return true
    }

    private fun pressOnNoEpisodes(key: Key): Boolean {
        if (key == Key.DirectionLeft) return false
        if (key == Key.DirectionDown) showAbout()
        return true
    }

    // Down from Play reaches the open season's tab; with one season there are no tabs, so its episodes.
    private fun focusSeason(index: Int) {
        if (seasons.size > 1) seasons[index].requestFocus() else focusEpisodes(index)
    }

    // Along the tabs; Up to Play, Down to the season's episodes.
    private fun pressOnTab(index: Int, key: Key): Boolean {
        when (key) {
            Key.DirectionLeft -> seasons.getOrNull(index - 1)?.requestFocus() ?: return false
            Key.DirectionRight -> seasons.getOrNull(index + 1)?.requestFocus()
            Key.DirectionUp -> focusPlay()
            Key.DirectionDown -> focusEpisodes(index)
        }
        return true
    }

    // The episode last focused in a season, else its first.
    fun focusEpisodes(index: Int) {
        if (page.seasons[index].episodes.isEmpty()) return
        episode(EpisodeAt(index, lastInSeason[index] ?: 0)).requestFocus()
    }

    // Along the episodes; Up to the tabs, Down to the description, facts and cast.
    private fun pressOnEpisode(at: EpisodeAt, key: Key): Boolean {
        val count = page.seasons[at.season].episodes.size
        when (key) {
            Key.DirectionLeft -> {
                if (at.episode == 0) return false
                episode(at.copy(episode = at.episode - 1)).requestFocus()
            }
            Key.DirectionRight -> if (at.episode < count - 1) episode(at.copy(episode = at.episode + 1)).requestFocus()
            Key.DirectionUp -> if (seasons.size > 1) seasons[at.season].requestFocus() else focusPlay()
            Key.DirectionDown -> showAbout()
        }
        return true
    }

    // How far the page had scrolled when the description opened.
    private var scrolledBeforeAbout = 0

    // The first section takes focus once the page has drawn it; presses wait meanwhile.
    private fun showAbout() {
        if (!hasAbout) return
        scrolledBeforeAbout = scroll.value
        shade.turn()
        aboutAt = 0
        spot = ShowSpot.About
        gate.close()
    }

    // Up returns to the episodes, the page scrolling back; Down moves focus on to the next section, the page bringing
    // it into view.
    private fun pressOnAbout(key: Key): Boolean {
        when (key) {
            Key.DirectionLeft -> return false
            Key.DirectionUp -> leaveAbout()
            Key.DirectionDown -> aboutRequesters.getOrNull(aboutAt + 1)?.requestFocus()
            else -> Unit
        }
        return true
    }

    // Whether Up has left the description: presses wait until the page is drawn at rest again. The open season's
    // episode last focused, or the words that say there are no episodes, take focus at once, before the description
    // leaves, so no frame is drawn with nothing focused; the episode is then brought into view where it stands at rest.
    var leavingAbout = false
        private set

    // The page goes straight back to where it stood, not by way of its top, which would flash its shade.
    private fun leaveAbout() {
        shade.turn()
        scroll.dispatchRawDelta((scrolledBeforeAbout - scroll.value).toFloat())
        spot = if (noEpisodes) ShowSpot.NoEpisodes else ShowSpot.Episode(EpisodeAt(season, lastInSeason[season] ?: 0))
        leavingAbout = true
        gate.close()
        if (noEpisodes) focusAtRest() else focusEpisodes(season)
    }

    suspend fun leftAbout() {
        leavingAbout = false
        if (noEpisodes) return
        episodeInView(EpisodeAt(season, lastInSeason[season] ?: 0)).bringIntoView()
    }

    // Whether Up is taking focus back to Play on a page a still card's words scrolled: Play takes it once the page is
    // drawn at its top again, so it is brought into view where it then stands. Presses wait meanwhile.
    var returningToPlay by mutableStateOf(false)
        private set

    private fun focusPlay() {
        if (scroll.value == 0) {
            playButton.requestFocus()
            return
        }
        shade.turn()
        scroll.dispatchRawDelta(-scroll.value.toFloat())
        returningToPlay = true
        gate.close()
    }

    fun focusPlayAtTop() {
        returningToPlay = false
        playButton.requestFocus()
    }

    // Back closes More's menu a level at a time; otherwise the page leaves.
    override fun back(): Boolean = more.back()
}
