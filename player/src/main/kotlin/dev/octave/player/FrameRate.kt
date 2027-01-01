package dev.octave.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.Window
import androidx.annotation.RequiresApi

private const val NO_RATE = 0f
private const val NO_MODE = 0

/**
 * Lets the display go back to its own rate. A player leaves [view] at its film's rate, since another player for the same
 * film may follow: the screen that shows the film calls this once it leaves it. Main thread only.
 */
fun giveBackFrameRate(view: SurfaceView) {
    view.window()?.modeSwitch?.asked(NO_RATE, switching = false)
    chooseMode(view, NO_RATE)
    askSurface(view, NO_RATE)
}

/**
 * The rate to ask the display for: the film's while it is on screen, paused too, so that a switch that
 * blanks the screen happens once each way; none once it has ended.
 */
internal fun frameRateToAsk(filmFps: Float?, onScreen: Boolean): Float? = filmFps?.takeIf { onScreen && it > 0f }

/**
 * The display mode for [fps]: [current] where it already matches, otherwise the lowest matching rate at
 * the same resolution; null where none matches.
 */
internal fun modeFor(fps: Float, current: Display.Mode, modes: List<Display.Mode>): Display.Mode? {
    if (matchesFrameRate(fps, current.refreshRate) == true) return current
    return modes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .filter { matchesFrameRate(fps, it.refreshRate) == true }
        .minByOrNull { it.refreshRate }
}

/**
 * Asks the display to run at the film's frame rate while it plays, and to go back when asked for none. Letting go of the
 * view leaves the display as it is: see [giveBackFrameRate].
 * From Android 12 the surface asks, and the display may switch even with a moment of black, but only
 * where the viewer's own "match content frame rate" setting allows. Before it, Android has no such setting
 * and switches for a surface only where the switch is seamless. There, only where the viewer chose [forced] in
 * Octave does the window choose a display mode instead, as Android advises for a TV, blanking it for a moment.
 * Main thread only.
 */
internal class FrameRate : SurfaceHolder.Callback {
    private var view: SurfaceView? = null

    // Null until this player asks: the display may still be at the rate a player before it asked for.
    private var rate: Float? = null

    /** Before Android 12, whether the display may change its mode even where that blanks it. Set while no rate is asked. */
    var forced = false

    fun show(next: SurfaceView?) {
        if (next === view) return
        view?.holder?.removeCallback(this)
        view = next
        next?.holder?.addCallback(this)
    }

    /** The film's rate, or null to let the display go back to its own. */
    fun request(fps: Float?) {
        val next = fps?.takeIf { it > 0f } ?: NO_RATE
        if (next == rate) return
        rate = next
        apply()
    }

    /** How much longer the display may take to change mode and settle, whichever film it was last asked to for. */
    fun unsettledMs(): Long = view?.window()?.modeSwitch?.unsettledMs() ?: 0

    /**
     * Whether the display is changing its mode for the rate asked in a way that is not seamless, which can blank the
     * TV and drop its HDMI sound for a moment. That happens only where the viewer allows it: from Android 12 in the
     * system's settings, before it in Octave's.
     */
    fun switching(): Boolean {
        val display = view?.display ?: return false
        val fps = rate?.takeIf { it > 0f } ?: return false
        val current = display.mode
        if (matchesFrameRate(fps, current.refreshRate) == true) return false
        if (modeFor(fps, current, display.supportedModes.toList()) == null) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return forced
        return switchesWithBlank(display, fps)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun switchesWithBlank(display: Display, fps: Float): Boolean {
        if (display.mode.alternativeRefreshRates.any { matchesFrameRate(fps, it) == true }) return false
        val preference = view?.context?.getSystemService(DisplayManager::class.java)?.matchContentFrameRateUserPreference
        return preference == DisplayManager.MATCH_CONTENT_FRAMERATE_ALWAYS
    }

    // A new surface holds no request.
    override fun surfaceCreated(holder: SurfaceHolder) = apply()

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit

    private fun apply() {
        val shown = view ?: return
        val fps = rate ?: return
        shown.window()?.modeSwitch?.asked(fps, switching())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && forced) return chooseMode(shown, fps)
        askSurface(shown, fps)
    }
}

/**
 * When a window last had the display change its mode, for a film's rate or back to its own. It outlives the player and the
 * view that asked, as the change does: until the display has changed it still reports the mode it is leaving.
 */
private class ModeSwitch {
    private var fps = NO_RATE
    private var away = false
    private var askedAtMs: Long? = null

    /** The display is asked for [next]; [switching] when it changes mode for it. */
    fun asked(next: Float, switching: Boolean) {
        if (next == fps) return
        fps = next
        // Away from the display's own mode, any other rate may change it again.
        if (switching || away) askedAtMs = SystemClock.uptimeMillis()
        away = next != NO_RATE && (switching || unsettledMs() > 0)
    }

    fun unsettledMs(): Long {
        val askedAt = askedAtMs ?: return 0
        return (askedAt + TV_TAKES_MS + SETTLES_MS - SystemClock.uptimeMillis()).coerceIn(0, SETTLES_MS)
    }
}

private val Window.modeSwitch: ModeSwitch
    get() = decorView.getTag(R.id.player_mode_switch) as? ModeSwitch
        ?: ModeSwitch().also { decorView.setTag(R.id.player_mode_switch, it) }

private fun chooseMode(shown: SurfaceView, fps: Float) {
    val window = shown.window() ?: return
    // Giving the mode back needs no display: the view may already be off screen.
    val modeId = if (fps == NO_RATE) NO_MODE else matchingModeId(shown, fps) ?: return
    if (window.attributes.preferredDisplayModeId == modeId) return
    window.attributes = window.attributes.apply { preferredDisplayModeId = modeId }
}

/** Null while the view is on no display; [NO_MODE] where no mode matches. */
private fun matchingModeId(shown: SurfaceView, fps: Float): Int? {
    val display = shown.display ?: return null
    return modeFor(fps, display.mode, display.supportedModes.toList())?.modeId ?: NO_MODE
}

// Android 11's surface takes no change strategy: it switches only where the switch is seamless.
private fun askSurface(shown: SurfaceView, fps: Float) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val surface = shown.holder.surface?.takeIf { it.isValid } ?: return
    // The surface may go between the check and the call.
    runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
        } else {
            surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS)
        }
    }
}

private fun SurfaceView.window(): Window? = context.activity()?.window

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
