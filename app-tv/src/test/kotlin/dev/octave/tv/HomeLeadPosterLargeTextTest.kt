package dev.octave.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.home.HomeState
import dev.octave.tv.home.PICTURE_TAG
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import dev.octave.design.R as SharedR

// A lead with only a poster, at 130% and 200%: the place gives way to the words, which end clear of it, and both stay
// inside the safe area.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeLeadPosterLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(fontScale = 1.3f)
    fun at130ThePosterStandsClearOfTheWords() = assertThePosterGivesWay(1.3f, 498, 748)

    // The words want 1,416 px at 200%, so the place gives way to its least, half the stage's height: 260 by 390; on the
    // default layout it is 520 by 780.
    @Test
    @Config(fontScale = 2f)
    fun at200ThePosterGivesWayToTheWords() = assertThePosterGivesWay(2f, 260, 390)

    private fun assertThePosterGivesWay(scale: Float, width: Int, height: Int) {
        compose.showToRemote(compose.activityRule.scenario, posterLead())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        val poster = leadPoster()
        assertEquals("the poster's place at ${scale * 100}%: $poster", width.toFloat(), poster.width, 1f)
        assertEquals("the poster's place at ${scale * 100}%: $poster", height.toFloat(), poster.height, 1f)
        assertEquals("the poster's trailing edge at ${scale * 100}%: $poster", PAGE_SAFE_RIGHT.toFloat(), poster.right, 1f)
        assertTrue("the poster at $poster is not inside the safe area", inside(postersSafeArea(), poster))
        val note = compose.onNode(hasText("lantern maker's", substring = true), useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        assertTrue("the note at $note is not clear of the poster at $poster", note.right <= poster.left)
        val resume = compose.focusedBounds()
        assertTrue(
            "Resume at $resume at ${scale * 100}% is not clear of the poster at $poster",
            resume.right <= poster.left,
        )
    }

    // The picture on the lead, the topmost of Home's placed pictures.
    private fun leadPoster(): Rect =
        compose.onAllNodes(hasTestTag(PICTURE_TAG), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .filter { it.width > 0 }
            .minBy { it.top }

    private fun postersSafeArea() = Rect(
        PAGE_SAFE_LEFT.toFloat(),
        PAGE_SAFE_TOP.toFloat(),
        PAGE_SAFE_RIGHT.toFloat(),
        SAFE_FOOT.toFloat(),
    )

    private fun inside(area: Rect, part: Rect) =
        part.left >= area.left && part.right <= area.right && part.top >= area.top && part.bottom <= area.bottom

    private fun posterLead(): HomeState {
        val lead = SampleCard(
            "Paper Lanterns",
            SampleKind.Film(2019, 112),
            "A lantern maker's three grown children come home for her festival.",
            SampleProgress(0.4f, 67),
            SampleArt(poster = "p-paper-lanterns.webp"),
        )
        val next = SampleCard(
            "The Long Quiet",
            SampleKind.Film(2022, 117),
            "The last keeper of a decommissioned lighthouse refuses to leave, and the fog refuses to lift.",
            art = SampleArt(poster = "p-long-quiet.webp"),
        )
        return HomeState.of(
            listOf(
                SampleRow(SharedR.string.heading_continue_watching, true, listOf(lead)),
                SampleRow(SharedR.string.heading_recently_added, false, listOf(next)),
            ),
        )
    }
}
