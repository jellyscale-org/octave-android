package dev.octave.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TitleData
import dev.octave.tv.library.titlePlayableHere
import dev.octave.tv.library.placeIn
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.player.PlayRequest
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.playRequestSaver
import dev.octave.tv.player.request
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.title.LoadingPage
import dev.octave.tv.title.MessagePage
import dev.octave.tv.title.ShowPageState
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.TitlePageState
import dev.octave.tv.title.VersionChoice
import dev.octave.tv.title.loadedPage
import dev.octave.tv.title.openingPage
import dev.octave.tv.title.titlePageSaver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// What lies over every other screen: a film playing, and a film's or show's page. Each keeps the screen it was opened
// from where it was, underneath. Presses wait in the gate while one replaces another.
internal class ShellLayers(
    private val library: Library,
    private val gate: KeyGate,
    private val lists: LibraryLists,
) {
    // A film playing, over everything else. The page it was played from keeps its place underneath.
    var playing by mutableStateOf<PlayRequest?>(null)
        private set

    // A film's or show's page, over everything else. The screen it was opened from keeps its place underneath.
    var page by mutableStateOf<TitlePageState?>(null)
        private set

    // Monotonic counter so a stale show-page refresh never overwrites a newer play or watched mark.
    private var showRefreshAsks = 0

    // A page shows Resume where Continue watching has its title, as it stands when the page is drawn.
    private val continuing: (String) -> SampleCard? = { lists.continuing.placeIn(it) }

    // Presses wait until the player, or the page it closes to, has its opening focus. A library that plays nothing
    // leaves the page as it is.
    fun play(ask: PlayAsk) {
        playing = ask.request(library.plays) ?: return
        gate.close()
    }

    // Moves directly to the next episode inside the player without returning to the screen underneath, and updates
    // focus on an open show page so Back lands on that episode.
    fun playNext(ask: PlayAsk) {
        val next = ask.request(library.plays) ?: return
        (page as? ShowPageState)?.takeIf { it.id == ask.showId }?.focusEpisode(ask.titleId)
        playing = next
        gate.close()
    }

    fun stopPlaying() {
        playing = null
        gate.close()
    }

    // Shows the title's page for a play: the page underneath it stays where it was, updated for `choice` when Choose
    // another version asked for it; otherwise a fresh page opens for the play's title, or re-reads it when `reload`.
    private fun showTitleOf(request: PlayRequest, choice: VersionChoice? = null, reload: Boolean = false) {
        val titleId = if (request.kind == KIND_EPISODE) request.showId else request.titleId
        if (titleId == null) {
            gate.close()
            return
        }
        val titleName = if (request.kind == KIND_EPISODE) request.showName ?: request.title else request.title
        val titleKind = if (request.kind == KIND_EPISODE) TitleKind.Show else TitleKind.Film
        val scopedChoice = if (request.kind == KIND_EPISODE) choice?.copy(episodeId = request.titleId) else choice
        val shown = page
        if (!reload && shown != null && shown.id == titleId && (scopedChoice == null || shown.openVersionChoice(scopedChoice))) {
            gate.close()
            return
        }
        page = openingPage(titleId, titleName, titleKind, library, gate, ::play, scopedChoice, continuing)
        gate.close()
    }

    // Reloads an open show page from the server so `continueEpisode` and watched states reflect the latest answer
    // after playing or marking watched, without resetting focus or the viewer's open season.
    fun refreshShowPage(
        id: String,
        scope: CoroutineScope,
        context: android.content.Context,
        after: CoroutineDispatcher = Dispatchers.IO,
    ) {
        val target = page as? ShowPageState ?: return
        if (target.id != id) return
        val appContext = context.applicationContext
        val ask = ++showRefreshAsks
        scope.launch {
            withContext(after) {}
            val loaded = withContext(Dispatchers.IO) {
                library.titlePlayableHere(id, TitleKind.Show) { ServerPlaying.device(appContext) }
            }
            if (ask != showRefreshAsks || page !== target) return@launch
            val fresh = (loaded as? Loaded.Ready)?.value as? TitleData.Show ?: return@launch
            target.updateServerPage(fresh.page)
        }
    }

    fun leavePlayerToTitle(request: PlayRequest, reload: Boolean = false) {
        playing = null
        showTitleOf(request, reload = reload)
    }

    fun chooseAnotherVersion(request: PlayRequest, choice: VersionChoice) {
        playing = null
        showTitleOf(request, choice)
    }

    // Presses wait until the page has its opening focus, or the screen left has its place back.
    fun openPage(id: String, name: String, kind: TitleKind?) {
        page = openingPage(id, name, kind, library, gate, ::play, continuing = continuing)
        gate.close()
    }

    // A page waiting for the server is filled once it answers. Back meanwhile closes it, and the answer is dropped.
    @Composable
    fun FillWaitingPage() {
        val waiting = page as? LoadingPage
        val context = LocalContext.current.applicationContext
        LaunchedEffect(waiting) {
            val opening = waiting ?: return@LaunchedEffect
            val loaded = withContext(Dispatchers.IO) {
                library.titlePlayableHere(opening.id, opening.kind) { ServerPlaying.device(context) }
            }
            page = loadedPage(opening.id, opening.name, opening.kind, loaded, gate, ::play, opening.versionChoice, continuing)
            // Under a film, as when Android rebuilds Octave mid-film, the page takes no focus: presses stay the player's.
            if (playing == null) gate.close()
        }
    }

    fun retryPage() {
        val shown = page as? MessagePage ?: return
        page = LoadingPage(shown.id, shown.name, shown.kind)
        gate.close()
    }

    fun closePage() {
        page = null
        gate.close()
    }

    fun closeShownPage(): Boolean {
        if (page == null) return false
        closePage()
        return true
    }

    // Back on a page steps out a part at a time, then closes it.
    fun pageBack(): Boolean {
        val shown = page ?: return false
        if (!shown.back()) closePage()
        return true
    }

    internal companion object {
        // Kept across Android rebuilding the screen: the film playing and the page open, each as its own saver keeps it.
        fun saver(library: Library, gate: KeyGate, lists: LibraryLists): Saver<ShellLayers, Any> {
            val playingSaver = playRequestSaver(library.plays)
            return Saver(
                save = { layers ->
                    val playing = with(playingSaver) { save(layers.playing) }
                    val page = with(titlePageSaver(library, gate, layers::play, layers.continuing)) { save(layers.page) }
                    listOf(playing, page)
                },
                restore = { saved ->
                    val (playing, page) = saved as List<*>
                    ShellLayers(library, gate, lists).also { layers ->
                        val pageSaver = titlePageSaver(library, gate, layers::play, layers.continuing)
                        layers.playing = playing?.let(playingSaver::restore)
                        // The page saver saved a list of strings, as it is given back.
                        @Suppress("UNCHECKED_CAST")
                        val savedPage = page as List<String>?
                        layers.page = savedPage?.let(pageSaver::restore)
                    }
                },
            )
        }
    }
}

@Composable
internal fun rememberShellLayers(library: Library, gate: KeyGate, lists: LibraryLists): ShellLayers =
    rememberSaveable(saver = ShellLayers.saver(library, gate, lists)) { ShellLayers(library, gate, lists) }
