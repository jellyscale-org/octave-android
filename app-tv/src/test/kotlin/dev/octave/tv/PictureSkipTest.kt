package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
import android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_REWIND
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.player.Players
import dev.octave.tv.player.SkipArrow
import dev.octave.tv.player.SkipArrowSnapshot
import dev.octave.tv.player.TheOTurns
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FILM = "The Long Quiet"
private const val TWO_HOURS_MS = 7_200_000L
private const val HALFWAY_MS = 3_600_000L
private const val SKIP_MS = 10_000L
private const val HELD_AFTER_MS = 400L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class PictureSkipTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.publish(player.state.copy(durationMs = TWO_HOURS_MS)) }
        playOnTo(HALFWAY_MS)
    }

    @After
    fun restore() {
        screenReader(false)
        setMotion(1f)
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    private fun playOnTo(place: Long) {
        compose.runOnUiThread { player.position = place }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun screenReader(on: Boolean) {
        shadowOf(compose.activity.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(on)
        compose.waitForIdle()
    }

    private fun setMotion(scale: Float) {
        val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        compose.waitForIdle()
    }

    private fun arrowOrNull(): SkipArrowSnapshot? =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SkipArrow))
            .fetchSemanticsNodes()
            .singleOrNull()
            ?.config
            ?.get(SkipArrow)

    private fun oShows(): Boolean =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(TheOTurns)).fetchSemanticsNodes().isNotEmpty()

    private fun barShows(): Boolean =
        compose.onAllNodes(hasContentDescription("Timeline")).fetchSemanticsNodes().isNotEmpty()

    private fun down(key: Int, everyMillis: Long = 50L) = compose.holdDown(key, repeats = 0, everyMillis)

    @Test
    fun pressingRightAndLeftAccumulatesResetsAndLeavesBarHidden() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)

        assertEquals(HALFWAY_MS + 3 * SKIP_MS, player.position)
        assertEquals(FILM, compose.focusedName())
        assertFalse(barShows())
        val forward = checkNotNull(arrowOrNull())
        assertTrue(forward.forward)
        assertEquals(30_000L, forward.distanceMs)
        compose.onNode(hasText("30")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(HALFWAY_MS + 2 * SKIP_MS, player.position)
        val back = checkNotNull(arrowOrNull())
        assertFalse(back.forward)
        assertEquals(10_000L, back.distanceMs)
        compose.onNode(hasText("10")).assertIsDisplayed()
        assertFalse(barShows())
    }

    @Test
    fun holdingRightStepsLeavesBarHiddenAndSeeksExactlyOnceToTheShownDistance() {
        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(HELD_AFTER_MS + 1_500 + 1_500 + 1_000)

        assertFalse(barShows())
        assertEquals(FILM, compose.focusedName())
        assertEquals(0, player.seeks)
        assertFalse(player.state.playWhenReady)

        val shown = checkNotNull(arrowOrNull())
        assertTrue(shown.holding)
        assertTrue(shown.distanceMs >= 60_000L)
        assertEquals(0L, shown.distanceMs % 60_000L)
        assertEquals(HALFWAY_MS + shown.distanceMs, shown.targetMs)

        held.release()

        assertEquals(1, player.seeks)
        assertEquals(shown.targetMs, player.position)
        assertTrue(player.state.isPlaying)
        assertFalse(barShows())
    }

    @Test
    fun holdingToTheEndStopsAtExactDistanceAndFinishesTheTitleOnRelease() {
        playOnTo(TWO_HOURS_MS - 45_000L)
        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(4_000)

        val shown = checkNotNull(arrowOrNull())
        assertEquals(45_000L, shown.distanceMs)
        assertEquals(TWO_HOURS_MS, shown.targetMs)
        held.release()
        assertEquals(TWO_HOURS_MS, player.position)
    }

    @Test
    fun backWhileHoldingCancelsSeekAndHidesArrowAtOnce() {
        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(1_000)
        assertTrue(arrowOrNull() != null)

        compose.press(KEYCODE_BACK)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(null, arrowOrNull())
        held.release()

        assertEquals(0, player.seeks)
        assertEquals(HALFWAY_MS, player.position)
        assertTrue(player.state.isPlaying)
        assertFalse(barShows())
    }

    @Test
    fun unheardKeyOnPictureCancelsSeekAndHidesArrowPlayingAndPaused() {
        // Playing
        val playingHold = down(KEYCODE_DPAD_RIGHT, everyMillis = 0)
        playingHold.keep(1_000)
        assertTrue(arrowOrNull() != null)
        playingHold.keep(2_100)
        assertEquals(null, arrowOrNull())
        assertEquals(0, player.seeks)
        assertTrue(player.state.isPlaying)
        playingHold.release()

        // Paused with bar hidden
        compose.press(KEYCODE_MEDIA_PAUSE)
        compose.press(KEYCODE_BACK)
        assertFalse(barShows())
        assertFalse(player.state.playWhenReady)

        val pausedHold = down(KEYCODE_DPAD_LEFT, everyMillis = 0)
        pausedHold.keep(1_000)
        assertTrue(arrowOrNull() != null)
        pausedHold.keep(2_100)
        assertEquals(null, arrowOrNull())
        assertEquals(0, player.seeks)
        assertFalse(player.state.playWhenReady)
        pausedHold.release()
    }

    @Test
    fun slowLoadAfterSkipTurnsArrowRoseInsteadOfTheOAndHandsOverWhenBarOpens() {
        compose.mainClock.autoAdvance = false
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread { player.buffer(loading = true) }
        compose.mainClock.advanceTimeBy(150)
        assertFalse(checkNotNull(arrowOrNull()).rose)
        assertFalse(oShows())

        compose.mainClock.advanceTimeBy(250)
        val loadingArrow = checkNotNull(arrowOrNull())
        assertTrue(loadingArrow.rose)
        assertFalse(oShows())
        compose.onNode(hasContentDescription("Loading…")).assertExists()

        // Bringing up the bar hands loading straight over to the O.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(null, arrowOrNull())
        assertTrue(oShows())
    }

    @Test
    fun normalMidFilmStallStillShowsTheONotTheArrow() {
        compose.runOnUiThread { player.buffer(loading = true) }
        compose.mainClock.advanceTimeBy(700)

        assertTrue(oShows())
        assertEquals(null, arrowOrNull())
    }

    @Test
    fun mediaRewindAndFastForwardWithBarHiddenShowTheArrow() {
        compose.press(KEYCODE_MEDIA_FAST_FORWARD)
        assertEquals(HALFWAY_MS + SKIP_MS, player.position)
        assertTrue(checkNotNull(arrowOrNull()).forward)
        assertEquals(10_000L, checkNotNull(arrowOrNull()).distanceMs)
        assertFalse(barShows())

        compose.press(KEYCODE_MEDIA_REWIND)
        assertEquals(HALFWAY_MS, player.position)
        assertFalse(checkNotNull(arrowOrNull()).forward)
        assertEquals(10_000L, checkNotNull(arrowOrNull()).distanceMs)
        assertFalse(barShows())
    }

    @Test
    fun pausedWithBarHiddenSkippingStaysPaused() {
        compose.press(KEYCODE_MEDIA_PAUSE)
        compose.press(KEYCODE_BACK)
        assertFalse(barShows())

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(HALFWAY_MS + SKIP_MS, player.position)
        assertFalse(player.state.playWhenReady)
        assertFalse(barShows())
        assertEquals(10_000L, checkNotNull(arrowOrNull()).distanceMs)
    }

    @Test
    fun reducedMotionShowsRoseArrowWhileLoadingWithNoCrash() {
        setMotion(0f)
        compose.mainClock.autoAdvance = false
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread { player.buffer(loading = true) }
        compose.mainClock.advanceTimeBy(400)

        assertTrue(checkNotNull(arrowOrNull()).rose)
        assertFalse(oShows())
    }

    @Test
    fun skipButtonsShowOnlyWithScreenReaderAndTogglingItNeverLosesFocus() {
        // Without a screen reader, Skip back and Skip forward are absent.
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Pause", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Pause", compose.focusedName())
        compose.onNode(hasContentDescription("Back 10 seconds")).assertDoesNotExist()
        compose.onNode(hasContentDescription("Forward 10 seconds")).assertDoesNotExist()

        // Turning screen reader on while the bar is up keeps focus on Pause and adds both buttons.
        screenReader(true)
        assertEquals("Pause", compose.focusedName())
        compose.onNode(hasContentDescription("Back 10 seconds")).assertExists()
        compose.onNode(hasContentDescription("Forward 10 seconds")).assertExists()
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Back 10 seconds", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(HALFWAY_MS - SKIP_MS, player.position)

        // Turning screen reader off while focused on Back 10 seconds moves focus safely to Pause.
        screenReader(false)
        assertEquals("Pause", compose.focusedName())
        compose.onNode(hasContentDescription("Back 10 seconds")).assertDoesNotExist()
        compose.onNode(hasContentDescription("Forward 10 seconds")).assertDoesNotExist()

        // Also test Forward 10 seconds.
        screenReader(true)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Forward 10 seconds", compose.focusedName())
        screenReader(false)
        assertEquals("Pause", compose.focusedName())
        assertTrue(
            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
                .fetchSemanticsNodes()
                .size == 1,
        )
    }
}
