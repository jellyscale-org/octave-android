package dev.octave.tv.player

import android.content.Context
import android.os.SystemClock
import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.playback.PlaybackSession
import dev.octave.playback.PlaybackState
import dev.octave.playback.PlaybackTarget
import dev.octave.playback.PlayerPoint
import dev.octave.session.ServerAddress
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel

internal const val NOT_SIGNED_IN = "not-signed-in"

// How a viewing reaches the server. Tests hand in their own clock and device.
internal object ServerPlaying {
    // Only moves forwards, asleep or not.
    var clock: Clock = Clock { SystemClock.elapsedRealtime() }

    // What this TV plays, asked afresh for each Play, on the reporting thread.
    var device: (Context) -> DeviceStatement = ::deviceStatement

    // One thread for every viewing, so a viewing's end is sent after whatever it sent before, even once its screen
    // has gone, and before the next viewing's Play.
    val reports: Executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "octave-playback").apply { isDaemon = true }
    }
}

// One viewing of a title's film from the signed-in server, from Play until the viewer leaves the player: the Playback
// library's session, every call sent on the reporting thread. Its states arrive in `states`, none once the viewing has
// stopped. A TV holding no sign-in hears at once that it must sign in.
internal class ServerViewing(source: PlaySource.Server, startMs: Long?, device: () -> DeviceStatement) {
    val server: ServerAddress? = source.signIns.signedIn.value.lastOrNull()?.server
    private val heardStates = Channel<PlaybackState>(Channel.UNLIMITED)
    val states: ReceiveChannel<PlaybackState> get() = heardStates

    @Volatile
    private var stopped = false

    private val session = server?.let { address ->
        PlaybackSession(
            calls = SignedInPlayback(source.signIns),
            server = address,
            clock = ServerPlaying.clock,
            target = PlaybackTarget(source.titleId, startMs = startMs),
            device = device,
            onState = ::heard,
        )
    }

    // A tick waits behind a slow answer; the ones meanwhile add nothing.
    private val tickWaiting = AtomicBoolean(false)

    // Only the newest change waits to be sent.
    private val changeWaiting = AtomicReference<PlayerPoint?>(null)

    // The link of the playback the session holds now, as the reporting thread last heard it.
    @Volatile
    private var playingLink: String? = null

    fun start() {
        if (session == null) return heard(PlaybackState.Refused(NOT_SIGNED_IN, Action.SIGN_IN))
        send { it.start() }
    }

    fun tick(point: PlayerPoint) {
        if (!tickWaiting.compareAndSet(false, true)) return
        send { open ->
            tickWaiting.set(false)
            open.tick(point)
        }
    }

    fun changed(point: PlayerPoint) {
        if (changeWaiting.getAndSet(point) != null) return
        send { open -> changeWaiting.getAndSet(null)?.let(open::changed) }
    }

    fun retry(paused: Boolean) = send { it.retry(paused) }

    // A failure of a link the session has since replaced belongs to a playback already ended: the library would judge
    // the new one by it. Every call runs on the reporting thread, so the link can't change between this check and the
    // call. shortcut: the Playback library's playerFailed names no playback; let it take one once the library can.
    fun playerFailed(point: PlayerPoint, link: String) = send { open ->
        if (link == playingLink) open.playerFailed(point)
    }

    fun stop(positionMs: Long?) {
        stopped = true
        send { it.stop(positionMs) }
    }

    private fun send(call: (PlaybackSession) -> Unit) {
        val open = session ?: return
        ServerPlaying.reports.execute { call(open) }
    }

    private fun heard(state: PlaybackState) {
        if (state is PlaybackState.Playing) playingLink = state.playback.link.url
        if (!stopped) heardStates.trySend(state)
    }
}
