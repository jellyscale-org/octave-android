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
import android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
import android.view.KeyEvent.KEYCODE_MEDIA_REWIND
import android.view.KeyEvent.KEYCODE_VOLUME_DOWN
import android.view.accessibility.AccessibilityManager
import androidx.lifecycle.Lifecycle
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
        // Without a screen reader, Skip back and Skip forward are absent, and Start over sits left of Pause.
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Pause", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Start over", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Start over", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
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
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Start over", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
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

    @Test
    fun leftPressedWhileRightIsHeldAgreesWithWhatIsSought() {
        val right = down(KEYCODE_DPAD_RIGHT)
        right.keep(1_700)
        assertTrue(checkNotNull(arrowOrNull()).distanceMs >= 40_000L)

        val left = down(KEYCODE_DPAD_LEFT, everyMillis = 0)
        left.release()
        right.release()

        assertEquals(1, player.seeks)
        assertEquals(HALFWAY_MS - SKIP_MS, player.position)
        val snap = checkNotNull(arrowOrNull())
        assertFalse(snap.forward)
        assertEquals(SKIP_MS, snap.distanceMs)
        assertEquals(HALFWAY_MS - SKIP_MS, snap.targetMs)
    }

    @Test
    fun mediaPreviousEndsTheArrowSoNextSkipStartsFresh() {
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertEquals(30_000L, checkNotNull(arrowOrNull()).distanceMs)

        compose.press(KEYCODE_MEDIA_PREVIOUS)
        assertEquals(0L, player.position)
        assertEquals(null, arrowOrNull())

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(SKIP_MS, player.position)
        assertEquals(SKIP_MS, checkNotNull(arrowOrNull()).distanceMs)
    }

    @Test
    fun holdingFastForwardAndRewindCountsUpAndSeeksOnceOnRelease() {
        val ff = down(KEYCODE_MEDIA_FAST_FORWARD)
        ff.keep(HELD_AFTER_MS + 1_500)
        assertFalse(barShows())
        assertEquals(0, player.seeks)
        val ffShown = checkNotNull(arrowOrNull())
        assertTrue(ffShown.forward)
        assertTrue(ffShown.holding)
        assertTrue(ffShown.distanceMs >= 20_000L)
        ff.release()
        assertEquals(1, player.seeks)
        assertEquals(ffShown.targetMs, player.position)

        playOnTo(HALFWAY_MS)
        val rw = down(KEYCODE_MEDIA_REWIND)
        rw.keep(HELD_AFTER_MS + 1_500)
        assertFalse(barShows())
        val rwShown = checkNotNull(arrowOrNull())
        assertFalse(rwShown.forward)
        assertTrue(rwShown.holding)
        assertTrue(rwShown.distanceMs >= 20_000L)
        rw.release()
        assertEquals(rwShown.targetMs, player.position)
    }

    @Test
    fun cancelledReleaseOnPictureCancelsSeekAndHidesArrow() {
        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(1_000)
        assertTrue(arrowOrNull() != null)
        held.cancel()
        compose.mainClock.advanceTimeByFrame()

        assertEquals(0, player.seeks)
        assertEquals(HALFWAY_MS, player.position)
        assertTrue(player.state.isPlaying)
        assertEquals(null, arrowOrNull())
    }

    @Test
    fun leavingTheFrontMidPictureHoldCancelsSeekPlayingAndPaused() {
        val playingHold = down(KEYCODE_DPAD_RIGHT)
        playingHold.keep(1_000)
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.waitForIdle()
        assertTrue(player.state.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        playingHold.keep(200)
        assertEquals(null, arrowOrNull())
        playingHold.release()
        assertEquals(0, player.seeks)

        compose.press(KEYCODE_MEDIA_PAUSE)
        compose.press(KEYCODE_BACK)
        val pausedHold = down(KEYCODE_DPAD_LEFT)
        pausedHold.keep(1_000)
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.waitForIdle()
        assertFalse(player.state.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        pausedHold.keep(200)
        assertEquals(null, arrowOrNull())
        pausedHold.release()
        assertEquals(0, player.seeks)
    }

    @Test
    fun volumeKeyMidPictureHoldStopsCountAndReleaseSeeksThere() {
        val held = down(KEYCODE_DPAD_RIGHT, everyMillis = 0)
        held.keep(1_000)
        val stopped = checkNotNull(arrowOrNull())
        compose.press(KEYCODE_VOLUME_DOWN)
        held.keep(600)
        assertEquals(stopped.targetMs, checkNotNull(arrowOrNull()).targetMs)
        held.release()

        assertEquals(1, player.seeks)
        assertEquals(stopped.targetMs, player.position)
        assertTrue(player.state.isPlaying)
    }

    @Test
    fun selectMidPictureHoldSeeksAtOnceHidesArrowAndPlays() {
        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(1_000)
        val shown = checkNotNull(arrowOrNull())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeByFrame()

        assertEquals(1, player.seeks)
        assertEquals(shown.targetMs, player.position)
        assertTrue(player.state.isPlaying)
        assertEquals(null, arrowOrNull())
        held.release()
        assertEquals(1, player.seeks)
    }

    @Test
    fun pauseForSoundMidPictureHoldStaysPausedAfterReleaseAndBack() {
        val first = down(KEYCODE_DPAD_RIGHT)
        first.keep(1_000)
        compose.runOnUiThread { player.pauseForSound() }
        compose.waitForIdle()
        first.release()
        assertEquals(1, player.seeks)
        assertFalse(player.state.playWhenReady)

        compose.press(KEYCODE_BACK)
        val second = down(KEYCODE_DPAD_RIGHT)
        second.keep(1_000)
        compose.runOnUiThread { player.pauseForSound() }
        compose.waitForIdle()
        compose.press(KEYCODE_BACK)
        second.release()
        assertEquals(1, player.seeks)
        assertFalse(player.state.playWhenReady)
    }

    @Test
    fun holdingDuringSlowLoadKeepsArrowRoseWithNoO() {
        compose.mainClock.autoAdvance = false
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread { player.buffer(loading = true) }
        compose.mainClock.advanceTimeBy(400)
        assertTrue(checkNotNull(arrowOrNull()).rose)
        assertFalse(oShows())

        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(800)
        assertTrue(checkNotNull(arrowOrNull()).rose)
        assertFalse(oShows())
        held.release()
        compose.mainClock.advanceTimeBy(150)
        assertTrue(checkNotNull(arrowOrNull()).rose)
        assertFalse(oShows())
    }

    @Test
    @Config(fontScale = 2f)
    fun numberKeepsFixedSizeAt200PercentText() {
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        val node = compose.onNode(hasText("30")).fetchSemanticsNode()
        // At 1080p (density = 2), 46 canvas px text must not scale to 92 px at 200% fontScale.
        assertTrue("expected fixed height near 46 px, got ${node.size.height}", node.size.height <= 60)
    }
}
