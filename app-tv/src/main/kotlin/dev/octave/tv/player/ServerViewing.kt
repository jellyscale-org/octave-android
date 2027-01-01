package dev.octave.tv.player

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.catalog.TitleDetails
import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.playback.CallBeside
import dev.octave.playback.CallWait
import dev.octave.playback.Clock
import dev.octave.playback.PictureLimit
import dev.octave.playback.PlaybackSession
import dev.octave.playback.PlaybackState
import dev.octave.playback.PlaybackTarget
import dev.octave.playback.PlayerPoint
import dev.octave.session.ServerAddress
import dev.octave.tv.PlaybackRuntime
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel

internal const val NOT_SIGNED_IN = "not-signed-in"

// How a viewing reaches the server. Tests hand in their own clock and device.
internal object ServerPlaying {
    // Only moves forwards, asleep or not.
    var clock: Clock = Clock { SystemClock.elapsedRealtime() }

    // How a viewing waits for a slow call while its film plays.
    var callWait: CallWait = CallBeside()

    // What this TV plays, asked afresh for each Play, on the reporting thread.
    var device: (Context) -> DeviceStatement = ::deviceStatement

    // What this TV confirmed it cannot play, for the statement of every Play.
    var failed: FailedPaths
        get() = PlaybackRuntime.failed
        set(value) {
            PlaybackRuntime.failed = value
        }

    // What this TV does with sound, asked once for the Audio column, off the main thread.
    var tvSound: (Context) -> TvSound = ::readTvSound

    // One thread for every viewing, so a viewing's end is sent after whatever it sent before, even once its screen
    // has gone, and before the next viewing's Play.
    val reports: Executor
        get() = PlaybackRuntime.reports
}

