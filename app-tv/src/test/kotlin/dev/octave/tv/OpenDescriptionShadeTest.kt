package dev.octave.tv

import android.graphics.Rect
import android.provider.Settings
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.title.stage.SAFE_STRENGTH
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// An open description puts words over parts of the picture none lie on at rest. The shade eases once, with the words, to
// what they need there, holds while focus moves, and eases back as the description closes.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = BrightAboveTheWordsApp::class)
class OpenDescriptionShadeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as BrightAboveTheWordsApp

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theShadeEasesToWhatTheOpenWordsNeedHoldsAndEasesBack() {
        app.bright = ONLY_UNDER_THE_OPEN_WORDS
        compose.openNineWintersNorth()
        val rest = compose.settledShades()
        assertEquals(LIGHTEST, rest.words)
        compose.press(KEYCODE_DPAD_UP)

        val opening = compose.shadesAfter(KEYCODE_DPAD_CENTER)

        val open = opening.last()
        assertTrue("$open", open.words!! > LIGHTEST && open.words < SAFE_STRENGTH)
        assertTrue("it jumped: $opening", (listOf(rest) + opening).wordsSteps().all { it in 0f..0.2f })
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP).forEach { key ->
            val shades = compose.shadesAfter(key)
            assertTrue("after key $key: $shades", shades.all { it.isNear(open) })
        }
        val closing = compose.shadesAfter(KEYCODE_DPAD_CENTER)
        assertTrue("$closing", closing.last().isNear(rest))
        assertTrue("it jumped: $closing", closing.wordsSteps().all { it in -0.2f..0f })
    }

    @Test
    fun theShadeNeverMovesWhereTheOpenWordsNeedNoMore() {
        app.bright = Rect()
        compose.openNineWintersNorth()
        val rest = compose.settledShades()
        compose.press(KEYCODE_DPAD_UP)

        val opening = compose.shadesAfter(KEYCODE_DPAD_CENTER)

        assertEquals(READ_LESS, compose.focusedName())
        assertTrue("$opening", opening.all { it.isNear(rest) })
    }

    @Test
    fun withReducedMotionTheShadeIsThereAtOnce() {
        app.bright = ONLY_UNDER_THE_OPEN_WORDS
        compose.openNineWintersNorth()
        compose.settledShades()
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.press(KEYCODE_DPAD_UP)

        val opening = compose.shadesAfter(KEYCODE_DPAD_CENTER)

        assertTrue("$opening", opening.last().words!! > LIGHTEST)
        assertTrue("$opening", opening.distinct().size <= 2)
    }

    // On to the cast and details, the shade goes straight on to its strongest, never back by way of the page at rest.
    @Test
    fun fromTheOpenDescriptionTheShadeGoesOnToTheCast() {
        app.bright = ONLY_UNDER_THE_OPEN_WORDS
        compose.openNineWintersNorth()
        compose.settledShades()
        compose.press(KEYCODE_DPAD_UP)
        val open = compose.shadesAfter(KEYCODE_DPAD_CENTER).last()
        compose.shadesAfter(KEYCODE_DPAD_DOWN)

        val leaving = compose.shadesAfter(KEYCODE_DPAD_DOWN)

        assertEquals(SAFE_STRENGTH, leaving.last().words!!, ROUNDING)
        assertTrue("$leaving", (listOf(open) + leaving).wordsSteps().all { it >= -ROUNDING })
        assertEquals(LIGHTEST, compose.shadesAfter(KEYCODE_DPAD_UP).last().words)
    }

    // A show's words end higher, with its seasons and episodes under them.
    @Test
    fun aShowsShadeHoldsFromLessToItsSeasonTabs() {
        app.bright = ONLY_UNDER_A_SHOWS_OPEN_WORDS
        app.changed = { it.withNote(LONG_NOTE) }
        compose.openShowCalled("Harbour Lights")
        assertEquals(LIGHTEST, compose.settledShades().words)
        compose.press(KEYCODE_DPAD_UP)

        val open = compose.shadesAfter(KEYCODE_DPAD_CENTER).last()

        assertTrue("$open", open.words!! > LIGHTEST && open.words < SAFE_STRENGTH)
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN).forEach { key ->
            val shades = compose.shadesAfter(key)
            assertTrue("after key $key: $shades", shades.all { it.isNear(open) })
        }
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Season"))
        assertEquals(LIGHTEST, compose.shadesAfter(KEYCODE_DPAD_DOWN).last().words)
    }

    private fun Shades.isNear(other: Shades) =
        abs(title!! - other.title!!) < ROUNDING && abs(words!! - other.words!!) < ROUNDING

    // How far the shade behind the words moves from each frame to the next.
    private fun List<Shades>.wordsSteps() = zipWithNext { from, to -> to.words!! - from.words!! }

    private companion object {
        const val LIGHTEST = 0.4f

        // Down to just above the meta line at rest.
        val ONLY_UNDER_THE_OPEN_WORDS = Rect(300, 0, 700, 680)
        val ONLY_UNDER_A_SHOWS_OPEN_WORDS = Rect(300, 0, 700, 440)
        val LONG_NOTE = "The night the lighthouse called, the whole harbor heard it. ".repeat(6)
    }
}
