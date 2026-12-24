package dev.octave.tv

import android.app.Application
import android.content.res.AssetManager
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.contract.Action
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.Plays
import dev.octave.tv.library.SearchPage
import dev.octave.tv.library.TitleData
import dev.octave.tv.pictures.NoPictures
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleTitle
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import dev.octave.design.R as SharedR

private const val SCREEN_WIDTH = 1920f
private const val SCREEN_HEIGHT = 1080f

// The screen's safe edge: the rows start there, right of the menu, whose Settings button stands at the foot.
private const val SAFE_EDGE = 120f

// The row under the lead shows its captions only in full view: where captions of two title lines and the year end
// inside the safe area. Otherwise it shows its pictures alone, and nothing is drawn past the safe area's foot.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeCaptionFitTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theRowUnderTheLeadShowsItsCaptionsWhereTheyFit() = compose.assertRowUnderTheLead(captioned = true)

    @Test
    @Config(fontScale = 1.15f)
    fun withSlightlyBiggerTextTheCaptionsStillFit() = compose.assertRowUnderTheLead(captioned = true)

    @Test
    fun downOntoARowInFullViewAndBackUpMovesNothing() = assertDownAndUpMoveNothing()

    @Test
    @Config(fontScale = 1.15f)
    fun downOntoARowInFullViewAndBackUpMovesNothingWithSlightlyBiggerText() = assertDownAndUpMoveNothing()

    private fun assertDownAndUpMoveNothing() {
        compose.assertRowUnderTheLead(captioned = true)
        val before = compose.headingTop()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)

        compose.assertFocused("East of the Orchard")
        assertEquals("the page moved on Down", before, compose.headingTop())

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(1_000)

        compose.assertFocused("Play")
        assertEquals("the page moved on Up", before, compose.headingTop())
    }

    @Test
    @Config(fontScale = 1.29f)
    fun justBelowLargeTextTheCaptionsWouldPassTheFootSoThePicturesShowAlone() =
        compose.assertRowUnderTheLead(captioned = false)
}

// At the default text size a lead whose title takes three lines grows upward, so the row under it stays where a short
// title has it, with its captions.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = LongLeadTitleApp::class)
class HomeCaptionFitLongLeadTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aTallerLeadLeavesTheRowUnderItWithItsCaptions() = compose.assertRowUnderTheLead(captioned = true)
}

private fun AndroidComposeTestRule<*, *>.headingTop(): Float =
    onNode(hasText("Recently added")).fetchSemanticsNode().positionInRoot.y

// With Play focused: the row's captions drawn under its pictures, or nothing under them, and never anything past the
// safe area's foot.
private fun AndroidComposeTestRule<*, *>.assertRowUnderTheLead(captioned: Boolean) {
    mainClock.advanceTimeBy(1_000)
    waitForFocus("Play")
    val pictures = onAllNodes(hasTestTag("card-picture"), useUnmergedTree = true).fetchSemanticsNodes()
    val foot = pictures.maxOf { it.boundsInRoot.bottom }
    val drawn = screen()
    drawn.assertNoWords(Rect(0f, SAFE_FOOT.toFloat(), SCREEN_WIDTH, SCREEN_HEIGHT))
    if (captioned) {
        drawn.assertWords(Rect(SAFE_EDGE, foot + 1f, SCREEN_WIDTH, SAFE_FOOT.toFloat()))
        return
    }
    drawn.assertNoWords(Rect(SAFE_EDGE, foot + 1f, SCREEN_WIDTH, SCREEN_HEIGHT))
}

private const val LONG_TITLE =
    "The Extraordinary Lighthouse Keepers of the Northern Coast and Their Long Watch Through Winter"

internal class LongLeadTitleApp : Application(), LibraryOwner {
    override val library: Library = LongLeadTitleLibrary
}

// A film whose title takes three lines leads three short ones. Its page is refused: its Play says "Play" alone.
private object LongLeadTitleLibrary : Library {
    override val atHand = true
    override val plays = Plays.Nothing

    private val cards = listOf(LONG_TITLE, "Hum", "Tern", "Lark").map { SampleCard(it, SampleKind.Film(2020), note = null) }

    override fun home() = Loaded.Ready(listOf(SampleRow(SharedR.string.heading_recently_added, wide = false, cards)))

    override fun films(): Loaded<List<SampleTitle>> = Loaded.Ready(emptyList())

    override fun shows(): Loaded<List<SampleTitle>> = Loaded.Ready(emptyList())

    override fun title(id: String): Loaded<TitleData> = Loaded.Problem(GENERAL_REASON, Action.RETRY)

    override fun search(query: String, from: String?): Loaded<SearchPage> = Loaded.Ready(SearchPage(emptyList(), null))

    override fun pictures(assets: AssetManager): PictureSource = NoPictures
}
