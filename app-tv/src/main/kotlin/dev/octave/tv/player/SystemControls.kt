package dev.octave.tv.player

import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.coroutineScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaSession
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.octave.player.PlayerPhase
import kotlinx.coroutines.launch

// The one film the session holds. It names no link.
private const val FILM_ID = "film"

// Release is among them, as Media3 ignores a release its player does not offer.
private val READS = intArrayOf(
    Player.COMMAND_RELEASE,
    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
    Player.COMMAND_GET_METADATA,
    Player.COMMAND_GET_TIMELINE,
)
private val TRANSPORT = intArrayOf(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP)
private val SEEKS = intArrayOf(
    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
    Player.COMMAND_SEEK_BACK,
    Player.COMMAND_SEEK_FORWARD,
)

// The system's playback controls, Google Assistant and the media keys the player screen leaves, while the player
// screen is in front. They act through the same controls as the remote's keys, so the band and the reports follow.
// Let go when Octave is put away or the viewer leaves, so no Now Playing card stays on Home for a film.
@OptIn(UnstableApi::class)
@Composable
internal fun SystemControls(request: PlayRequest, controls: PlayerControls) {
    val context = LocalContext.current
    LifecycleStartEffect(controls) {
        val player = ControlsPlayer(controls, nowPlaying(request))
        val session = MediaSession.Builder(context, player).build()
        Players.session = session
        val changes = lifecycle.coroutineScope.launch {
            snapshotFlow { listOf(controls.paused, controls.failed, controls.state, controls.jumps) }
                .collect { player.changed() }
        }
        onStopOrDispose {
            changes.cancel()
            Players.session = null
            session.release()
            // Releasing the session leaves its player to the app.
            player.release()
        }
    }
}

// The title, or for an episode its show with the episode under it.
private fun nowPlaying(request: PlayRequest): MediaItem {
    val metadata = MediaMetadata.Builder()
        .setTitle(request.showName ?: request.title)
        .setSubtitle(request.title.takeIf { request.showName != null })
        .build()
    return MediaItem.Builder().setMediaId(FILM_ID).setMediaMetadata(metadata).build()
}

// What the screen's controls say, as Media3's player, and the system's commands as presses of the remote's keys.
// Stop pauses, keeping the viewer's place.
@OptIn(UnstableApi::class)
private class ControlsPlayer(private val controls: PlayerControls, private val film: MediaItem) :
    SimpleBasePlayer(Looper.getMainLooper()) {
    // The jumps already told: the system reckons where the film is from the last place it heard.
    private var jumpsTold = controls.jumps

    fun changed() = invalidateState()

    override fun getState(): State {
        val durationMs = controls.state.durationMs
        val jumped = controls.jumps != jumpsTold
        jumpsTold = controls.jumps
        val item = MediaItemData.Builder(FILM_ID)
            .setMediaItem(film)
            .setDurationUs(durationMs?.let(Util::msToUs) ?: C.TIME_UNSET)
            .setIsSeekable(durationMs != null)
            .build()
        return State.Builder()
            .setAvailableCommands(commands())
            .setPlaylist(listOf(item))
            .setPlaybackState(playbackState())
            .setPlayWhenReady(!controls.paused, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs(PositionSupplier(::position))
            .setSeekBackIncrementMs(controls.skipMs())
            .setSeekForwardIncrementMs(controls.skipMs())
            .apply { if (jumped) setPositionDiscontinuity(Player.DISCONTINUITY_REASON_SEEK, position()) }
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> =
        act { controls.press(if (playWhenReady) Key.MediaPlay else Key.MediaPause) }

    override fun handleStop(): ListenableFuture<*> = act { controls.press(Key.MediaPause) }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> = act {
        when (seekCommand) {
            Player.COMMAND_SEEK_BACK -> controls.press(Key.MediaRewind)
            Player.COMMAND_SEEK_FORWARD -> controls.press(Key.MediaFastForward)
            else -> controls.state.durationMs?.let { end -> controls.seekTo(positionMs.coerceIn(0, end)) }
        }
    }

    // The system offers only what the film can do now: nothing while it can't play, as with the remote's keys, and no
    // seek until its length is known.
    private fun commands(): Player.Commands {
        val commands = Player.Commands.Builder().addAll(*READS)
        if (controls.failed) return commands.build()
        commands.addAll(*TRANSPORT)
        if (controls.state.durationMs != null) commands.addAll(*SEEKS)
        return commands.build()
    }

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

    // A command sent before the system has heard the film can't play does nothing.
    private fun act(command: () -> Unit): ListenableFuture<*> {
        if (!controls.failed) command()
        return Futures.immediateVoidFuture()
    }

    private fun position(): Long = controls.player?.positionMs() ?: controls.positionMs

    private fun playbackState(): Int {
        if (controls.failed) return Player.STATE_IDLE
        return when (controls.state.phase) {
            PlayerPhase.BUFFERING -> Player.STATE_BUFFERING
            PlayerPhase.READY -> Player.STATE_READY
            PlayerPhase.ENDED -> Player.STATE_ENDED
            PlayerPhase.IDLE, PlayerPhase.FAILED -> Player.STATE_IDLE
        }
    }
}
