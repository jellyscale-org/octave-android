package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.contract.Action
import dev.octave.tv.home.HOLD_SELECT_MS
import dev.octave.tv.home.cardMenuOrigin
import dev.octave.tv.home.continueActionTargetId
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleHomeData
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ContinueCardMenuTest {
    @Volatile private var cards: List<SampleCard> = SampleHomeData.continuing
    @Volatile private var removeResult: Loaded<Unit> = Loaded.Ready(Unit)
    @Volatile private var markResult: Loaded<Unit> = Loaded.Ready(Unit)
    private val removedIds = mutableListOf<String>()
    private val markedIds = mutableListOf<Pair<String, Boolean>>()

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        cards = SampleHomeData.continuing
        removeResult = Loaded.Ready(Unit)
        markResult = Loaded.Ready(Unit)
        removedIds.clear()
        markedIds.clear()
        TestOctaveApp.configure(library = {
            object : Library by SampleLibrary {
                override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(cards)
                override fun removeFromContinueWatching(titleId: String): Loaded<Unit> {
                    removedIds.add(titleId)
                    if (removeResult is Loaded.Ready) cards = cards.filterNot { continueActionTargetId(it) == titleId }
                    return removeResult
                }
                override fun setTitleWatched(titleId: String, watched: Boolean): Loaded<Unit> {
                    markedIds.add(titleId to watched)
                    if (markResult is Loaded.Ready) cards = cards.filterNot { continueActionTargetId(it) == titleId }
                    return markResult
                }
            }
        })
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun cardMenuOriginPlacesRightOrFlipsLeftInsideSafeArea() {
        val right = cardMenuOrigin(
            cardBounds = Rect(120f, 732f, 472f, 930f),
            menuWidthPx = 560,
            menuHeightPx = 300,
            screenWidthPx = 1920,
            screenHeightPx = 1080,
            gapPx = 24,
            safeX = 96,
            safeY = 54,
        )
        assertEquals(496, right.first)
        assertEquals(726, right.second)

        val flipped = cardMenuOrigin(
            cardBounds = Rect(1400f, 732f, 1752f, 930f),
            menuWidthPx = 560,
            menuHeightPx = 300,
            screenWidthPx = 1920,
            screenHeightPx = 1080,
            gapPx = 24,
            safeX = 96,
            safeY = 54,
        )
        assertEquals(816, flipped.first)
    }

    @Test
    fun continueActionTargetIdPrefersEpisodeOverShow() {
        val film = SampleCard("Film", SampleKind.Film(2022), null, id = "film-1")
        val episode = SampleCard(
            "Show",
            SampleKind.Show(2, 2022),
            null,
            id = "show-1",
            firstEpisode = SampleFirstEpisode(season = 2, number = 4, minutes = 45, id = "ep-4"),
            progress = SampleProgress(0.5f, 20, started = true),
        )
        assertEquals("film-1", continueActionTargetId(film))
        assertEquals("ep-4", continueActionTargetId(episode))
    }

    @Test
    fun holdSelectOpensMenuAndReleaseDoesNothingAndBackReturnsFocusToCard() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Saltmarsh Radio")

        holdSelectAndRelease(HOLD_SELECT_MS + 100L)
        compose.waitForFocus("Details")
        compose.onNode(hasText("Mark episode 4 as watched")).assertIsDisplayed()
        compose.onNode(hasText("Remove from Continue watching")).assertIsDisplayed()

        // Screen reader actions must also exist on the card without a hold.
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Saltmarsh Radio")
        val actions = compose.onNode(isFocused()).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(
            listOf("Details", "Mark episode 4 as watched", "Remove from Continue watching"),
            actions.map { it.label },
        )
    }

    @Test
    fun removeFailureKeepsMenuOpenWithErrorMessage() {
        removeResult = Loaded.Problem("failed", Action.RETRY)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Saltmarsh Radio")

        holdSelectAndRelease(HOLD_SELECT_MS + 100L)
        compose.waitForFocus("Details")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Remove from Continue watching")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Couldn’t remove it. Try again.")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, removedIds.size)
        assertTrue(compose.onAllNodes(hasText("Details")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun removingLastCardLeadsWithRecentlyAddedAndFocusesPlay() {
        val single = SampleHomeData.continuing.take(1)
        cards = single
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Saltmarsh Radio")

        holdSelectAndRelease(HOLD_SELECT_MS + 100L)
        compose.waitForFocus("Details")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Remove from Continue watching")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Play")
        assertTrue(cards.isEmpty())
    }

    @Test
    fun markingEpisodeWatchedCallsWatchedApi() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Saltmarsh Radio")

        holdSelectAndRelease(HOLD_SELECT_MS + 100L)
        compose.waitForFocus("Details")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Mark episode 4 as watched")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(5_000) { markedIds.isNotEmpty() }
        assertTrue(markedIds.first().second)
    }

    private fun holdSelectAndRelease(holdMs: Long) {
        var elapsed = 0L
        var repeat = 0
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(0, elapsed, KeyEvent.ACTION_DOWN, KEYCODE_DPAD_CENTER, repeat))
        }
        while (elapsed < holdMs) {
            val step = minOf(50L, holdMs - elapsed)
            elapsed += step
            repeat++
            compose.mainClock.advanceTimeBy(step)
            compose.waitForIdle()
            compose.runOnUiThread {
                val flags = if (elapsed >= HOLD_SELECT_MS) KeyEvent.FLAG_LONG_PRESS else 0
                compose.activity.dispatchKeyEvent(
                    KeyEvent(0, elapsed, KeyEvent.ACTION_DOWN, KEYCODE_DPAD_CENTER, repeat, 0, -1, 0, flags),
                )
            }
            compose.waitForIdle()
        }
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(0, elapsed, KeyEvent.ACTION_UP, KEYCODE_DPAD_CENTER, 0))
        }
        compose.waitForIdle()
    }
}
