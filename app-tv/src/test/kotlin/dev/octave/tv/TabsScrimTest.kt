package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Rect as Pixels
import android.provider.Settings
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.title.stage.Rgb
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.luminance
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

// Season tabs that reach past the words' column lie on a shade of their own, worked out once for every place they stand,
// so their names and the ring are seen over any picture and nothing the viewer does changes it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ManySeasonsApp::class)
class TabsScrimTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ManySeasonsApp

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        app.seasonCount = 9
    }

    @Test
    fun everyTabIsReadOverSnow() = assertEveryTabIsReadOver("b-snow-day.webp")

    @Test
    fun everyTabIsReadOverBrightWindows() = assertEveryTabIsReadOver("b-glasshouse.webp")

    @Test
    fun everyTabIsReadOverABrightStage() = assertEveryTabIsReadOver("b-velvet-static.webp")

    // At rest under the words, then with the page scrolled up to a season's still cards and focus back on the tabs.
    private fun assertEveryTabIsReadOver(backdrop: String) {
        app.backdrop = backdrop
        compose.openSaltmarshRadio()
        compose.settledShades()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEveryTabIsRead("at rest", KEYCODE_DPAD_RIGHT)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_UP)
        assertEveryTabIsRead("scrolled", KEYCODE_DPAD_LEFT)
    }

    private fun assertEveryTabIsRead(stand: String, key: Int) = repeat(app.seasonCount) {
        val screen = compose.screen()
        val tab = compose.focusedBounds()
        val ring = screen.leastContrast(StandardColors.focusRing, betweenTabAndRing(tab))
        assertTrue("$stand, the ring round ${compose.focusedName()} is at $ring", ring >= RING_RATIO)
        (1..app.seasonCount).map { "Season $it" }.minus(compose.focusedName()).forEach { name ->
            val at = compose.card(name).fetchSemanticsNode().boundsInRoot
            val words = screen.leastContrast(StandardColors.tabTextSelected, overAndUnderTheName(at))
            assertTrue("$stand, the name $name is at $words", words >= NAME_RATIO)
        }
        compose.press(key)
    }

    // Along each side, short of the corners, where the ring turns in.
    private fun betweenTabAndRing(tab: Rect) = listOf(
        Rect(tab.left + CORNER, tab.top - GAP, tab.right - CORNER, tab.top),
        Rect(tab.left + CORNER, tab.bottom, tab.right - CORNER, tab.bottom + GAP),
        Rect(tab.left - GAP, tab.top + CORNER, tab.left, tab.bottom - CORNER),
        Rect(tab.right, tab.top + CORNER, tab.right + GAP, tab.bottom - CORNER),
    )

    private fun overAndUnderTheName(tab: Rect) =
        listOf(tab.copy(bottom = tab.top + PADDING), tab.copy(top = tab.bottom - PADDING))

    // The least contrast `color` has with what is drawn in `places`.
    private fun Bitmap.leastContrast(color: Color, places: List<Rect>): Double {
        val light = luminance(Rgb.of(color))
        return places.flatMap { pixelsIn(it) }.minOf { pixel ->
            val under = luminance(Rgb.ofPixel(pixel))
            (max(light, under) + 0.05) / (min(light, under) + 0.05)
        }
    }

    private fun Bitmap.pixelsIn(place: Rect): List<Int> =
        (place.top.toInt() until place.bottom.toInt()).flatMap { line ->
            (place.left.toInt() until place.right.toInt()).map { column -> getPixel(column, line) }
        }

    // Through the tabs, a season of still cards, which scrolls the page, and back to Play; then along a row that slides.
    @Test
    fun nothingTheViewerDoesChangesTheTabsShade() {
        app.seasonCount = 15
        app.backdrop = "b-snow-day.webp"
        compose.openSaltmarshRadio()
        val settled = compose.settledShades()
        assertTrue("$settled", settled.tabs!! < SAFE_STRENGTH)

        val along = List(14) { KEYCODE_DPAD_RIGHT }
        val keys = listOf(KEYCODE_DPAD_DOWN) + along + listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP)
        keys.forEachIndexed { index, key ->
            val shades = compose.shadesAfter(key, FEW_FRAMES)
            assertEquals("press $index", listOf(settled), shades.distinct())
        }
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play episode 1"))
    }

    // A white part of the picture only the last tabs of the row reach: the words keep the lightest shade.
    @Test
    fun onlyTheTabsShadeAnswersForWhatLiesPastTheWords() {
        app.bright = Pixels(1480, 0, 1920, 1080)
        app.seasonCount = 15
        compose.openSaltmarshRadio()

        val shades = compose.settledShades()

        assertEquals(LIGHTEST, shades.words)
        assertTrue("$shades", shades.tabs!! > OVER_WHITE)
    }

    // The picture comes once the row has slid to its end, clear of a white edge its tabs stand on at its start: it is
    // read for the whole row, so sliding back needs no more.
    @Test
    fun aPictureThatComesAtTheLastTabIsReadForTheWholeRow() {
        app.bright = Pixels(1850, 0, 1920, 1080)
        app.seasonCount = 15
        app.wideGate = CompletableDeferred()
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(14) { compose.press(KEYCODE_DPAD_RIGHT) }
        app.wideGate.complete(Unit)

        val shades = compose.settledShades()

        assertEquals("Season 15", compose.focusedName())
        assertTrue("$shades", shades.tabs!! > OVER_WHITE)
    }

    // Until the picture has been read the tabs' shade is at its strongest, then it eases once to what they need.
    @Test
    fun theTabsShadeEasesOnceFromItsStrongestAsThePictureIsRead() {
        app.backdrop = "b-snow-day.webp"
        app.wideGate = CompletableDeferred()
        compose.openSaltmarshRadio()
        val before = compose.shadesAfter(KEYCODE_DPAD_DOWN).map { it.tabs!! }
        assertTrue("$before", before.all { it > SAFE_STRENGTH - ROUNDING })

        app.wideGate.complete(Unit)
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeByFrame()
            compose.shades().tabs!! < SAFE_STRENGTH - ROUNDING
        }
        val eased = compose.shadesAfter(KEYCODE_DPAD_RIGHT).map { it.tabs!! }

        val steps = (listOf(SAFE_STRENGTH) + eased).zipWithNext { from, to -> from - to }
        assertTrue("it turned back or jumped: $eased", steps.all { it in -ROUNDING..(SAFE_STRENGTH - eased.last()) / 2 })
    }

    // Read from the secure setting, which stands behind the device's switch before API 36.
    @Test
    @Config(sdk = [35])
    fun withMoreContrastTheTabsShadeStaysAtItsStrongest() {
        app.backdrop = "b-snow-day.webp"
        compose.openSaltmarshRadio()
        assertTrue(compose.settledShades().tabs!! < SAFE_STRENGTH)

        Settings.Secure.putInt(compose.activity.contentResolver, "high_text_contrast_enabled", 1)
        ShadowLooper.idleMainLooper()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        assertEquals(SAFE_STRENGTH, compose.shades().tabs)
    }

    // Three seasons end inside the words' column, whose own shade holds them.
    @Test
    fun tabsInsideTheWordsColumnHaveNoShadeOfTheirOwn() {
        app.seasonCount = 3
        compose.openSaltmarshRadio()

        assertNull(compose.settledShades().tabs)
    }

    // Over white, both shades reach right of the words, theirs thinning out: the picture is as dark there as further on,
    // where the tabs' lies all but alone.
    @Test
    fun whereTheTwoShadesMeetTheStrongerShows() {
        app.bright = Pixels(0, 0, 1920, 1080)
        compose.openSaltmarshRadio()
        compose.settledShades()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP).forEach(compose::press)

        val screen = compose.screen()
        val under = compose.focusedBounds().bottom.toInt() + UNDER_THE_TABS
        val alone = AndroidColor.red(screen.getPixel(1390, under))
        val both = listOf(1100, 1200, 1300).map { AndroidColor.red(screen.getPixel(it, under)) }

        assertTrue("$both where they meet, $alone where the words' is all but gone", both.all { it in alone - 1..alone + 1 })
    }

    private companion object {
        const val NAME_RATIO = 4.5
        const val RING_RATIO = 3.0

        // Between a tab and its ring, clear of the ring's own edge; and between a tab's edge and its name.
        const val GAP = 3f
        const val CORNER = 12f
        const val PADDING = 8f

        const val UNDER_THE_TABS = 14
        const val LIGHTEST = 0.4f
        const val OVER_WHITE = 0.6f
        const val FEW_FRAMES = 20
    }
}
