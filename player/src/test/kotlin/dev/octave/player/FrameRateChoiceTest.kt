package dev.octave.player

import android.app.Activity
import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSurface

private const val FILM_RATE = 24_000f / 1_001f
private const val NO_MODE = 0

/**
 * What the TV is asked for a film, with the viewer's Match frame rate off and on. Before Android 12 the surface's
 * request switches only where the switch is seamless, so only the viewer's choice lets the window force a mode; from
 * Android 12 the surface asks for a switch that may blank the screen, and the system's own setting decides.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], shadows = [RateAskingSurface::class])
class FrameRateChoiceTest {
    private lateinit var activity: Activity
    private lateinit var view: SurfaceView

    @Before
    fun start() {
        RateAskingSurface.asked.clear()
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        view = SurfacedView(activity)
        activity.setContentView(view)
    }

    @Test
    fun offOnAndroid11TheSurfaceAsksForASeamlessSwitchAndTheModeIsLeftAlone() {
        val frameRate = FrameRate()
        frameRate.show(view)

        frameRate.request(FILM_RATE)
        frameRate.request(null)

        assertEquals(listOf(Ask(FILM_RATE, null), Ask(0f, null)), RateAskingSurface.asked)
        assertEquals(NO_MODE, chosenMode())
    }

    @Test
    @Config(sdk = [31, 36])
    fun fromAndroid12TheSurfaceAsksAndTheSystemSettingDecidesWhicheverTheViewersChoice() {
        listOf(false, true).forEach { forced ->
            RateAskingSurface.asked.clear()
            val frameRate = FrameRate().apply { this.forced = forced }
            frameRate.show(view)

            frameRate.request(FILM_RATE)
            frameRate.show(null)
            giveBackFrameRate(view)

            val always = Surface.CHANGE_FRAME_RATE_ALWAYS
            assertEquals("forced $forced", listOf(Ask(FILM_RATE, always), Ask(0f, always)), RateAskingSurface.asked)
            assertEquals("forced $forced", NO_MODE, chosenMode())
        }
    }

    private fun chosenMode() = activity.window.attributes.preferredDisplayModeId
}

/** A rate the surface was asked for; [strategy] is null where Android takes none. */
data class Ask(val rate: Float, val strategy: Int?, val compatibility: Int = Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)

// Robolectric's surface view has no surface; this one has a real one.
private class SurfacedView(context: Context) : SurfaceView(context) {
    private val own = Surface(SurfaceTexture(0))

    override fun getHolder(): SurfaceHolder {
        val robolectrics = super.getHolder()
        return object : SurfaceHolder by robolectrics {
            override fun getSurface(): Surface = own
        }
    }
}

/** Remembers each frame rate a surface is asked for. */
@Implements(Surface::class)
class RateAskingSurface : ShadowSurface() {
    @Implementation(minSdk = Build.VERSION_CODES.R, maxSdk = Build.VERSION_CODES.R)
    protected fun setFrameRate(frameRate: Float, compatibility: Int) {
        asked += Ask(frameRate, null, compatibility)
    }

    @Implementation(minSdk = Build.VERSION_CODES.S)
    protected fun setFrameRate(frameRate: Float, compatibility: Int, strategy: Int) {
        asked += Ask(frameRate, strategy, compatibility)
    }

    companion object {
        val asked = mutableListOf<Ask>()
    }
}
