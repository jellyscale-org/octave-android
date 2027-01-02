package dev.octave.tv.title

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import dev.octave.tv.sample.SampleContinue
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.sample.episode
import dev.octave.tv.sample.firstReady
import dev.octave.tv.title.stage.PageShade

// A season keeps one shape: still cards where any of its episodes has a still, else text tiles.
internal val SampleSeason.hasStills: Boolean get() = episodes.any { !it.still.isNullOrBlank() }

// Where focus is on a show's page.
internal sealed interface ShowSpot {
    data object Play : ShowSpot

    // Start over beside Resume, restarting the resumed episode from 0:00.
    data object StartOver : ShowSpot

    // Check button beside Play opening the watched menu.
    data object Watched : ShowSpot

    // More, the last of the buttons.
    data object More : ShowSpot

    data class Season(val season: Int) : ShowSpot

    data class Episode(val at: EpisodeAt) : ShowSpot

    // "No episodes yet", in Play's place on a show with none, read as one block.
    data object NoEpisodes : ShowSpot
}

// A show's page: its description, Play, the season tabs and the open season's episodes, then the cast and details on
// their own screen. A season opens as soon as its tab has focus. Select on an episode plays it. Back closes an open menu,
// or the description from Less; otherwise the page leaves.
internal class ShowPageState(
    initialPage: SampleShowPage,
    private val gate: KeyGate,
    val play: (PlayAsk) -> Unit,
    versionChoice: VersionChoice? = null,
    // The title's card in Continue watching, by its id, read as the page is drawn; none where it isn't there.
    private val continuing: (String) -> SampleCard? = { null },
) : TitlePageState {
    var page by mutableStateOf(initialPage)
        private set

    override val id: String get() = page.show.id
    override val name: String get() = page.show.title
    override val kind get() = TitleKind.Show

    // A show with nothing to play: no Play, no seasons, only its words and the words that say so.
    val noEpisodes: Boolean get() = page.seasons.none { it.episodes.isNotEmpty() }

    // The first ready episode on the page; never computes a "next episode" locally so the server stays in charge.
    val first: EpisodeAt get() = page.firstReady() ?: EpisodeAt(0, 0)

    // Local watched state overrides so toggles update the show page immediately while the refreshed server page loads.
    // Declared before `season`/`resumeAt` because initial season reads `targetAt`.
    private val watchedOverrides = mutableStateMapOf<EpisodeAt, Boolean>()
    private val clearedPlaces = mutableStateMapOf<EpisodeAt, Boolean>()

    // Where Continue watching has the show: the place in its episode, and that episode, which comes first.
    val resume: SampleCard? get() = continuing(page.show.id)?.takeIf { resumeAt != null }
    val resumeAt: EpisodeAt?
        get() = continuing(page.show.id)?.firstEpisode?.let(page::resumeEpisode)
            ?.takeIf { page.episode(it).ready && clearedPlaces[it] != true }

    // The server's `continueEpisode`, kept even when not ready so the page says so instead of skipping ahead.
    val continueAt: EpisodeAt?
        get() = page.continueEpisode?.episode?.let(page::resumeEpisode)
            ?.takeIf { clearedPlaces[it] != true }

    // The episode Play or Resume names and acts on: Continue watching first, else the server's `continueEpisode`,
    // else the first ready episode.
    val targetAt: EpisodeAt get() = resumeAt ?: continueAt ?: first

    // Progress and naming for `targetAt`, from Continue watching or the server's `continueEpisode`.
    val activeContinue: SampleContinue?
        get() {
            resume?.let { card ->
                val ep = card.firstEpisode
                val progress = card.progress
                if (ep != null && progress != null) return SampleContinue(ep, progress)
            }
            if (continueAt != null) return page.continueEpisode
            return null
        }

    // The season whose episodes are listed: `targetAt`'s season as the page opens, then the tab with focus.
    var season by mutableIntStateOf(targetAt.season)
        private set

    // Start over follows Resume whenever there is a ready, started episode to restart from 0:00.
    val hasStartOver: Boolean get() = activeContinue?.progress?.started == true && page.episode(targetAt).ready

    // Replaces the page data with a fresh answer from the server after playing or marking watched, keeping focus and
    // the viewer's open season intact.
    fun updateServerPage(next: SampleShowPage) {
        page = next
        watchedOverrides.clear()
        clearedPlaces.clear()
        if (next.seasons.isNotEmpty() && season !in next.seasons.indices) {
            season = targetAt.season.coerceIn(0, next.seasons.lastIndex)
        }
        resetIfTargetChanged()
    }

    // What focus is on in Play's row, or was before it left it: Play, More, or the words where there are no episodes.
    private var button: ShowSpot by mutableStateOf(if (noEpisodes) ShowSpot.NoEpisodes else ShowSpot.Play)

    // What focus was last on in any of the page's own rows.
    private var spot: ShowSpot by mutableStateOf(button)

    val playButton = FocusRequester()
    val startOverButton = FocusRequester()
    val watchedButton = FocusRequester()
    val moreButton = FocusRequester()
    val watchedMenu = ShowWatchedMenu()
    val episodeMenu = SingleWatchedMenuState()
    var offersWatched by mutableStateOf(false)

    fun isEpisodeWatched(at: EpisodeAt): Boolean = watchedOverrides[at] ?: page.episode(at).watched

    fun isSeasonWatched(seasonIndex: Int): Boolean {
        val episodes = page.seasons.getOrNull(seasonIndex)?.episodes.orEmpty()
        return episodes.isNotEmpty() && episodes.indices.all { isEpisodeWatched(EpisodeAt(seasonIndex, it)) }
    }

    fun allRegularWatched(): Boolean {
        val regular = page.seasons.withIndex().filter { it.value.number > 0 }
        val allEpisodes = regular.flatMap { (sIdx, season) -> season.episodes.indices.map { EpisodeAt(sIdx, it) } }
        return allEpisodes.isNotEmpty() && allEpisodes.all(::isEpisodeWatched)
    }

    private fun hasEpisodePlace(at: EpisodeAt): Boolean {
        if (clearedPlaces[at] == true) return false
        return page.episode(at).place != null || resumeAt == at
    }

    data class ForgetInfo(val placeName: String?, val hasWatched: Boolean)

    private fun forgetInfo(episodes: List<EpisodeAt>): ForgetInfo {
        val withPlace = episodes.filter(::hasEpisodePlace)
        val placeName = when (withPlace.size) {
            0 -> null
            1 -> {
                val ep = page.episode(withPlace.single())
                ep.title?.takeIf { it.isNotBlank() } ?: name
            }
            else -> name
        }
        return ForgetInfo(placeName, episodes.any(::isEpisodeWatched))
    }

    fun seasonForgetInfo(seasonIndex: Int): ForgetInfo {
        val episodes = page.seasons.getOrNull(seasonIndex)?.episodes.orEmpty()
        return forgetInfo(episodes.indices.map { EpisodeAt(seasonIndex, it) })
    }

    fun showForgetInfo(): ForgetInfo {
        val regular = page.seasons.withIndex().filter { it.value.number > 0 }
        val allEpisodes = regular.flatMap { (sIdx, season) -> season.episodes.indices.map { EpisodeAt(sIdx, it) } }
        return forgetInfo(allEpisodes)
    }

    fun applyEpisodeWatched(at: EpisodeAt, next: Boolean) {
        watchedOverrides[at] = next
        clearedPlaces[at] = true
        resetIfTargetChanged()
    }

    fun applySeasonWatched(seasonIndex: Int, next: Boolean) {
        val episodes = page.seasons.getOrNull(seasonIndex)?.episodes.orEmpty()
        episodes.indices.forEach {
            val at = EpisodeAt(seasonIndex, it)
            watchedOverrides[at] = next
            clearedPlaces[at] = true
        }
        resetIfTargetChanged()
    }

    fun applyShowWatched(next: Boolean) {
        page.seasons.forEachIndexed { sIdx, season ->
            if (season.number > 0) {
                season.episodes.indices.forEach {
                    val at = EpisodeAt(sIdx, it)
                    watchedOverrides[at] = next
                    clearedPlaces[at] = true
                }
            }
        }
        resetIfTargetChanged()
    }

    fun applyEpisodeWatchedById(id: String, next: Boolean) {
        page.seasons.forEachIndexed { sIdx, season ->
            season.episodes.forEachIndexed { eIdx, episode ->
                if (episode.id == id) applyEpisodeWatched(EpisodeAt(sIdx, eIdx), next)
            }
        }
    }

    // Identifies the episode Play/Resume currently names, so version state and picks never leak to another episode.
    private data class TargetKey(val at: EpisodeAt, val id: String?)

    private val targetKey: TargetKey
        get() {
            val at = targetAt
            return TargetKey(at, page.seasons.getOrNull(at.season)?.episodes?.getOrNull(at.episode)?.id)
        }

    private val initialTargetKey = targetKey

    val targetEpisodeId: String? get() = targetKey.id

    val isTargetReady: Boolean
        get() = page.seasons.getOrNull(targetAt.season)?.episodes?.getOrNull(targetAt.episode)?.ready == true

    // Fetched versions for the current target episode; falls back to `page.versions` only for the first ready
    // episode, which is the episode a page's own `versions` belong to.
    private var loadedFor by mutableStateOf<TargetKey?>(null)
    private var loadedVersions by mutableStateOf<List<SampleVersion>>(emptyList())

    val targetVersions: List<SampleVersion>
        get() = when {
            loadedFor == targetKey -> loadedVersions
            targetAt == first -> page.versions
            else -> emptyList()
        }

    private val targetVersionsKnown: Boolean
        get() = loadedFor == targetKey || (targetAt == first && page.versions.isNotEmpty())

    fun hasLoadedVersionsFor(episodeId: String): Boolean =
        loadedFor == targetKey && targetKey.id == episodeId

    private var pendingChoice: VersionChoice? =
        versionChoice?.takeIf { it.episodeId == null || it.episodeId == initialTargetKey.id }

    private fun pendingChoiceFor(key: TargetKey): VersionChoice? =
        pendingChoice?.takeIf { it.episodeId == null || it.episodeId == key.id }

    // More's versions are those of the episode Play/Resume currently names, and none while another's are kept.
    private val noPicks = VersionPicks(emptyList())
    private val initialVersions = if (targetAt == first) initialPage.versions else emptyList()
    private val initialChoice = pendingChoiceFor(initialTargetKey).also {
        if (initialVersions.isNotEmpty()) pendingChoice = null
    }
    private var picksFor by mutableStateOf(initialTargetKey)
    private var picks by mutableStateOf(picksOf(initialVersions, initialChoice?.currentVersionId))

    val more = MoreMenu(gate, openAt = focusIndex(initialVersions, initialChoice)) {
        if (picksFor == targetKey && isTargetReady) picks else noPicks
    }

    // The versions this play has tried for `triedFor`, while the page was opened by Choose another version.
    private var triedFor: TargetKey? = initialTargetKey.takeIf { versionChoice != null }
    private var tried by mutableStateOf(
        if (pendingChoiceFor(initialTargetKey) != null) versionChoice?.triedVersionIds.orEmpty() else emptyList(),
    )

    private fun picksOf(versions: List<SampleVersion>, pickedId: String?): VersionPicks {
        val index = versions.indexOfFirst { it.id == pickedId }.takeIf { pickedId != null && it >= 0 }
        return VersionPicks(versions, index ?: 0, index?.let(versions::get))
    }

    // The version Choose another version opens More at, where there is another to choose.
    private fun focusIndex(versions: List<SampleVersion>, choice: VersionChoice?): Int? {
        val focusId = choice?.focusVersionId ?: return null
        return versions.indexOfFirst { it.id == focusId }.takeIf { it >= 0 && versions.size > 1 }
    }

    private fun resetIfTargetChanged() {
        val current = targetKey
        if (picksFor == current) return
        picksFor = current
        if (loadedFor != current) {
            loadedFor = null
            loadedVersions = emptyList()
        }
        val nextVersions = if (loadedFor == current) loadedVersions else if (current.at == first) page.versions else emptyList()
        picks = VersionPicks(nextVersions)
        if (triedFor != current) {
            triedFor = null
            tried = emptyList()
        }
        if (pendingChoiceFor(current) == null) {
            pendingChoice = null
        }
    }

    // Applies versions fetched for `episodeId` only if Play/Resume still names that episode, keeping any pick for
    // that same episode if still offered and never moving layout or taking focus from where it is.
    fun updateTargetVersions(episodeId: String, versions: List<SampleVersion>) {
        val current = targetKey
        if (current.id != episodeId) return
        val existing = if (picksFor == current) picks else noPicks
        if (loadedFor == current && existing.versions == versions) return
        val keptPickedId = existing.picked?.id?.takeIf { id -> versions.any { it.id == id } }
        val choice = pendingChoiceFor(current)
        if (choice != null) {
            triedFor = current
            tried = choice.triedVersionIds
            pendingChoice = null
        }
        loadedFor = current
        loadedVersions = versions
        picksFor = current
        picks = picksOf(versions, keptPickedId ?: choice?.currentVersionId)
        focusIndex(versions, choice)?.let(more::openVersionsAt)
    }

    val noEpisodesWords = FocusRequester()
    private val seasonTabs = mutableMapOf<Int, FocusRequester>()

    // The seasons' tabs, scrolled along where they are wider than the screen.
    val tabs = ScrollState(0)
    private val episodes = mutableMapOf<EpisodeAt, FocusRequester>()

    // Each season's row of episodes, scrolled along, and the episode last focused in it: at first, in the target
    // season, the episode Play or Resume names.
    private val episodeRows = mutableMapOf<Int, ScrollState>()
    private val lastInSeason = if (activeContinue != null) {
        mutableMapOf(targetAt.season to targetAt.episode)
    } else {
        mutableMapOf()
    }

    // Whether any season's episodes show stills: its cards scroll the page, and the words over the picture with it.
    val hasStills: Boolean = page.seasons.any { it.hasStills }

    // Whether any episode in any season isn't ready yet, so its words sit straight over the picture.
    val hasNotReadyEpisodes: Boolean = page.seasons.any { season -> season.episodes.any { !it.ready } }

    val rows = PageRows(
        gate,
        page.note,
        page.facts,
        PageShade(wordsRise = hasStills, tileScroll = !hasStills && !noEpisodes),
        own = ::ownRows,
        focusOwn = ::focusOwn,
        focusedIsGone = ::focusedIsGone,
    )

    // With one season there are no tabs; a season with nothing in it yet has no episodes to reach.
    private fun ownRows(): List<PageRow> = listOfNotNull(
        PageRow.Buttons,
        PageRow.Seasons.takeIf { !noEpisodes && page.seasons.size > 1 },
        PageRow.Episodes.takeIf { page.seasons.getOrNull(season)?.episodes?.isNotEmpty() == true },
    )

    private fun focusOwn(row: PageRow) = when (row.takeIf { it in ownRows() }) {
        PageRow.Seasons -> seasonTab(season).requestFocus()
        PageRow.Episodes -> episode(lastEpisode()).requestFocus()
        else -> focusButton()
    }

    // The page read again can come without the season or the episode focus is on, or with nothing left to start over.
    private fun focusedIsGone(): Boolean = when (val last = spot) {
        is ShowSpot.Season -> PageRow.Seasons !in ownRows() || last.season !in page.seasons.indices
        is ShowSpot.Episode -> last.at.episode !in page.seasons.getOrNull(last.at.season)?.episodes.orEmpty().indices
        ShowSpot.StartOver -> noEpisodes || !hasStartOver
        ShowSpot.NoEpisodes -> !noEpisodes
        ShowSpot.Play, ShowSpot.Watched, ShowSpot.More -> noEpisodes
    }

    private fun focusButton() = when (button.takeUnless { noEpisodes }) {
        ShowSpot.StartOver -> if (hasStartOver) startOverButton.requestFocus() else focusAtRest()
        ShowSpot.Watched -> if (offersWatched) watchedButton.requestFocus() else focusAtRest()
        ShowSpot.More -> moreButton.requestFocus()
        else -> focusAtRest()
    }

    // The open season's episode last focused, or its last where it no longer has that one; else its first.
    private fun lastEpisode(): EpisodeAt {
        val last = lastInSeason[season] ?: 0
        return EpisodeAt(season, last.coerceAtMost(page.seasons[season].episodes.lastIndex))
    }

    fun lastEpisodeRequester(): FocusRequester = episode(lastEpisode())

    fun row(season: Int): ScrollState = episodeRows.getOrPut(season) { ScrollState(0) }

    fun seasonTab(season: Int): FocusRequester = seasonTabs.getOrPut(season) { FocusRequester() }

    fun episode(at: EpisodeAt): FocusRequester = episodes.getOrPut(at) { FocusRequester() }

    // Moves return focus to the episode playing now, so Back from the player lands on it.
    fun focusEpisode(episodeId: String) {
        val at = page.seasons.indices.firstNotNullOfOrNull { seasonIndex ->
            val episodeIndex = page.seasons[seasonIndex].episodes.indexOfFirst { it.id == episodeId }
            if (episodeIndex >= 0) EpisodeAt(seasonIndex, episodeIndex) else null
        } ?: return
        season = at.season
        lastInSeason[at.season] = at.episode
        rows.focused(PageRow.Episodes)
    }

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
        rows.focusLast()
    }

    override fun openVersionChoice(choice: VersionChoice): Boolean {
        val current = targetKey
        if (choice.episodeId != null && choice.episodeId != current.id) return false
        val index = targetVersions.indexOfFirst { it.id == choice.focusVersionId }
        if (!more.offersVersions || index < 0) return false
        triedFor = current
        tried = choice.triedVersionIds
        more.openVersionsAt(index)
        return true
    }

    // Whether a season has just opened: presses wait until its episodes are drawn, so Down can reach them.
    var seasonOpening by mutableStateOf(false)
        private set

    // A season's tab with focus opens its season at once.
    fun focused(at: ShowSpot) {
        spot = at
        when (at) {
            is ShowSpot.Season -> {
                rows.focused(PageRow.Seasons)
                openSeason(at.season)
            }
            is ShowSpot.Episode -> {
                rows.focused(PageRow.Episodes)
                lastInSeason[at.at.season] = at.at.episode
            }
            else -> {
                rows.focused(PageRow.Buttons)
                button = at
            }
        }
    }

    private fun openSeason(index: Int) {
        if (index == season) return
        season = index
        seasonOpening = true
        gate.close()
    }

    fun seasonOpened() {
        seasonOpening = false
    }

    // Play or Resume plays its episode in the version chosen in More, where one was chosen for that episode.
    fun playFirst() {
        val at = targetAt
        playEpisode(at, more.picked?.id)
    }

    fun startOver() {
        if (!hasStartOver) return
        val at = targetAt
        playEpisode(at, more.picked?.id, fromStart = true)
    }

    // Plays an episode from its start, or from the server's position for `targetAt`; `versionId` none lets the server
    // choose. More's Version belongs only to `targetAt`, so only that episode carries version choices or picks.
    fun playEpisode(at: EpisodeAt, versionId: String? = null, fromStart: Boolean = false) {
        val facts = page.episode(at)
        // An episode not ready yet doesn't play.
        if (!facts.ready) return
        val place = facts.place?.takeIf { WATCH_CONTROLS_OFFERED && !facts.watched }
        val isTarget = at == targetAt
        val activeProgress = activeContinue?.progress?.takeIf { isTarget }
        val resuming = !fromStart && activeProgress?.started == true
        val offersChoice = isTarget && more.offersVersions
        val current = targetKey
        val ask = PlayAsk(
            facts.title ?: page.show.title,
            // The server's id, or for a sample episode one made from where it is.
            facts.id ?: "${page.show.id}/${at.season}/${at.episode}",
            KIND_EPISODE,
            if (fromStart) null else activeProgress?.watched?.takeIf { resuming } ?: place?.watched,
            fromStart = fromStart || (!resuming && place == null),
            art = page.art,
            showName = page.show.title,
            versionId = versionId,
            versionPicked = versionId != null,
            seasonNumber = page.seasons[at.season].number,
            episodeNumber = facts.number,
            showId = page.show.id,
            triedVersionIds = if (isTarget && triedFor == current) tried else emptyList(),
            readyVersionIds = if (isTarget && targetVersionsKnown) targetVersions.mapNotNull { it.id } else null,
            versionChoiceOffered = offersChoice,
            listedSdr = facts.inSdr,
        )
        if (isTarget) {
            tried = emptyList()
            triedFor = null
        }
        play(ask)
    }

    // Every direction stays on the page, but Left from its leftmost item, which answers false.
    override fun press(key: Key): Boolean {
        if (episodeMenu.isOpen) return true
        if (watchedMenu.open) {
            watchedMenu.press(key)
            return true
        }
        if (more.open) {
            more.press(key)
            return true
        }
        return when (key) {
            Key.DirectionLeft -> moveAlong(-1)
            Key.DirectionRight -> {
                moveAlong(1)
                true
            }
            else -> {
                rows.press(key)
                true
            }
        }
    }

    // Focus moves along its row; answers false at the row's end, where it stays.
    private fun moveAlong(by: Int): Boolean {
        // The words in the buttons' place have nothing beside them.
        if (noEpisodes) return false
        val beside = when (rows.at) {
            PageRow.Buttons -> {
                val buttons = listOfNotNull(
                    playButton,
                    startOverButton.takeIf { hasStartOver },
                    watchedButton.takeIf { offersWatched },
                    moreButton,
                )
                val currentRequester = when (button) {
                    ShowSpot.StartOver -> if (hasStartOver) startOverButton else playButton
                    ShowSpot.Watched -> if (offersWatched) watchedButton else playButton
                    ShowSpot.More -> moreButton
                    else -> playButton
                }
                val current = buttons.indexOf(currentRequester).coerceAtLeast(0)
                buttons.getOrNull(current + by)
            }
            PageRow.Seasons -> (season + by).takeIf { it in page.seasons.indices }?.let(::seasonTab)
            PageRow.Episodes -> {
                val next = lastEpisode().let { it.copy(episode = it.episode + by) }
                next.takeIf { it.episode in page.seasons[season].episodes.indices }?.let(::episode)
            }
            PageRow.Description, PageRow.Cast -> null
        }
        beside?.requestFocus()
        return beside != null
    }

    // Select on a season's tab goes on to its episodes, as Down does.
    fun enterEpisodes() {
        if (PageRow.Episodes in ownRows()) rows.enter(PageRow.Episodes)
    }

    override fun back(): Boolean {
        if (episodeMenu.isOpen) {
            episodeMenu.close()
            return true
        }
        if (watchedMenu.open) {
            if (!watchedMenu.backFromConfirm()) {
                watchedMenu.close()
            }
            return true
        }
        return more.back() || rows.back()
    }
}
