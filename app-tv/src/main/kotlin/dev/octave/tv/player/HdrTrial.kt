package dev.octave.tv.player

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.octave.player.BlackHdrClip
import dev.octave.player.DynamicRange
import dev.octave.player.displayShowsHdr
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private const val TAG = "OctaveHdrTrial"

// A clip that has shown nothing by then is given up, and the film's own picture is the trigger.
private const val CLIP_SHOWS_MS = 3_000L

// What is to turn the TV to HDR behind the black, before the O.
internal enum class HdrTrigger { Window, Clip, Film }

// A trial, never for release: an HDR film opens on plain black, and the O shows only once the TV has had its time to
// switch. Each Play takes the next trigger in turn, from the first as the app starts.
internal class HdrTrial(private val pressedAtMs: Long) {
    val trigger = HdrTrigger.entries[plays++ % HdrTrigger.entries.size]
    val number = trigger.ordinal + 1

    // The clip has the picture's surface, so the film waits to load.
    var clipLeads by mutableStateOf(trigger == HdrTrigger.Clip)
        private set
    var triggered by mutableStateOf(false)
        private set

    // The black is over: the O may show.
    var over by mutableStateOf(false)
        private set
    private var clip: BlackHdrClip? = null

    // Times only.
    fun log(event: String) {
        Log.i(TAG, "way $number, ${SystemClock.elapsedRealtime() - pressedAtMs} ms: $event")
    }

    // Only the first counts.
    fun triggers(by: String) {
        if (triggered) return
        triggered = true
        log("trigger on screen ($by)")
    }

    fun end(why: String) {
        if (over) return
        over = true
        log("black over ($why)")
    }

    fun startClip(context: Context, surface: SurfaceView) {
        clip = BlackHdrClip(
            context,
            surface,
            onShown = {
                triggers("clip")
                clipLeads = false
            },
            onFailed = { giveUpClip("failed") },
        )
    }

    fun giveUpClip(why: String) {
        if (!clipLeads) return
        log("clip $why, so the film is the trigger")
        clipLeads = false
    }

    fun releaseClip() {
        val playing = clip ?: return
        clip = null
        playing.release()
        log("clip let go")
    }

    companion object {
        private var plays = 0
    }
}

// None for a film not listed as HDR, or on a TV that doesn't show it: those open as they always do.
internal fun hdrTrial(request: PlayRequest, context: Context): HdrTrial? {
    val pressedAtMs = request.hdrPressedAtMs ?: return null
    if (!displayShowsHdr(context)) return null
    return HdrTrial(pressedAtMs)
}

@Composable
internal fun RunHdrTrial(trial: HdrTrial, controls: PlayerControls, opening: Opening, surface: SurfaceView) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    DisposableEffect(trial) {
        trial.log("player open after Play was pressed at 0 ms")
        val stopHearing = hearTheTv(context, trial::log)
        when (trial.trigger) {
            HdrTrigger.Window -> if (activity.asksForHdr(true)) trial.triggers("window")
            HdrTrigger.Clip -> trial.startClip(context, surface)
            HdrTrigger.Film -> Unit
        }
        onDispose {
            stopHearing()
            trial.releaseClip()
            if (trial.trigger == HdrTrigger.Window) activity.asksForHdr(false)
            trial.log("player left")
        }
    }
    LaunchedEffect(trial) {
        delay(CLIP_SHOWS_MS)
        trial.giveUpClip("showed nothing")
    }
    LaunchedEffect(trial, trial.triggered) {
        if (!trial.triggered) return@LaunchedEffect
        delay(TV_SWITCHES_MS)
        // A playback the server ended meanwhile never opens: the one replacing it is waited for.
        snapshotFlow { controls.beingReplaced }.first { !it }
        trial.end("waited")
    }
    // Listed as HDR but sent in SDR: it turns no TV.
    LaunchedEffect(trial, controls.state.picture?.range) {
        if (controls.state.picture?.range == DynamicRange.SDR) trial.end("the film shows in SDR")
    }
    LaunchedEffect(trial, controls.state.firstFrameShown) {
        if (controls.state.firstFrameShown) trial.log("first film frame")
    }
    LaunchedEffect(trial, controls.failed) {
        if (controls.failed) trial.log("the film can't play")
    }
    LaunchedEffect(trial, trial.over, controls.failed) {
        if (trial.over && !opening.done && !controls.failed) trial.log("O shown")
    }
    LaunchedEffect(trial, opening.done) {
        if (opening.done) trial.log("O opened")
    }
}

// Which way this Play took, until the film shows.
@Composable
internal fun BoxScope.HdrTrialNumber(trial: HdrTrial) {
    OctaveText(
        trial.number.toString(),
        OctaveType.meta,
        Modifier.align(Alignment.BottomEnd).padding(48.tvDp).clearAndSetSemantics {},
    )
}

// Whether the window took the ask.
private fun Activity?.asksForHdr(hdr: Boolean): Boolean {
    if (this == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    window.colorMode = if (hdr) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
    return true
}

// Every change of the display and of the HDMI sound, until the answer is called.
private fun hearTheTv(context: Context, log: (String) -> Unit): () -> Unit {
    val displays = context.getSystemService(DisplayManager::class.java)
    val display = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = log("display added")

        override fun onDisplayRemoved(displayId: Int) = log("display removed")

        override fun onDisplayChanged(displayId: Int) = log("display changed")
    }
    val sound = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val plugged = intent.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 0) == 1
            val state = if (plugged) "HDMI sound on" else "HDMI sound off"
            // Android tells a new listener how things stand first.
            log(if (isInitialStickyBroadcast) "$state, as it stood" else state)
        }
    }
    displays.registerDisplayListener(display, Handler(Looper.getMainLooper()))
    context.registerReceiver(sound, IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG))
    return {
        displays.unregisterDisplayListener(display)
        context.unregisterReceiver(sound)
    }
}
