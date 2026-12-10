package dev.octave.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView

private const val NO_RATE = 0f
private const val NO_MODE = 0

/**
 * The rate to ask the display for: the film's while it is on screen, paused too, so that a switch that
 * blanks the screen happens once each way; none once it has ended or failed.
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
 * Asks the display to run at the film's frame rate while it plays, and to go back when asked for none.
 * From Android 12 the surface asks, and the display may switch even with a moment of black, but only
 * where the viewer's own "match content frame rate" setting allows. Before it, the platform switches for
 * a surface only where the switch is seamless, so the window chooses a display mode instead, as Android
 * advises for a TV. That switch heeds no viewer setting, which those versions may not have. Main thread only.
 */
internal class FrameRate : SurfaceHolder.Callback {
    private var view: SurfaceView? = null
    private var rate = NO_RATE

    fun show(next: SurfaceView?) {
        if (next === view) return
        clear()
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

    fun clear() = request(null)

    // A new surface holds no request.
    override fun surfaceCreated(holder: SurfaceHolder) = apply()

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit

    private fun apply() {
        val shown = view ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return chooseMode(shown)
        val surface = shown.holder.surface.takeIf { it.isValid } ?: return
        // The surface may go between the check and the call.
        runCatching { surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS) }
    }

    private fun chooseMode(shown: SurfaceView) {
        val window = shown.context.activity()?.window ?: return
        // Giving the mode back needs no display: the view may already be off screen.
        val modeId = if (rate == NO_RATE) NO_MODE else matchingModeId(shown) ?: return
        if (window.attributes.preferredDisplayModeId == modeId) return
        window.attributes = window.attributes.apply { preferredDisplayModeId = modeId }
    }

    /** Null while the view is on no display; [NO_MODE] where no mode matches. */
    private fun matchingModeId(shown: SurfaceView): Int? {
        val display = shown.display ?: return null
        return modeFor(rate, display.mode, display.supportedModes.toList())?.modeId ?: NO_MODE
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
