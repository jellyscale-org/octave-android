package dev.octave.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.home.HomeState
import dev.octave.tv.home.PICTURE_TAG
import dev.octave.tv.pictures.AssetPictures
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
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

// A lead with only a poster: at the default size the poster stands at the trailing safe edge, clear of the words and
// above the row; from 130% it gives way to the title's ground with the rest of the lead's picture.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeLeadPosterLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun thePosterStandsClearOfTheWordsAndTheRow() {
        showPosterLead()

        val poster = leadPoster()
        assertEquals("the poster's trailing edge: $poster", PAGE_SAFE_RIGHT.toFloat(), poster.right, 1f)
        assertTrue("the poster at $poster is not inside the safe area", inside(postersSafeArea(), poster))
        val title = compose.onNode(hasText("Paper Lanterns") and isHeading()).fetchSemanticsNode().boundsInRoot
        assertTrue("the title at $title is not clear of the poster at $poster", title.right <= poster.left)
        val play = compose.focusedBounds()
        assertTrue("Play at $play is not clear of the poster at $poster", play.right <= poster.left)
        val heading = compose.onNode(hasText("Recently added")).fetchSemanticsNode().boundsInRoot
        assertTrue("the row's heading at $heading is not under the poster at $poster", heading.top >= poster.bottom)
    }

    @Test
    @Config(fontScale = 1.3f)
    fun from130ThePosterGivesWay() {
        showPosterLead()

        val pictures = compose.onAllNodes(hasTestTag(PICTURE_TAG), useUnmergedTree = true).fetchSemanticsNodes()
        val heading = compose.onNode(hasText("Recently added")).fetchSemanticsNode().boundsInRoot
        assertTrue("a picture stands above the row", pictures.none { it.boundsInRoot.bottom <= heading.top })
    }

    private fun showPosterLead() {
        compose.showToRemote(compose.activityRule.scenario, posterLead(), pictures = AssetPictures(compose.activity.assets))
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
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
            art = SampleArt(poster = "p-paper-lanterns.webp"),
        )
        val next = SampleCard(
            "The Long Quiet",
            SampleKind.Film(2022, 117),
            "The last keeper of a decommissioned lighthouse refuses to leave, and the fog refuses to lift.",
            art = SampleArt(poster = "p-long-quiet.webp"),
        )
        return HomeState.of(listOf(SampleRow(SharedR.string.heading_recently_added, false, listOf(lead, next))))
    }
}
