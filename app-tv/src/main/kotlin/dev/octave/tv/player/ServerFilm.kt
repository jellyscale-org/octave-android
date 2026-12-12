package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.playback.PlaybackState
import dev.octave.playback.PlayerPoint
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.session.serverClient
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.Loaded
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

// How often the player is asked whether a report is due; the Playback library sends one every 10 s playing and every
// 30 s paused.
private const val TICK_MS = 1_000L

// A title's own film from the signed-in server, as the Playback library says it plays: its link loaded into the
// player, and reports as the binding gate asks. The library is asked about once a second while
// Octave is in front whether a report is due; it reports at once when the viewer pauses, plays or moves, when Octave
// is put away and when it comes back; and a last time as the viewer leaves, before the playback ends.
internal class ServerFeed(
    private val request: PlayRequest,
    source: PlaySource.Server,
    private val controls: PlayerControls,
    device: () -> DeviceStatement,
) : FilmFeed {
    override var link by mutableStateOf<FilmLink?>(null)
        private set

    // The server said the TV must sign in again.
    var signInEnded by mutableStateOf(false)
        private set

    private val viewing = ServerViewing(source, request.positionMs, device)

    // Session's client for the server's media links: it sends no credential, reaches only the server's origin and
    // follows no redirect.
    private val client: OkHttpClient? = viewing.server?.let(::serverClient)

    // Whether the viewer has seen the film start, and whether Octave has been in front before.
    private var begun = false
    private var inFrontBefore = false

    fun start() = viewing.start()

    // Follows what the server says plays, on the screen's own thread.
    suspend fun follow() {
        for (state in viewing.states) heard(state)
    }

    fun stop() {
        val last = point(paused = true)
        viewing.stop(last.positionMs, last.link)
    }

    fun tick() {
        if (controls.player == null) return
        viewing.tick(point(paused = controls.paused))
    }

    // The viewer paused, played or moved: `paused` is what they asked for, which the player's state may not show yet.
    fun changed(paused: Boolean) = viewing.changed(point(paused))

    // Put away, the player is let go, so the film is paused where it was.
    fun putAway() = viewing.changed(point(paused = true))

    // Back in front, the film waits paused; the server hears at once, and says if it ended the playback meanwhile.
    fun inFront() {
        if (inFrontBefore) viewing.changed(point(paused = true))
        inFrontBefore = true
    }

    // The player stopped with an error.
    fun playerFailed() = viewing.playerFailed(point(paused = true))

    // A sample bound to the link of the player it was read from, so the session drops it once a new playback has
    // replaced that player's. A new link can be heard before the screen replaces the player, so it is never the
    // link heard last.
    private fun point(paused: Boolean) = PlayerPoint(positionMs(), paused, controls.playerLink)

    override fun tryAgain() {
        drop()
        viewing.retry(paused = false)
    }

    private fun positionMs(): Long? = controls.player?.positionMs() ?: request.positionMs

    private fun heard(state: PlaybackState) {
        when (state) {
            PlaybackState.Starting -> drop()
            is PlaybackState.Playing -> play(state)
            is PlaybackState.Refused -> refused(state)
            // A delivery this release does not know: the general words, with Back, and no claim about this device.
            PlaybackState.UnknownDelivery -> {
                drop()
                controls.unplayable = Unplayable.Refused(Loaded.Problem(GENERAL_REASON, Action.CHOOSE_ANOTHER))
            }
            PlaybackState.Failed -> {
                drop()
                controls.unplayable = Unplayable.OnThisDevice
            }
        }
    }

    // A new playback replaces the one before it, as after the server ended one while the viewer watched.
    private fun play(state: PlaybackState.Playing) {
        val reader = client ?: return
        val started = state.playback
        // "Resumed at" only as the film first starts.
        if (!begun) {
            controls.resumedAt = started.playerStartMs.takeIf { it > 0 }
            controls.positionMs = started.playerStartMs
        }
        begun = true
        // With no player open, the new playback's start is the place, on its own clock. An open player keeps the place
        // until the screen replaces it.
        if (controls.player == null) {
            request.positionMs = started.playerStartMs
            controls.playerLink = started.link.url
        }
        link = FilmLink(started.link.url, reader, started.playerStartMs, state.startPaused)
    }

    private fun refused(state: PlaybackState.Refused) {
        drop()
        if (state.action == Action.SIGN_IN) {
            signInEnded = true
            return
        }
        controls.unplayable = Unplayable.Refused(Loaded.Problem(state.reason, state.action))
    }

    // The picture stops: nothing plays until the server says what does.
    private fun drop() {
        link = null
        controls.state = PlayerState()
    }
}

@Composable
internal fun serverFeed(
    request: PlayRequest,
    source: PlaySource.Server,
    controls: PlayerControls,
    onSignInEnded: () -> Unit,
): FilmFeed {
    val context = LocalContext.current.applicationContext
    val feed = remember(request) {
        ServerFeed(request, source, controls) { ServerPlaying.device(context) }
    }
    val signInEnded by rememberUpdatedState(onSignInEnded)
    DisposableEffect(feed) {
        controls.serverJudges = true
        controls.onMoved = feed::changed
        feed.start()
        onDispose { feed.stop() }
    }
    LaunchedEffect(feed) { feed.follow() }
    LifecycleStartEffect(feed) {
        feed.inFront()
        onStopOrDispose {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) feed.putAway()
        }
    }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val inFront = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(feed, inFront) {
        if (!inFront) return@LaunchedEffect
        while (true) {
            delay(TICK_MS)
            feed.tick()
        }
    }
    LaunchedEffect(feed, controls.state.phase) {
        if (controls.state.phase == PlayerPhase.FAILED) feed.playerFailed()
    }
    LaunchedEffect(feed.signInEnded) {
        if (feed.signInEnded) signInEnded()
    }
    return feed
}