// One viewing of a title's film from the signed-in server, from Play until the viewer leaves the player: the Playback
// library's session, every call sent on the reporting thread. Its states arrive in `states`, none once the viewing has
// stopped. The account it starts under is the one every call goes with, so a stop queued after the player leaves cannot
// reach another account's server. A TV holding no sign-in hears at once that it must sign in.
// `subtitleTrackId`: the subtitle picked earlier in this play, kept as Android rebuilt the app; `subtitlesOff`: the
// viewer turned subtitles off in it. `limitOff`: the viewer asked earlier in this play to play without the picture
// limit. `limit`: this TV's picture limit, asked on the reporting thread for each Play.
internal class ServerViewing(
    source: PlaySource.Server,
    startMs: Long?,
    subtitleTrackId: String? = null,
    subtitlesOff: Boolean = false,
    limitOff: Boolean = false,
    limit: () -> PictureLimit? = { null },
    device: () -> DeviceStatement,
) {
    private val signedIn = source.signIns.active.value
    val server: ServerAddress? = signedIn?.server
    private val heardStates = Channel<PlaybackState>(Channel.UNLIMITED)
    val states: ReceiveChannel<PlaybackState> get() = heardStates

    // Whether the picture is sent in HDR, as Play's answer says before `states` says it plays; null until then, and
    // again as another Play is to be asked.
    var sentHdr by mutableStateOf<Boolean?>(null)
        private set

    @Volatile
    private var stopped = false

    private val languages = signedIn?.let { ServerLanguages(it, source.titleId) }

    private val session = signedIn?.let { signIn ->
        PlaybackSession(
            calls = SignedInPlayback(signIn),
            server = signIn.server,
            clock = ServerPlaying.clock,
            target = PlaybackTarget(
                source.titleId,
                source.versionId,
                startMs,
                subtitleTrackId,
                subtitlesOff,
                versionPicked = source.versionPicked,
                limitOff = limitOff,
            ),
            device = device,
            onState = ::heard,
            languages = languages,
            limit = limit,
            callWait = ServerPlaying.callWait,
            onAnswered = { sentHdr = it.picture.shown != "sdr" },
        )
    }

    // The calls of this viewing that wait on the reporting thread or are on the wire. A tick meanwhile is never queued:
    // a tick that waited behind a report would send a sample older than a viewer's action that came after it, once
    // that action is waiting behind the same report. The session is handed every sample as it is taken, for the reports
    // it makes while a call of its own waits on the server, so what it holds is never older than what is queued.
    private val waiting = AtomicInteger(0)

    // Only the newest change waits to be sent.
    private val changeWaiting = AtomicReference<PlayerPoint?>(null)

    // The title the session hears the tracks of, none where it didn't come.
    suspend fun title(again: Boolean): TitleDetails? = languages?.title(again)?.await()

    fun leaveOutSigns(trackId: String) = send { it.leaveOutSigns(trackId) }

    fun start() {
        if (session == null) return heard(PlaybackState.Refused(NOT_SIGNED_IN, Action.SIGN_IN))
        send { it.start() }
    }

    fun tick(point: PlayerPoint) {
        session?.sample(point)
        // Nothing of this viewing waits, so this sample is the newest there is.
        if (waiting.get() == 0) send { it.tick(point) }
    }

    fun changed(point: PlayerPoint) {
        session?.sample(point)
        if (changeWaiting.getAndSet(point) != null) return
        send { open -> changeWaiting.getAndSet(null)?.let(open::changed) }
    }

    // The screen starts again at once, though the session may hear of it late.
    fun retry(paused: Boolean) {
        sentHdr = null
        send { it.retry(paused) }
    }

    fun playWithoutLimit() = send { it.playWithoutLimit() }

    // Both heard at once, ahead of a report still on the wire, so its answer is judged by where the viewer is now.
    fun putAway() {
        session?.putAway()
    }

    fun comeBack() {
        session?.comeBack()
    }

    // Heard at once, so that a Play still being asked under the limit before brings nothing.
    fun relimit(point: PlayerPoint) {
        session?.halt()
        sentHdr = null
        session?.sample(point)
        send { it.relimit(point) }
    }

    fun chooseAudio(trackId: String, point: PlayerPoint) {
        session?.sample(point)
        send { it.chooseAudio(trackId, point) }
    }

    fun keepAudio(trackId: String?, point: PlayerPoint? = null) {
        if (point != null) session?.sample(point)
        send { it.keepAudio(trackId, point) }
    }

    fun chooseSubtitles(trackId: String, point: PlayerPoint) {
        session?.sample(point)
        send { it.chooseSubtitles(trackId, point) }
    }

    // The new playback's subtitle is loaded: it replaces the one playing, from where the viewer is now.
    fun takeOver(link: String, point: PlayerPoint) = send { it.takeOver(link, point) }

    fun keepSubtitles(trackId: String) = send { it.keepSubtitles(trackId) }

    fun clearSubtitles() = send { it.clearSubtitles() }

    // The point names its link, so the session drops a failure of a playback it has since replaced. `onPicture`: the
    // player's decoder of the picture is what failed.
    fun playerFailed(point: PlayerPoint, onPicture: Boolean) {
        session?.sample(point)
        send { it.playerFailed(point, onPicture) }
    }

    // Heard at once, ahead of any report still on the wire, so nothing plays again while delivery is checked.
    fun halt() {
        session?.halt()
    }

    // Checks whether the server still answers for the current playback, with a short timeout and no lock waiting on
    // in-flight reports.
    fun checkDelivery(): Boolean = session?.checkDelivery() == true

    // The film waited past its bound and stops where the sample says. Heard at once, ahead of a Play or a report still on
    // the wire, whose answer could otherwise start the film again behind the message.
    fun stopHere(point: PlayerPoint) {
        session?.halt()
        send { it.stopHere(point) }
    }

    // The sample is bound to its playback by its link: the session drops it if a replacement beat this stop.
    fun stop(positionMs: Long?, link: String? = null) {
        stopped = true
        // Heard at once, ahead of a report still on the wire, whose answer could otherwise start the film again.
        session?.leave()
        // The next viewing's Play waits behind this one's calls.
        languages?.leave()
        send { it.stop(positionMs, link) }
    }

    private fun send(call: (PlaybackSession) -> Unit) {
        val open = session ?: return
        waiting.incrementAndGet()
        ServerPlaying.reports.execute {
            try {
                call(open)
            } finally {
                waiting.decrementAndGet()
            }
        }
    }

    private fun heard(state: PlaybackState) {
        if (state == PlaybackState.Starting || state == PlaybackState.Restarting) sentHdr = null
        if (!stopped) heardStates.trySend(state)
    }
}
