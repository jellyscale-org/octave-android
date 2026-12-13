package dev.octave.tv
import dev.octave.tv.ui.theme.BUTTON_LIFT

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A film's page with the remote, on the evening the Finish by tests are set in: 21:40. Nine Winters North has a
// place 1 h 12 min from its end, two versions, and its people and lighter qualities in the debug build's Sample
// features.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class FilmPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private lateinit var clock: TestClock

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        clock = compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    // Resume carries the place: its second line is the time left and when it ends, and a screen reader hears both
    // lines and reads the ring as how far they got. When it ends is on the button, not the fact line.
    @Test
    fun aFilmWithAPlaceOpensOnResumeCarryingThatPlace() {
        compose.openNineWintersNorth()

        assertEquals(RESUME, compose.focusedName())
        compose.onNode(hasText("Resume")).assertIsDisplayed()
        compose.onNode(hasText("1 h 12 min left, ends at 22:52")).assertIsDisplayed()
        assertEquals(0.51f, compose.focusedProgress()?.current)
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.onNode(hasText("2021, 2 h 28 min")).assertIsDisplayed()
        compose.onNode(hasText("From 1:16:00", substring = true)).assertDoesNotExist()
        compose.onNode(hasContentDescription("Age rating 12")).assertIsDisplayed()
    }

    @Test
    fun whenItEndsMovesOnWithTheClock() {
        compose.openNineWintersNorth()

        clock.now += MINUTE
        compose.mainClock.advanceTimeBy(MINUTE)

        compose.onNode(hasText("1 h 12 min left, ends at 22:53")).assertIsDisplayed()
        assertEquals("Resume, 1 hour 12 minutes left, ends at 22:53", compose.focusedName())
    }

    // The stage's keys: Up reaches the description's More; Resume, the watched button
    // and More share a row, Left and Right moving along it; Down from any of them reaches the first choice. The
    // choices run Left and Right in order, wrapping onto a second line here, Up and Down moving between the lines;
    // Up from the first line returns to Resume.
    @Test
    fun theStageRunsFromTheDescriptionsMoreThroughTheActionsAndChoices() {
        compose.openNineWintersNorth()

        compose.press(KEYCODE_DPAD_UP)
        assertEquals("More", compose.focusedName())
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("More", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(RESUME, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(RESUME, compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Watched", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("More", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("More", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("the description's More", "More", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(ROWS.first(), compose.focusedName())

        ROWS.drop(1).forEach { row ->
            compose.press(KEYCODE_DPAD_RIGHT)
            assertEquals(row, compose.focusedName())
            compose.assertRingAroundControl()
            compose.assertFocusedInsideTheSafeArea(row, roomHangs = true)
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ROWS.last(), compose.focusedName())
        val quality = compose.focusedBounds()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(ROWS.first(), compose.focusedName())
        assertTrue("Quality wraps onto a line of its own", quality.top > compose.focusedBounds().bottom)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(ROWS.last(), compose.focusedName())
        repeat(ROWS.size) { compose.press(KEYCODE_DPAD_LEFT) }
        assertEquals(ROWS.first(), compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(RESUME, compose.focusedName())
    }

    // Below the stage, Cast and crew takes focus as one item: Down from the choices' last line moves the page up to
    // show it whole, its ring inside the safe area; Up moves it back to the first choice, and Back returns to Resume
    // with the page back in place.
    @Test
    fun castAndCrewTakesFocusAsOneItemBelowTheStage() {
        compose.openNineWintersNorth()
        val title = titleBounds()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals(CAST, compose.focusedName())
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("Cast and crew")
        assertTrue("the page moved up", titleBounds().top < title.top)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(CAST, compose.focusedName())

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals(ROWS.first(), compose.focusedName())
        assertEquals(title, titleBounds())
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_BACK)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals(RESUME, compose.focusedName())
        assertEquals(title, titleBounds())
    }

    // The page glides up to Cast and crew and back with full motion.
    @Test
    fun thePageGlidesToCastAndCrewAndBack() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        val down = titleTopsAfter(KEYCODE_DPAD_DOWN)
        assertEquals(CAST, compose.focusedName())
        assertTrue("the page jumped with full motion: $down", down.drop(1).distinct().size > 1)

        val up = titleTopsAfter(KEYCODE_DPAD_UP)
        assertTrue("the page jumped back with full motion: $up", up.drop(1).distinct().size > 1)
    }

    // With the device asking for less motion, the page jumps both ways.
    @Test
    fun withReducedMotionThePageJumpsToCastAndCrewAndBack() {
        // The device answers before Octave opens, so nothing has to reach the page while its frames are watched.
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openNineWintersNorth()
        val title = titleBounds().top
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        val down = titleTopsAfter(KEYCODE_DPAD_DOWN)
        assertEquals(CAST, compose.focusedName())
        val up = titleTopsAfter(KEYCODE_DPAD_UP)

        // The first frames may still show the page where it was, until the frame carrying the jump is drawn; it is
        // never anywhere between, and the page comes all the way back.
        assertTrue("the page glided down: $down", setOf(title, down.last()).containsAll(down))
        assertTrue("the page did not move up", down.last() < title)
        assertEquals("the page did not come back: $up", title, up.last())
        assertTrue("the page glided back: $up", setOf(down.last(), title).containsAll(up))
    }

    // Resume, the watched button and More share one row: the round buttons sit beside Resume, centered on it, and
    // name themselves in a caption only while focused. Focus moving along the row moves nothing.
    @Test
    fun resumeTheWatchedButtonAndMoreShareARow() {
        compose.openNineWintersNorth()
        val resume = compose.focusedBounds()
        compose.onNode(hasText("Mark as watched")).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Watched", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.onNode(hasText("Mark as watched")).assertIsDisplayed()
        val watched = compose.focusedBounds()
        assertTrue("the watched button is beside Resume", watched.left > resume.right)
        assertEquals(resume.center.y, watched.center.y, 1f)
        assertEquals(resume, compose.onNode(hasContentDescription(RESUME)).fetchSemanticsNode().boundsInRoot)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("More", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.onNode(hasText("Mark as watched")).assertDoesNotExist()
        // The description's More, and now More's caption.
        compose.onAllNodes(hasText("More")).assertCountEquals(2)

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(watched, compose.focusedBounds())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(RESUME, compose.focusedName())
        assertEquals(resume, compose.focusedBounds())
    }

    // A row's menu opens beside it on the value in use; Select chooses and closes on the row, which shows the new
    // value; Back closes it unchanged.
    @Test
    fun aChoiceOpensItsMenuBesideItsRow() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_DOWN)
        val row = compose.focusedBounds()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("English 5.1, original", compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.assertRingAroundControl()
        assertTrue(compose.focusedBounds().left > row.right)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("English 5.1, original", compose.focusedName())
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("French 5.1", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Audio, English stereo", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("English stereo", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_BACK)
        assertEquals("Audio, English stereo", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles, Off", compose.focusedName())
    }

    // Quality offers Automatic, the original with its picture, then each lighter step, each with what it means; a
    // step chosen shows on the row. Quality to 1080p is 8 presses from Resume.
    @Test
    fun qualityOffersAutomaticTheOriginalAndLighterSteps() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertEquals("Quality, Automatic", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Automatic, The original when this TV and connection allow", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Original, 4K HDR, As the file is", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("1080p, Lighter, for a slower connection", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Quality, 1080p", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Version, 4K HDR, original", compose.focusedName())
    }

    @Test
    fun backReturnsToTheCardWithTheFiltersKept() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Nine Winters North")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)

        compose.assertFocused("Nine Winters North")
        compose.assertFocusedCaption()
        compose.onNode(hasText("In progress. 4 of 39 films. Sort: Title, A to Z")).assertIsDisplayed()
    }

    // Recently added opens a page; Back comes back to the same card, the row scrolled as it was. A film not started
    // plays from the start, has nothing for More to hold, and shows only what is reported: without people, no Cast
    // and crew, and the file's tracks are in About.
    @Test
    fun homeOpensAPageAndBackReturnsToTheSameCard() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Midnight Laundromat")
        val before = compose.focusedBounds()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Play, Ends at 23:14", compose.focusedName())
        assertNull("Play has no place to show", compose.focusedProgress())
        compose.onNode(hasText("Ends at 23:14")).assertIsDisplayed()
        compose.onNode(hasText("2021, 1 h 34 min")).assertIsDisplayed()
        listOf("Start over", "Cast and crew", "Genre", "Version", "Quality").forEach {
            compose.onNode(hasText(it)).assertDoesNotExist()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Watched", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Watched", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles, Off", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("nothing below the choices", "Subtitles, Off", compose.focusedName())
        compose.press(KEYCODE_BACK)

        compose.assertFocused("Midnight Laundromat")
        assertEquals(before, compose.focusedBounds())
        compose.assertRingAroundFocus()
    }

    // With only a poster, the poster stands whole against the trailing safe edge, and no word or control reaches
    // its place, whatever has focus.
    @Test
    fun withOnlyAPosterNothingCoversItsPlace() {
        compose.openFilmCalled("Paper Lanterns")
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, Ends at "))

        assertNothingIn(POSTER_PLACE)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocusedInsideTheSafeArea("Watched")
        assertNothingIn(POSTER_PLACE)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocusedInsideTheSafeArea("the last choice")
        assertNothingIn(POSTER_PLACE)
    }

    private fun assertNothingIn(place: Rect) {
        val words = SemanticsMatcher("words") {
            SemanticsProperties.Text in it.config || SemanticsProperties.ContentDescription in it.config
        }
        compose.onAllNodes(words).fetchSemanticsNodes()
            .forEach { node ->
                val name = node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?: node.config.getOrNull(SemanticsProperties.Text)
                assertFalse("$name reaches the poster's place", node.boundsInRoot.overlaps(place))
            }
    }

    // On Continue watching Select resumes the title, which starts its film; it never opens its page.
    @Test
    fun continueWatchingOpensNoPage() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("Mark as watched")).assertDoesNotExist()
    }

    // A watched film plays from the start, its watched button on, and starts with the subtitles picked before.
    @Test
    fun aWatchedFilmShowsItsButtonOn() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Moth and Meridian")
        compose.press(KEYCODE_DPAD_CENTER)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, Ends at "))
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.onNode(isFocused()).assertIsOn()
        compose.onNode(hasText("Watched")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles, English", compose.focusedName())
    }

    // From 130% text a film with no people shows its facts on the page, its original title among them, in the place
    // the cast's heading takes: `l` under the stage's foot, never a second stage lower.
    @Test
    fun atLargeTextAFilmsOriginalTitleShowsOnThePage() {
        RuntimeEnvironment.setFontScale(1.3f)
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()

        compose.openFilms()
        repeat(7) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Moth and Meridian")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("蛾と子午線"), useUnmergedTree = true).assertExists()
        // Directly under the stage the page drew, not a second stage's height below it.
        val facts = compose.onNode(hasContentDescription("Original title,", substring = true))
            .fetchSemanticsNode().boundsInRoot
        assertTrue("the facts at ${facts.top}", facts.top > 900f && facts.top < 1200f)
    }

    // A file with one sound track and no subtitles has nothing to choose: Select opens no menu.
    @Test
    fun aRowWithNothingToChooseOpensNoMenu() {
        compose.openFilms()
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Tape 7")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Audio, English stereo, original", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Audio, English stereo, original", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles, None in this file", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Subtitles, None in this file", compose.focusedName())
    }

    // Presses that arrive before the page is drawn act on it; a held Down stops on Cast and crew, shown whole, and
    // Back from there returns to Resume before the page leaves.
    @Test
    fun quickAndHeldPressesLandWhereTheyLead() {
        compose.openFilms()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles, Off", compose.focusedName())
        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)
        assertEquals("Subtitles, English", compose.focusedName())

        compose.pressTogether(*IntArray(8) { KEYCODE_DPAD_DOWN })
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals(CAST, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("Cast and crew")
        compose.pressTogether(KEYCODE_BACK, KEYCODE_BACK, KEYCODE_DPAD_LEFT)
        compose.assertFocused("Neon Allotment")
    }

    // The title's top, which moves with the page.
    private fun titleBounds() = compose.onNode(hasText("Nine Winters North")).fetchSemanticsNode().boundsInRoot

    // Presses the key with the clock stopped, and gives the title's top in each of the frames after.
    private fun titleTopsAfter(key: Int): List<Float> {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        val tops = List(FRAMES_WATCHED) {
            compose.mainClock.advanceTimeByFrame()
            titleBounds().top
        }
        compose.mainClock.autoAdvance = true
        return tops
    }

    // How far the viewer got, as the focused control gives it to assistive technology.
    private fun AndroidComposeTestRule<*, *>.focusedProgress(): ProgressBarRangeInfo? =
        onNode(isFocused()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)

    private companion object {
        const val MINUTE = 60_000L

        // With only a poster, its place on the 1920 by 1080 canvas.
        val POSTER_PLACE = Rect(1255f, 54f, 1824f, 908f)
        const val SETTLE = 1_000L
        const val FRAMES_WATCHED = 40
        const val CAST = "Cast and crew. Ingrid Hale, Maren Voss. Tomas Reyes, The pilot. Ama Owusu, Kari, no photo. " +
            "Lars Brekke, Her father. Sofia Marchetti, Radio operator"
        const val RESUME = "Resume, 1 hour 12 minutes left, ends at 22:52"
        val ROWS = listOf(
            "Audio, English 5.1, original",
            "Subtitles, Off",
            "Version, 4K HDR, original",
            "Quality, Automatic",
        )
    }
}
