package dev.octave.tv

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.Pictures
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

// A 1080p Android TV: 960x540 dp at xhdpi.
const val TV_1080P = "w960dp-h540dp-land-television-xhdpi-notouch-dpad"

// A 4K Android TV: 960 by 540 dp at xxxhdpi, 3840 by 2160 pixels, the design's 1920 by 1080 canvas twice as large.
const val TV_4K = "w960dp-h540dp-land-television-xxxhdpi-notouch-dpad"

// A TV is never in touch mode, where nothing clickable can take focus. Robolectric's window starts in it unless the
// test Application turned it off before launch; recreate only when touch mode is still on.
internal fun AndroidComposeTestRule<*, MainActivity>.openWithRemote(scenario: ActivityScenario<MainActivity>) {
    // Each test starts from a fresh process's empty in-memory picture caches, even when custom test Applications
    // share one Robolectric JVM. `openAgain` leaves them warm to mirror in-process Activity recreation.
    Pictures.forgetAll()
    KeptColours.forgetAll()
    drawPicturesInStep()
    InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    // Octave reads what the TV keeps off the main thread before its first screen. Rebuilt before that has come, the
    // activity would open again, unwaited for; once it has, the rebuilt one opens at once on the opening kept.
    waitUntil(OPENING_MILLIS) { opened(scenario) }
    var inTouchMode = false
    scenario.onActivity { activity -> inTouchMode = activity.window.decorView.isInTouchMode }
    if (inTouchMode) {
        scenario.recreate()
    }
    scenario.onActivity(::restorePicturesWhenClosed)
    waitForIdle()
}

// Octave as Android brings it back once its process has ended: of the last one, only what the activity saved is left.
internal fun AndroidComposeTestRule<*, MainActivity>.openAfterItsProcessEnded(scenario: ActivityScenario<MainActivity>) {
    waitUntil(OPENING_MILLIS) { opened(scenario) }
    scenario.onActivity { activity -> ViewModelProvider(activity)[KeptOpening::class.java].opening = null }
    openAgain(scenario)
    waitUntil(OPENING_MILLIS) { opened(scenario) }
    waitForIdle()
}

// Octave left for another app, then brought back to the front.
internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.leaveAndReturn() {
    activityRule.scenario.moveToState(Lifecycle.State.CREATED)
    activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    waitForIdle()
}

internal fun AndroidComposeTestRule<*, MainActivity>.openAgain(scenario: ActivityScenario<MainActivity>) {
    drawPicturesInStep()
    InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    scenario.recreate()
    scenario.onActivity(::restorePicturesWhenClosed)
    waitForIdle()
}

// The first screen of a test run's first test waits on a JVM still warming up, with a core shared among its siblings.
private const val OPENING_MILLIS = 30_000L

// Whether the activity has what it opens on, as read before its first screen.
internal fun opened(scenario: ActivityScenario<MainActivity>): Boolean {
    var opening: Opening? = null
    scenario.onActivity { activity -> opening = ViewModelProvider(activity)[KeptOpening::class.java].opening }
    return opening != null
}

// Pictures are fetched and decoded on the caller's context so each frame a test reads is drawn alike, whatever the machine.
internal fun drawPicturesInStep() {
    Pictures.decodeContext = EmptyCoroutineContext
}

// Restores the default off-thread fetch/decode dispatcher so tests never depend on run order.
internal fun restorePictureDispatchers() {
    Pictures.decodeContext = Dispatchers.IO
}

internal fun restorePicturesWhenClosed(activity: ComponentActivity) {
    val application = activity.application
    application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(target: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(target: Activity) = Unit

        override fun onActivityResumed(target: Activity) = Unit

        override fun onActivityPaused(target: Activity) = Unit

        override fun onActivityStopped(target: Activity) = Unit

        override fun onActivitySaveInstanceState(target: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(target: Activity) {
            if (target !== activity || target.isChangingConfigurations) return
            application.unregisterActivityLifecycleCallbacks(this)
            restorePictureDispatchers()
        }
    })
}

// One press of a remote key, sent to the window as Android sends it.
internal fun AndroidComposeTestRule<*, MainActivity>.press(key: Int) = pressTogether(key)

// From How it plays' button, past Chapters, which comes with the title's answer.
internal fun AndroidComposeTestRule<*, MainActivity>.pressLeftToTracks() {
    waitUntil(TIMEOUT) { onAllNodes(hasContentDescription("Chapters")).fetchSemanticsNodes().isNotEmpty() }
    press(KeyEvent.KEYCODE_DPAD_LEFT)
    press(KeyEvent.KEYCODE_DPAD_LEFT)
    assertEquals("Subtitles and audio", focusedName())
}

