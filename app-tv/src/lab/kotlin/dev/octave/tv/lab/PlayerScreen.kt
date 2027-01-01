package dev.octave.tv.lab

import android.net.Uri
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.octave.player.DolbyVisionProfile7Mode
import dev.octave.player.Media
import dev.octave.player.PlayerPhase
import dev.octave.player.VideoPlayer
import dev.octave.tv.player.Behind
import dev.octave.tv.player.WaitingO
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.io.File

private const val SEEK_STEP_MS = 10_000L
private const val TEST_SPEED = 1.5f

// What shows over the picture: the facts, device capabilities & statement, nothing, or the app's mid-film loader,
// held up over a picture that never waits so that it can be judged over any frame.
private enum class Over { Facts, Device, Nothing, Loader }

/**
 * Select plays or pauses, Left and Right seek, Up cycles facts, device capabilities, nothing, and the app's mid-film
 * loader, Down switches between normal speed and 1.5x, Menu plays the next sound track.
 */
@Composable
internal fun PlayerScreen(
    file: File,
    client: OkHttpClient,
    dvMode: DolbyVisionProfile7Mode = DolbyVisionProfile7Mode.OFF,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember(client) { VideoPlayer(context, client) }
    var state by remember { mutableStateOf(player.state) }
    var capabilities by remember { mutableStateOf<LabCapabilitiesReport?>(null) }
    var positionMs by remember { mutableLongStateOf(0) }
    var askedSpeed by remember { mutableFloatStateOf(1f) }
    var over by remember { mutableStateOf(Over.Facts) }
    val focus = remember { FocusRequester() }

    DisposableEffect(player, dvMode) {
        player.setListener { state = it }
        player.load(Media(Uri.fromFile(file).toString(), dolbyVisionProfile7Mode = dvMode))
        onDispose { player.release() }
    }
    LaunchedEffect(context, state.soundOutputChanges) {
        capabilities = readLabCapabilities(context)
    }
    LaunchedEffect(player) {
        focus.requestFocus()
        while (true) {
            positionMs = player.positionMs()
            delay(250)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    BackHandler(onBack = onBack)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                // A held key repeats a seek only; nothing else may flicker.
                val firstPress = event.nativeKeyEvent.repeatCount == 0
                when (event.key) {
                    Key.DirectionLeft -> player.seekBy(-SEEK_STEP_MS)
                    Key.DirectionRight -> player.seekBy(SEEK_STEP_MS)
                    Key.DirectionUp -> if (firstPress) over = Over.entries[(over.ordinal + 1) % Over.entries.size]
                    Key.DirectionDown -> if (firstPress) askedSpeed = player.toggleSpeed(askedSpeed)
                    Key.Menu -> if (firstPress) player.nextAudioTrack()
                    Key.DirectionCenter, Key.Enter -> if (firstPress) player.playOrPause()
                    else -> return@onKeyEvent false
                }
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        val shape = state.pictureAspectRatio?.let { Modifier.aspectRatio(it) } ?: Modifier.fillMaxSize()
        AndroidView(
            factory = { SurfaceView(it).also(player::show) },
            update = { it.keepScreenOn = state.playWhenReady && state.phase != PlayerPhase.ENDED },
            modifier = Modifier.align(Alignment.Center).then(shape),
        )
        when (over) {
            Over.Facts -> Facts(file.name, factColumns(state, positionMs, askedSpeed, capabilities?.passthrough, dvMode))
            Over.Device -> DeviceCapabilitiesOverlay(capabilities)
            Over.Nothing -> Unit
            Over.Loader -> WaitingO(Behind.Hairline)
        }
        val failureDetail = state.pictureFailureDetail
        if (state.phase == PlayerPhase.FAILED && failureDetail != null && over != Over.Facts) {
            BasicText(
                text = failureDetail,
                style = labText(Color.White),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(48.dp)
                    .background(Color.Black.copy(alpha = 0.9f))
                    .padding(24.dp),
            )
        }
    }
}

@Composable
private fun Facts(name: String, columns: List<List<String>>) {
    Column(Modifier.fillMaxWidth().padding(32.dp).background(Color.Black.copy(alpha = 0.85f)).padding(12.dp)) {
        BasicText(name, style = labText(Color.White))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            for (lines in columns) {
                BasicText(lines.joinToString("\n"), style = labText(Color.White), modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Normal speed, then 1.5x for the passthrough speed check. Returns the speed asked for. */
private fun VideoPlayer.toggleSpeed(asked: Float): Float {
    val next = if (asked == 1f) TEST_SPEED else 1f
    setSpeed(next)
    return next
}

private fun VideoPlayer.playOrPause() {
    if (state.phase == PlayerPhase.FAILED) return
    if (state.phase == PlayerPhase.ENDED) {
        seekTo(0)
        play()
        return
    }
    if (state.playWhenReady) pause() else play()
}

private fun VideoPlayer.seekBy(stepMs: Long) {
    val end = state.durationMs ?: return
    seekTo((positionMs() + stepMs).coerceIn(0, end))
}

/** The next playable sound track after the one playing, round to the first. */
private fun VideoPlayer.nextAudioTrack() {
    val tracks = state.audioTracks
    val current = tracks.indexOfFirst { it.selected }
    val next = (1..tracks.size).map { tracks[(current + it).mod(tracks.size)] }.firstOrNull { it.supported && !it.selected }
    next?.let { selectAudio(it.id) }
}
