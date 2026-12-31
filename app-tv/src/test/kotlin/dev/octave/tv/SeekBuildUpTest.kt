package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_INFO
import android.view.KeyEvent.KEYCODE_VOLUME_DOWN
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.Players
import dev.octave.tv.player.ShownSpeed
import java.time.Duration
import kotlin.math.abs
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

private const val FILM = "The Long Quiet"
private const val TWO_HOURS_MS = 7_200_000L
private const val HALFWAY_MS = 3_600_000L
private const val SKIP_MS = 10_000L

// How often Android repeats a held key unless the TV or its remote says otherwise.
private const val USUAL_REPEAT_MS = 50L

// A key is held once it has been down this long.
private const val HELD_AFTER_MS = 400L

// The marker starts within a few drawn frames of the moment it should, so a place is right to this much of a hold.
private const val FRAMES_LATE_MS = 60L

// How far each speed moves the marker of a two hour film in each second of the hold.
private const val SPEED_1 = 30_000L
private const val SPEED_2 = 120_000L
private const val SPEED_3 = 360_000L

// A held Left or Right on a two hour film, from halfway through it: how the marker builds up speed, from which speed it
// starts, and what ends it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SeekBuildUpTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun playToHalfway() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.publish(player.state.copy(durationMs = TWO_HOURS_MS)) }
        playOnTo(HALFWAY_MS)
        compose.press(KEYCODE_DPAD_UP)
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    private fun playOnTo(place: Long) {
        compose.runOnUiThread { player.position = place }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun down(key: Int, everyMillis: Long = USUAL_REPEAT_MS) = compose.holdDown(key, repeats = 0, everyMillis)

    private fun tap(key: Int) = down(key).release()

    // Where the marker stands on the timeline.
    private fun marker(): Long = compose.onNode(hasContentDescription("Timeline"))
        .fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current.toLong()

    // The speed the bubble shows, less than 0 toward the start; 0 where none is lit.
    private fun shownSpeed(): Int =
        compose.onNode(SemanticsMatcher.keyIsDefined(ShownSpeed)).fetchSemanticsNode().config[ShownSpeed]

    // `perSecond`: how fast the marker moves at the moment, for how far it can be out.
    private fun assertMoved(by: Long, perSecond: Long, from: Long = HALFWAY_MS) {
        val moved = marker() - from
        val slack = perSecond * FRAMES_LATE_MS / 1_000
        assertTrue("moved $moved ms, not $by", abs(moved - by) <= slack)
    }

    @Test
    fun aHoldBuildsUpThroughThreeSpeedsAndSeeksOnceToWhereTheMarkerStands() {
        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(HELD_AFTER_MS)
        assertMoved(SKIP_MS, SPEED_1)
        held.keep(1_500)
        assertMoved(SKIP_MS + 45_000, SPEED_1)
        held.keep(1_500)
        assertMoved(SKIP_MS + 45_000 + 180_000, SPEED_2)
        held.keep(2_000)
        assertMoved(SKIP_MS + 45_000 + 180_000 + 720_000, SPEED_3)
        assertEquals("Timeline", compose.focusedName())
        assertFalse(player.state.playWhenReady)
        assertEquals(0, player.seeks)

        val shown = marker()
        held.release()

        assertEquals(shown, player.position)
        assertEquals(1, player.seeks)
        assertTrue(player.state.isPlaying)
    }

    // The marker goes by the clock: a remote that repeats fast, slowly or unevenly, or starts late, changes nothing.
    @Test
    fun theMarkerMovesTheSameWhateverTheRemotesRepeats() {
        val places = listOf(20L, USUAL_REPEAT_MS, 130L, 700L, 1_100L).map { everyMillis ->
            val held = down(KEYCODE_DPAD_RIGHT, everyMillis)
            held.keep(3_000)
            val place = marker()
            compose.press(KEYCODE_BACK)
            held.release()
            place
        }

        assertEquals(places.take(1), places.distinct())
        assertEquals(0, player.seeks)
    }

    @Test
    fun aPressShorterThanAHoldIsOneSkip() {
        val held = down(KEYCODE_DPAD_LEFT)
        held.keep(HELD_AFTER_MS - 50)
        assertEquals(HALFWAY_MS - SKIP_MS, marker())
        assertTrue(player.state.playWhenReady)
        held.release()

        assertEquals(HALFWAY_MS - SKIP_MS, player.position)
        assertEquals(1, player.seeks)
    }

    @Test
    fun pressedTwiceAndHeldItStartsAtTheSecondSpeed() {
        tap(KEYCODE_DPAD_RIGHT)
        assertEquals(HALFWAY_MS + SKIP_MS, player.position)

        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(HELD_AFTER_MS + 1_000)
        assertMoved(2 * SKIP_MS + SPEED_2, SPEED_2)
        held.keep(1_500)
        assertMoved(2 * SKIP_MS + 180_000 + SPEED_3, SPEED_3)
        held.release()
    }

    @Test
    fun pressedThreeTimesOrMoreAndHeldItStartsAtTheThirdSpeed() {
        listOf(2, 4).forEach { taps ->
            playOnTo(HALFWAY_MS)
            repeat(taps) { tap(KEYCODE_DPAD_RIGHT) }

            val held = down(KEYCODE_DPAD_RIGHT)
            held.keep(HELD_AFTER_MS + 1_000)
            assertMoved((taps + 1) * SKIP_MS + SPEED_3, SPEED_3)
            held.release()
        }
    }

    // Each of these ends a run of presses, so the hold after it starts at the first speed.
    @Test
    fun aHoldStartsSlowlyAfterAnythingButQuickPressesTheSameWay() {
        val before = mapOf(
            "the other direction" to { tap(KEYCODE_DPAD_LEFT) },
            "another key" to {
                tap(KEYCODE_DPAD_RIGHT)
                tap(KEYCODE_DPAD_UP)
            },
            "a pause of more than half a second" to {
                tap(KEYCODE_DPAD_RIGHT)
                ShadowSystemClock.advanceBy(Duration.ofMillis(550))
            },
            "a press the system cancelled" to {
                tap(KEYCODE_DPAD_RIGHT)
                down(KEYCODE_DPAD_RIGHT).cancel()
            },
            "a press Back cancelled" to {
                tap(KEYCODE_DPAD_RIGHT)
                val cancelled = down(KEYCODE_DPAD_RIGHT)
                compose.press(KEYCODE_BACK)
                cancelled.release()
            },
            "a hold" to {
                val first = down(KEYCODE_DPAD_RIGHT)
                first.keep(2_500)
                first.release()
            },
        )
        before.forEach { (what, keys) ->
            keys()
            playOnTo(HALFWAY_MS)
            if (compose.focusedName() != "Timeline") compose.press(KEYCODE_DPAD_UP)

            val held = down(KEYCODE_DPAD_RIGHT)
            held.keep(HELD_AFTER_MS + 1_000)
            val moved = marker() - HALFWAY_MS
            held.release()
            assertTrue("after $what it moved $moved ms", moved in SKIP_MS + 1..SKIP_MS + SPEED_1)
        }
    }

    @Test
    fun theMarkerStopsAtEitherEndAndTheFilmGoesThere() {
        playOnTo(TWO_HOURS_MS - 60_000)
        val right = down(KEYCODE_DPAD_RIGHT)
        right.keep(4_000)
        assertEquals(TWO_HOURS_MS, marker())
        assertEquals(0, shownSpeed())
        right.release()
        assertEquals(TWO_HOURS_MS, player.position)

        playOnTo(60_000)
        val left = down(KEYCODE_DPAD_LEFT)
        left.keep(4_000)
        assertEquals(0L, marker())
        assertEquals(0, shownSpeed())
        left.release()
        assertEquals(0L, player.position)
    }

    // The key's repeats stop and its release never comes, as from a remote that dropped out: the marker stops, and once
    // the band hides the film plays on from where it was.
    @Test
    fun aHoldWhoseReleaseNeverComesStopsAndIsCancelled() {
        val lost = down(KEYCODE_DPAD_RIGHT)
        lost.keep(1_000)
        val dropped = down(KEYCODE_DPAD_RIGHT, everyMillis = 0)
        dropped.keep(2_500)
        val stopped = marker()
        dropped.keep(1_000)
        assertEquals(stopped, marker())
        assertEquals(0, shownSpeed())
        assertFalse(player.state.playWhenReady)

        dropped.keep(2_000)
        assertEquals(FILM, compose.focusedName())
        assertEquals(HALFWAY_MS, player.position)
        assertEquals(0, player.seeks)
        assertTrue(player.state.playWhenReady)
    }

    // Another key that leaves the hold be stops Android repeating the held one, so nothing says that key is still down:
    // the marker stops there and then, and the release seeks to it.
    @Test
    fun anotherKeyPressedMidHoldStopsTheMarkerWhereItStands() {
        for (other in listOf(KEYCODE_DPAD_UP, KEYCODE_VOLUME_DOWN)) {
            val held = down(KEYCODE_DPAD_RIGHT, everyMillis = 0)
            held.keep(1_000)
            val stopped = marker()
            compose.press(other)
            held.keep(500)
            assertEquals(stopped, marker())
            assertEquals(0, shownSpeed())
            held.release()

            assertEquals(stopped, player.position)
            assertTrue(player.state.playWhenReady)
        }
        assertEquals(2, player.seeks)
    }

    @Test
    fun aHeldKeyHeardAgainMovesTheMarkerOnAndShowsItsSpeed() {
        val held = down(KEYCODE_DPAD_LEFT, everyMillis = 0)
        held.keep(1_000)
        assertEquals(-1, shownSpeed())
        compose.press(KEYCODE_DPAD_UP)
        held.keep(500)
        assertEquals(0, shownSpeed())
        val stopped = marker()
        held.repeat()
        held.keep(500)
        assertEquals(-1, shownSpeed())
        assertTrue(marker() < stopped)
        held.release()
    }

    @Test
    fun aShortPressWithAnotherKeyInsideItIsStillOneSkip() {
        val held = down(KEYCODE_DPAD_RIGHT, everyMillis = 0)
        held.keep(100)
        compose.press(KEYCODE_DPAD_UP)
        held.release()

        assertEquals(1, player.seeks)
        assertEquals(HALFWAY_MS + SKIP_MS, player.position)
    }

    // The remote's Info key opens How it plays over a hold: the hold is over, and the release seeks nowhere.
    @Test
    fun aPanelOpenedMidHoldCancelsTheSeek() {
        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(1_000)
        compose.press(KEYCODE_INFO)
        val panel = compose.focusedName()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(panel, compose.focusedName())
        held.release()

        assertEquals(0, player.seeks)
        assertEquals(HALFWAY_MS, player.position)
        assertTrue(player.state.playWhenReady)
    }

    // The film waits for more of itself mid-hold: the marker moves on, and the release seeks to it.
    @Test
    fun aStallMidHoldChangesNothing() {
        val held = down(KEYCODE_DPAD_RIGHT)
        held.keep(1_000)
        compose.runOnUiThread { player.buffer(loading = true) }
        held.keep(900)
        assertMoved(SKIP_MS + 45_000, SPEED_1)
        val shown = marker()
        held.release()

        assertEquals(shown, player.position)
        assertTrue(player.state.playWhenReady)
    }

    // The bubble says how fast the marker moves and which way, and keeps its width whatever it says.
    private fun assertBubbleKeepsItsWidth() {
        val widths = listOf(KEYCODE_DPAD_RIGHT to 1, KEYCODE_DPAD_LEFT to -1).flatMap { (key, way) ->
            playOnTo(HALFWAY_MS)
            if (compose.focusedName() != "Timeline") compose.press(KEYCODE_DPAD_UP)
            val held = down(key)
            held.keep(HELD_AFTER_MS + 100)
            val shown = (1..3).map { speed ->
                val bubble = compose.onNode(SemanticsMatcher.expectValue(ShownSpeed, way * speed)).fetchSemanticsNode()
                held.keep(1_500)
                bubble.size.width
            }
            compose.press(KEYCODE_BACK)
            held.release()
            shown
        }
        assertEquals(1, widths.distinct().size)
    }

    @Test
    fun theBubbleShowsTheSpeedInTheSameWidth() = assertBubbleKeepsItsWidth()

    @Test
    @Config(fontScale = 2f)
    fun theBubbleShowsTheSpeedInTheSameWidthAtLargeText() = assertBubbleKeepsItsWidth()

    @Test
    fun heldWhilePausedTheFilmStaysPausedWhereTheMarkerStood() {
        compose.press(KEYCODE_DPAD_CENTER)
        val held = down(KEYCODE_DPAD_LEFT)
        held.keep(HELD_AFTER_MS + 1_500)
        assertMoved(-(SKIP_MS + 45_000), SPEED_1)
        compose.onNode(hasText("−0:5", substring = true)).assertExists()
        val shown = marker()
        held.release()

        assertEquals(shown, player.position)
        assertEquals(1, player.seeks)
        assertFalse(player.state.playWhenReady)
    }
}