// Select held as a remote holds it: one down, the system's repeats past the long-press time, then its release.
internal fun AndroidComposeTestRule<*, MainActivity>.holdSelect(repeats: Int = 3) {
    waitForIdle()
    runOnUiThread {
        val down = SystemClock.uptimeMillis()
        (0..repeats).forEach { count ->
            val flags = if (count == 1) KeyEvent.FLAG_LONG_PRESS else 0
            val at = down + count * REPEAT_MILLIS
            activity.dispatchKeyEvent(
                KeyEvent(down, at, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, count, 0, -1, 0, flags),
            )
        }
        val up = down + (repeats + 1) * REPEAT_MILLIS
        activity.dispatchKeyEvent(KeyEvent(down, up, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
    }
    waitForIdle()
}

private const val REPEAT_MILLIS = 50L

// A key held down as a remote holds it: one down, then `repeats` of the system's repeats `everyMillis` apart, each
// stamped with its own time. Answers the key still down, to repeat again, release or cancel once the test has looked.
internal fun AndroidComposeTestRule<*, MainActivity>.holdDown(key: Int, repeats: Int, everyMillis: Long): HeldDown {
    waitForIdle()
    val held = HeldDown(this, key, SystemClock.uptimeMillis(), everyMillis)
    runOnUiThread { held.send(KeyEvent.ACTION_DOWN, 0) }
    repeat(repeats) { held.repeat() }
    return held
}

// A key still down, stamped by its first down and by how long it has been kept. Cancelled, its release comes as the
// system sends it when another window takes the keys mid-press.
internal class HeldDown(
    private val rule: AndroidComposeTestRule<*, MainActivity>,
    private val key: Int,
    private val down: Long,
    private val everyMillis: Long,
) {
    private var repeats = 0
    private var kept = 0L
    private var ranFreely = false

    fun repeat() {
        repeats++
        rule.runOnUiThread { send(KeyEvent.ACTION_DOWN, 0) }
        rule.waitForIdle()
    }

    // Stays down for `millis` more of the screen's clock, drawn frame by frame, repeating every `everyMillis` where it
    // repeats. The clock then stands still, for a test to look, until the release.
    fun keep(millis: Long) {
        ranFreely = ranFreely || rule.mainClock.autoAdvance
        rule.mainClock.autoAdvance = false
        // The screen hears of the key as it would on a TV, before its next frame.
        rule.waitForIdle()
        val until = kept + millis
        while (kept < until) {
            rule.mainClock.advanceTimeByFrame()
            kept += FRAME_MS
            if (everyMillis > 0 && kept >= (repeats + 1) * everyMillis) repeat()
        }
    }

    fun release() = up(0)

    fun cancel() = up(KeyEvent.FLAG_CANCELED)

    private fun up(flags: Int) {
        repeats++
        rule.runOnUiThread { send(KeyEvent.ACTION_UP, flags) }
        if (ranFreely) rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    fun send(action: Int, flags: Int) {
        val repeatCount = if (action == KeyEvent.ACTION_DOWN) repeats else 0
        val at = down + maxOf(repeats * everyMillis, kept)
        val event = KeyEvent(down, at, action, key, repeatCount, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags)
        rule.activity.dispatchKeyEvent(event)
    }
}

// Presses with nothing drawn between them, as from a quick thumb.
internal fun AndroidComposeTestRule<*, MainActivity>.pressTogether(vararg keys: Int) {
    waitForIdle()
    runOnUiThread {
        keys.forEach { key ->
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
    }
    waitForIdle()
}

// One press, then what has focus after each of the `frames` drawn frames that follow: null where nothing has.
internal fun AndroidComposeTestRule<*, MainActivity>.focusFrameByFrame(key: Int, frames: Int = 6): List<String?> {
    waitForIdle()
    mainClock.autoAdvance = false
    runOnUiThread {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }
    val focused = List(frames) {
        mainClock.advanceTimeByFrame()
        focusedNameOrNull()
    }
    mainClock.autoAdvance = true
    waitForIdle()
    return focused
}

// What had focus before keeps it until `name` takes it: nothing between, and never nothing.
internal fun assertHandedStraightTo(name: String, frames: List<String?>) {
    val held = frames.distinct()
    assertTrue("$frames", null !in held && held.size <= 2 && held.last() == name)
}
