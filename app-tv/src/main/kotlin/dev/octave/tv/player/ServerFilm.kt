package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.playback.PlaybackState
import dev.octave.playback.StartedPlayback
import dev.octave.playback.PlayerPoint
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.session.serverClient
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.Loaded
import dev.octave.tv.signin.shownAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

// How often the session is asked whether a report is due; a bad Play answer cannot ask for faster than this
// deliberate one-second engineering minimum. Playback sends reports at the cadence Play asks for.
private const val TICK_MS = 1_000L

// A title's own film from the signed-in server, as the Playback library says it plays: its link loaded into the
// player, and reports as the binding gate asks. The library is asked about once a second, in front and hidden,
// whether a report is due; it reports at once when the viewer pauses, plays or moves, when Octave is put away and
// when it comes back; and a last time as the viewer leaves, before the playback ends.
internal class ServerFeed(
    private val request: PlayRequest,
    private val source: PlaySource.Server,
    private val controls: PlayerControls,
    device: () -> DeviceStatement,
    private val readTvSound: () -> TvSound,
) : FilmFeed {
    override var link by mutableStateOf<FilmLink?>(null)
        private set

    // The server said the TV must sign in again.
    var signInEnded by mutableStateOf(false)
        private set

    private val viewing = ServerViewing(source, request.positionMs, device)

    override val address: String? = viewing.server?.let(::shownAddress)

    // The film waited past its bound and stopped: what the server says is not for the screen until Try again.
    private var halted = false

    // Session's client for the server's media links: it sends no credential, reaches only the server's origin and
    // follows no redirect.
    private val client: OkHttpClient? = viewing.server?.let(::serverClient)

    // Whether the viewer has seen the film start, whether Octave is in front, and whether it has been before.
    private var begun = false
    private var front = false
    private var inFrontBefore = false

    // For the Audio column: the title's audio tracks, where Play takes a pick, the playback playing, and the track last
    // picked that the server couldn't send.
    private var titleTracks: TitleSound? = null
    private var playing: StartedPlayback? = null
    private var refusedAudio: String? = null

    // The server ended the playback and a new one is asked: no track is known to play until it comes.
    private var restarting = false

    // How this TV handles each sound format, for the notes before choosing; none until it is read.
    private var tvSound: TvSound? = null

    fun start() = viewing.start()

    // The title's audio tracks are asked once, beside the first Play, never before it. What this TV does with sound is
    // asked with them, for the notes that say how a track plays before it is chosen.
    suspend fun lookUpSound() {
        titleTracks = withContext(Dispatchers.IO) { titleSound(source.signIns, source.titleId) }
        tvSound = withContext(Dispatchers.IO) { readTvSound() }
        showAudio()
    }

    // A sound system switched on or off: what this TV does with sound is read again, and the notes with it, as they
    // follow what the player actually does.
    suspend fun followSoundOutput() {
        snapshotFlow { controls.state.soundOutputChanges }.drop(1).collect {
            tvSound = withContext(Dispatchers.IO) { readTvSound() }
            showAudio()
        }
    }

    // The viewer picked a track the player can't switch to itself: it plays in a new playback, from where they are.
    fun pickAudio(trackId: String) {
        refusedAudio = null
        showAudio()
        viewing.chooseAudio(trackId, point(controls.paused))
    }

    // The viewer switched to a track inside the file playing.
    fun keepAudio(trackId: String) {
        refusedAudio = null
        showAudio()
        viewing.keepAudio(trackId)
    }

    // Follows what the server says plays, on the screen's own thread.
    suspend fun follow() {
        for (state in viewing.states) heard(state)
    }

    fun stop() {
        val last = point(paused = true)
        viewing.stop(last.positionMs, last.link)
    }

    // Hidden, the player is gone, so the place is the last one the session was given; the report still says paused.
    fun tick() = viewing.tick(point(paused = !front || controls.paused))

    // The viewer paused, played or moved: `paused` is what they asked for, which the player's state may not show yet.
    fun changed(paused: Boolean) = viewing.changed(point(paused))

    // Put away, the player is let go, so the film is paused where it was.
    fun putAway() {
        front = false
        viewing.changed(point(paused = true))
    }

    // Back in front, the film waits paused; the server hears at once, and says if it ended the playback meanwhile.
    fun inFront() {
        if (inFrontBefore) viewing.changed(point(paused = true))
        inFrontBefore = true
        front = true
    }

    // The player stopped with an error.
    fun playerFailed() = viewing.playerFailed(point(paused = true))

    // A sample bound to the link of the player it was read from, so the session drops it once a new playback has
    // replaced that player's. A new link can be heard before the screen replaces the player, so it is never the
    // link heard last.
    private fun point(paused: Boolean) = PlayerPoint(positionMs(), paused, controls.playerLink)

    override fun tryAgain() {
        halted = false
        drop()
        viewing.retry(paused = false)
    }

    override fun stopHere() {
        val last = point(paused = true)
        halted = true
        drop()
        viewing.stopHere(last)
    }

    private fun positionMs(): Long? = controls.player?.positionMs() ?: request.positionMs

    private fun heard(state: PlaybackState) {
        if (halted) return
        when (state) {
            PlaybackState.Starting -> drop()
            PlaybackState.Restarting -> {
                restarting = true
                showAudio()
            }
            is PlaybackState.Playing -> play(state)
            is PlaybackState.Refused -> refused(state)
            // What plays goes on; the picked row says the track isn't available.
            is PlaybackState.AudioRefused -> {
                refusedAudio = state.trackId
                showAudio()
            }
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
        playing = started
        restarting = false
        // Every Play of this viewing asks for the pick the session holds, and the answer names it.
        controls.pickedAudio = started.selectedAudioTrackId
        showAudio()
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
        playing = null
        showAudio()
        controls.state = PlayerState()
    }

    private fun showAudio() {
        val started = playing
        if (started == null) {
            controls.serverAudio = null
            return
        }
        val tracks = titleTracks?.get(started.versionId).orEmpty()
        controls.serverAudio = if (tracks.isEmpty()) null else ServerAudio(tracks, started, refusedAudio, restarting, tvSound)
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
        ServerFeed(request, source, controls, { ServerPlaying.device(context) }, { ServerPlaying.tvSound(context) })
    }
    val signInEnded by rememberUpdatedState(onSignInEnded)
    DisposableEffect(feed) {
        controls.serverJudges = true
        controls.onMoved = feed::changed
        controls.onPickAudio = feed::pickAudio
        controls.onKeepAudio = feed::keepAudio
        feed.start()
        onDispose { feed.stop() }
    }
    LaunchedEffect(feed) { feed.follow() }
    LaunchedEffect(feed) { feed.lookUpSound() }
    LaunchedEffect(feed) { feed.followSoundOutput() }
    LifecycleStartEffect(feed) {
        feed.inFront()
        onStopOrDispose {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) feed.putAway()
        }
    }
    LaunchedEffect(feed) {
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
