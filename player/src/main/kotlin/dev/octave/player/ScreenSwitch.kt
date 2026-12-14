package dev.octave.player

import android.os.Handler
import android.os.Looper
import android.util.Log

// The tag every warning of the player is logged under.
internal const val LOG_TAG = "OctavePlayer"

// Android's advice for a switch that is not seamless: wait for the display to change, then two seconds, before playback
// begins (developer.android.com/media/optimize/performance/frame-rate).
private const val SETTLES_MS = 2_000L

// shortcut: unmeasured; one Shield changed its mode within half a second of being asked. Tune it on more TVs.
private const val TV_TAKES_MS = 3_000L

/**
 * A film the TV changes its mode for, which the viewer allowed, opens only once the TV has taken its frame rate. A TV
 * changing its mode blanks for a moment and can drop its HDMI sound, and a sound output opened before the drop may never
 * play again. Any other film opens at once. While [waiting] the film does not move;
 * while the display changes, [holdsSound] keeps its sound closed. Then [onOpen]. Main thread only.
 */
internal class ScreenSwitch(private val onOpen: () -> Unit) {
    private enum class Step { NONE, RATE, DISPLAY, SETTLING }

    private var step = Step.NONE
    private var fps = 0f
    private val handler = Handler(Looper.getMainLooper())
    private val settled = Runnable(::open)
    private val tooLong = Runnable {
        Log.w(LOG_TAG, "The display did not change mode within $TV_TAKES_MS ms; the film opens anyway")
        open()
    }

    val waiting: Boolean get() = step != Step.NONE

    // Only a film that waits for the display: opening the sound again makes Media3 read the file again.
    val holdsSound: Boolean get() = step == Step.DISPLAY || step == Step.SETTLING

    /** A new film: it waits until its frame rate is known. */
    fun begin() {
        stop()
        step = Step.RATE
    }

    /** The film's tracks are known, with its rate if it states one; [switching] when the display changes mode for it. */
    fun rateKnown(filmFps: Float?, switching: Boolean) {
        if (step != Step.RATE) return
        if (filmFps == null || !switching) return open()
        fps = filmFps
        step = Step.DISPLAY
        handler.postDelayed(tooLong, TV_TAKES_MS)
    }

    fun displayChanged(refreshRate: Float?) {
        if (step != Step.DISPLAY || matchesFrameRate(fps, refreshRate) != true) return
        handler.removeCallbacks(tooLong)
        step = Step.SETTLING
        handler.postDelayed(settled, SETTLES_MS)
    }

    /** No longer waits, and does not open: the film failed, or another loads, or the player is let go. */
    fun stop() {
        handler.removeCallbacks(settled)
        handler.removeCallbacks(tooLong)
        step = Step.NONE
    }

    private fun open() {
        stop()
        onOpen()
    }
}
