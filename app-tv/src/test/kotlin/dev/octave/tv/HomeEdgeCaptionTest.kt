package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import dev.octave.design.R as SharedR
import dev.octave.tv.home.HomeState
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow

private const val CARDS = 40
private const val INSET = 96f
private const val CAPTION_FOOT = 72

// A card with this much on screen has words of its caption there too: its titles fill both their lines.
private const val SOME_OF_IT = 60

// Fewer pixels than even a year draws in its exact colour.
private const val SHOWN = 30

// Quick enough that each press lands while the row still glides from the last.
private const val TAP_FRAMES = 9
private const val TAPS = 12
private const val SETTLE_FRAMES = 90

// A card as drawn in one frame: where it is on screen and how many pixels of words its caption draws.
private data class Seen(val title: String, val left: Float, val right: Float, val words: Int)

// In the focused row a caption stays shown from when it appears until its card leaves the screen: never while it
// passes either margin or either edge cuts it, and never as the row moves under it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeEdgeCaptionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun noCaptionBlinksAsRightIsPressedAgainAndAgain() {
        compose.showToRemote(compose.activityRule.scenario, longTitledHome())
        val frames = mutableListOf<List<Seen>>()
        repeat(TAPS) {
            compose.send(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_RIGHT))
            compose.send(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_RIGHT))
            repeat(TAP_FRAMES) { frames += compose.drawn { compose.cards() } }
        }
        repeat(SETTLE_FRAMES) { frames += compose.drawn { compose.cards() } }
        assertNoCaptionVanishes(frames)
    }

    @Test
    fun noCaptionBlinksAsRightIsHeld() {
        compose.showToRemote(compose.activityRule.scenario, longTitledHome())
        val frames = compose.holdWatching(KEYCODE_DPAD_RIGHT, presses = 25, everyMillis = 50) { compose.cards() }
        assertNoCaptionVanishes(frames)
    }

    // A screen a little wider than 1080p's leaves a poster at rest wholly on screen, in the right margin.
    @Test
    @Config(qualifiers = "w1080dp-h608dp-land-television-xhdpi-notouch-dpad")
    fun aCardAtRestInTheRightMarginShowsItsCaption() {
        compose.showToRemote(compose.activityRule.scenario, longRowHome(CARDS))
        compose.mainClock.advanceTimeByFrame()
        val screenWidth = compose.onRoot().fetchSemanticsNode().boundsInRoot.right
        val inMargin = compose.cards().single { it.left < screenWidth - INSET && it.right > screenWidth - INSET }
        assertTrue("$inMargin is cut by the edge", inMargin.right < screenWidth)
        assertTrue("$inMargin shows no caption", inMargin.words > SHOWN)
    }

    private fun assertNoCaptionVanishes(frames: List<List<Seen>>) {
        frames.zipWithNext().forEachIndexed { index, (before, after) ->
            val shown = before.filter { it.words > SHOWN }.map { it.title }.toSet()
            val vanished = after.filter { it.title in shown && it.right - it.left >= SOME_OF_IT && it.words == 0 }
            assertEquals("captions gone in frame ${index + 1}", emptyList<Seen>(), vanished)
        }
    }
}

private val anyCard = hasContentDescription("Poster ", substring = true) and hasClickAction()

// Home as one long row of posters whose titles fill both lines of their captions.
private fun longTitledHome(): HomeState {
    val posters = List(CARDS) {
        SampleCard("Poster ${it + 1}, whose title fills two lines", SampleKind.Film(2000 + it), "A note.")
    }
    return HomeState.of(listOf(SampleRow(SharedR.string.heading_recently_added, false, posters)))
}

// Every card laid out in the row, with the words drawn in its caption, which is the foot of the card.
private fun AndroidComposeTestRule<*, ComponentActivity>.cards(): List<Seen> {
    val screen = onRoot().captureToImage().asAndroidBitmap()
    return onAllNodes(anyCard).fetchSemanticsNodes().map { node ->
        val title = node.config.getOrNull(SemanticsProperties.ContentDescription)?.single().orEmpty()
        val card = node.boundsInRoot
        Seen(title.substringBefore(","), card.left, card.right, screen.inkIn(card.copy(top = card.bottom - CAPTION_FOOT)))
    }
}
