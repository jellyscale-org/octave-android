package dev.octave.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Display.HdrCapabilities

// The HDR type constants are compile-time numbers, so naming them works on every version.
@Suppress("InlinedApi")
private val RANGES = mapOf(
    HdrCapabilities.HDR_TYPE_HDR10 to DynamicRange.HDR10,
    HdrCapabilities.HDR_TYPE_HDR10_PLUS to DynamicRange.HDR10_PLUS,
    HdrCapabilities.HDR_TYPE_HLG to DynamicRange.HLG,
    HdrCapabilities.HDR_TYPE_DOLBY_VISION to DynamicRange.DOLBY_VISION,
)

/** Whether the TV's own screen reports, now, that it can show HDR in any format. Any thread. */
fun displayShowsHdr(context: Context): Boolean = Screen(context).ranges().isNotEmpty()

/** The TV's own screen, as the platform reports it now. Any thread. */
internal class Screen(context: Context) {
    private val displays = context.getSystemService(DisplayManager::class.java)
    private var listener: DisplayManager.DisplayListener? = null

    private val display: Display? get() = displays?.getDisplay(Display.DEFAULT_DISPLAY)

    /** The HDR ranges it reports it can show; empty when it reports none. */
    fun ranges(): List<DynamicRange> {
        val screen = display ?: return emptyList()
        return hdrTypes(screen).toList().mapNotNull(RANGES::get).distinct()
    }

    fun refreshRate(): Float? = display?.mode?.refreshRate?.takeIf { it > 0f }

    /** Calls [onChange] on the main thread whenever the screen changes, such as its rate or its HDR. */
    fun listen(onChange: () -> Unit) {
        val heard = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) = onChange()
        }
        displays?.registerDisplayListener(heard, Handler(Looper.getMainLooper()))
        listener = heard
    }

    fun stopListening() {
        listener?.let { displays?.unregisterDisplayListener(it) }
        listener = null
    }

    // Only this answer leaves out HDR types the viewer switched off, and from Android 16 is null when SDR is
    // forced; the mode's list, which Android 14 deprecates it for, ignores both.
    @Suppress("DEPRECATION")
    private fun hdrTypes(screen: Display): IntArray = screen.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
}
