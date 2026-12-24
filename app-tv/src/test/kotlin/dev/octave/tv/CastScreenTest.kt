package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.sample.SampleFacts
import dev.octave.tv.sample.SamplePerson
import dev.octave.tv.ui.theme.BUTTON_LIFT
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PEOPLE = "Cast & Crew"
private const val DETAILS = "Directed by"
private const val FOOTNOTE = "Facts and pictures come from"

// A title's cast and details, one screen under its page: how it comes and goes, and how a screen reader reads it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class CastScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @After
    fun turnTheReaderOff() = screenReader(false)

    // With a screen reader each part is a stop with its ring, whole, one press apart both ways.
    @Test
    fun aScreenReaderStopsAtEachPart() {
        screenReader(true)
        compose.openNineWintersNorth()

        val down = listOf(PEOPLE, DETAILS, FOOTNOTE, FOOTNOTE)
        down.forEach { part -> assertRingedAfter(KEYCODE_DPAD_DOWN, part) }
        listOf(DETAILS, PEOPLE).forEach { part -> assertRingedAfter(KEYCODE_DPAD_UP, part) }
        compose.press(KEYCODE_DPAD_UP)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }

    // A title with only some of the facts has a stop for each part it shows, and nothing to pass over for the rest.
    @Test
    @Config(application = BrightAboveTheWordsApp::class)
    fun aScreenReaderStopsOnlyAtThePartsThereAre() {
        val app = compose.activity.application as BrightAboveTheWordsApp
        screenReader(true)
        compose.openNineWintersNorth()
        mapOf(
            listOf(DETAILS, FOOTNOTE) to SampleFacts("media.example.com", director = "Petra Lind"),
            listOf("Cast", FOOTNOTE) to SampleFacts("media.example.com", people = listOf(SamplePerson("Ingrid Hale"))),
            listOf(FOOTNOTE) to SampleFacts("media.example.com", genres = listOf("Drama")),
        ).forEach { (parts, facts) ->
            compose.press(KEYCODE_BACK)
            app.changed = { it.withFacts(facts) }
            compose.press(KEYCODE_DPAD_CENTER)

            (parts + parts.last()).forEach { part -> assertRingedAfter(KEYCODE_DPAD_DOWN, part) }
            repeat(parts.size) { compose.press(KEYCODE_DPAD_UP) }
            assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))
        }
    }

    // On a show, Up from the first part is the episode it was reached from.
    @Test
    fun aScreenReaderComesBackToTheEpisode() {
        screenReader(true)
        compose.openSaltmarshRadio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        val episode = compose.focusedName()

        assertRingedAfter(KEYCODE_DPAD_DOWN, "Cast")
        assertRingedAfter(KEYCODE_DPAD_DOWN, "Studio")
        assertRingedAfter(KEYCODE_DPAD_UP, "Cast")
        compose.press(KEYCODE_DPAD_UP)

        assertEquals(episode, compose.focusedName())
    }

    // Turned on while the cast shows, what has focus takes its ring and Down steps on; off again, the ring goes and one Up
    // leaves.
    @Test
    fun theScreenReaderTurnedOnAndOffWhileTheCastShows() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertNoRing()

        screenReader(true)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith(PEOPLE))
        compose.assertRingAroundControl()
        assertRingedAfter(KEYCODE_DPAD_DOWN, DETAILS)

        screenReader(false)
        compose.assertNoRing()
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))
    }

    // A screen reader is told what the screen shows and no more: the page while it shows, then the cast in its place.
    @Test
    fun aScreenReaderReadsOnlyWhatShows() {
        compose.openNineWintersNorth()
        val page = compose.readingOrder()
        assertTrue("$page", page.none { it.startsWith(PEOPLE) })
        // The title and the meta line, then the whole description and its More, each a stop.
        assertTrue("$page", page[2].startsWith("A surveyor sent to map") && page[3].startsWith(READ_MORE))

        compose.press(KEYCODE_DPAD_DOWN)

        val cast = compose.readingOrder()
        assertTrue("$cast", cast.any { it.startsWith(PEOPLE) } && cast.none { it.startsWith(READ_MORE) || it.startsWith("Play") })
    }

    // Only people who fit whole are shown, in the server's order, each name clear of the next.
    @Test
    fun everyPersonShownIsWholeAndClearOfTheNext() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_DOWN)

        val people = listOf(
            "Ingrid Hale", "Tomas Reyes", "Ama Owusu", "Lars Brekke", "Sofia Marchetti", "Jonah Nkemelu", "Ola Strand",
        )
        val names = people.map { compose.onNode(hasText(it), useUnmergedTree = true).fetchSemanticsNode() }

        names.forEach { assertEquals(it.size.height.toFloat(), it.boundsInRoot.height, 1f) }
        val places = names.map { it.boundsInRoot }
        assertTrue("$places", places.zipWithNext { one, next -> one.right <= next.left }.all { it })
    }

    // The page fades out as the cast fades in, over several frames; with reduced motion they change in one,
    // and the next drops the last of the page, which was too faint to see.
    @Test
    fun theCastComesOverSeveralFramesOrAtOnceWithReducedMotion() {
        compose.openNineWintersNorth()
        val moving = framesOf(KEYCODE_DPAD_DOWN)
        assertTrue("$moving looks", moving > SEVERAL)
        compose.press(KEYCODE_DPAD_UP)

        turnMotionOff()

        val still = framesOf(KEYCODE_DPAD_DOWN)
        assertTrue("$still looks", still <= 2)
    }

    // From the press on, a screen reader finds what has focus in every frame of the way there and back: never on a page
    // it is not told of, or can't see.
    @Test
    fun aScreenReaderAlwaysFindsWhatHasFocusOnTheWay() {
        compose.openNineWintersNorth()
        assertFoundInEveryFrame(KEYCODE_DPAD_DOWN)
        assertFoundInEveryFrame(KEYCODE_DPAD_UP)

        turnMotionOff()

        assertFoundInEveryFrame(KEYCODE_DPAD_DOWN)
        assertFoundInEveryFrame(KEYCODE_DPAD_UP)
    }

    // The same from an episode reached with a held Right, the cast shown for the first time and then again.
    @Test
    fun focusIsFoundInEveryFrameFromAnEpisodeToTheCastAndBack() {
        compose.openSaltmarshRadio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 8, everyMillis = 50).release()
        val episode = compose.focusedName()

        repeat(2) {
            assertFoundInEveryFrame(KEYCODE_DPAD_DOWN)
            assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast"))
            assertFoundInEveryFrame(KEYCODE_DPAD_UP)
            assertEquals(episode, compose.focusedName())
        }
    }

    // Down and Up pressed faster than the page moves: each press counts, in order, and focus is never lost.
    @Test
    fun quickPressesBothWaysEachCount() {
        compose.openSaltmarshRadio()
        compose.pressTogether(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast"))

        compose.pressTogether(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP)
        assertEquals(READ_MORE, compose.focusedName())

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))
        assertTrue("the description closed", compose.reads(READ_LESS))
    }

    // Reversed half way there: Up goes back to the page, and Down on again, with something focused in every frame.
    @Test
    fun aPressBackPartWayThroughTheMoveIsKept() {
        compose.openNineWintersNorth()
        val part = 5

        val frames = framesOfFocus(KEYCODE_DPAD_DOWN, part) + framesOfFocus(KEYCODE_DPAD_UP, part) +
            framesOfFocus(KEYCODE_DPAD_DOWN, part) + framesOfFocus(KEYCODE_DPAD_UP, 40)
        compose.mainClock.autoAdvance = true

        assertTrue("$frames", frames.none { it == null })
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }

    // Held down from Play a show runs to its cast and stops there; held up, it runs back to the description's More.
    @Test
    fun aHeldKeyRunsThroughEveryRowToEitherEnd() {
        compose.openSaltmarshRadio()

        compose.holdDown(KEYCODE_DPAD_DOWN, repeats = 12, everyMillis = 50).release()
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast"))
        compose.holdDown(KEYCODE_DPAD_UP, repeats = 12, everyMillis = 50).release()
        assertEquals(READ_MORE, compose.focusedName())
    }

    private fun assertRingedAfter(key: Int, part: String) {
        compose.press(key)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith(part))
        compose.assertFocusedInsideTheSafeArea(part, roomHangs = true)
        compose.assertRingAroundControl()
    }

    private fun assertFoundInEveryFrame(key: Int) {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        send(key)
        val found = listOf(compose.findsFocusInTheTree()) + List(FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            compose.findsFocusInTheTree()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("found in each frame after ${KeyEvent.keyCodeToString(key)}: $found", found.all { it })
    }

    private fun turnMotionOff() = compose.runOnUiThread {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun screenReader(on: Boolean) {
        shadowOf(compose.activity.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(on)
        compose.waitForIdle()
    }

    // How many different pictures of the screen the frames after a press draw. The one before it doesn't count: Compose
    // draws it once more where it hears of the press a frame late, as it does in some test runs.
    private fun framesOf(key: Int): Int {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val before = look()
        send(key)
        val looks = List(FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            look()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return (looks.distinct() - before).size
    }

    private fun look(): Int {
        val drawn = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { compose.activity.window.decorView.draw(Canvas(drawn)) }
        val pixels = IntArray(drawn.width * drawn.height)
        drawn.getPixels(pixels, 0, drawn.width, 0, 0, drawn.width, drawn.height)
        return pixels.contentHashCode()
    }

    private fun framesOfFocus(key: Int, frames: Int): List<String?> {
        compose.mainClock.autoAdvance = false
        send(key)
        return List(frames) {
            compose.mainClock.advanceTimeByFrame()
            compose.focusedNameOrNull()
        }
    }

    private fun send(key: Int) = compose.runOnUiThread {
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    private companion object {
        const val SETTLE = 1_000L
        const val FRAMES = 25
        const val SEVERAL = 8
    }
}
