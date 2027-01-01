package dev.octave.tv

import android.app.Application
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.home.PICTURE_TAG
import dev.octave.tv.library.Library
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.pictures.AssetPictures
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.title.stage.Rgb
import dev.octave.tv.title.stage.luminance
import dev.octave.tv.ui.theme.PICTURE_LIFT
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The sample, with one of its wide pictures, `backdrop`, behind every title. The wide pictures wait on `wideGate`, and
// Saltmarsh Radio's poster, which gives its page its color, on `posterGate`.
internal class OneBackdropApp : Application(), LibraryOwner {
    var wideGate = CompletableDeferred(Unit)
    var posterGate = CompletableDeferred(Unit)
    var backdrop = "b-snow-day.webp"

    override val library: Library = object : Library by SampleLibrary {
        override fun pictures(assets: AssetManager): PictureSource = object : PictureSource {
            private val art = AssetPictures(assets)

            override val server get() = "one-backdrop-$backdrop-${posterGate.hashCode()}"

            override suspend fun fetch(name: String): Fetched {
                if (name == "p-saltmarsh.webp") posterGate.await()
                if (!name.startsWith("b-")) return art.fetch(name)
                wideGate.await()
                return art.fetch(backdrop)
            }
        }
    }
}

// The ring round a focused episode's still is seen over any picture behind it: the gap between the two is solid.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = OneBackdropApp::class)
class EpisodeRingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as OneBackdropApp

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // The two sample pictures that are brightest behind the row's right, where the page's shade has faded out.
    @Test
    fun theRingShowsRoundTheThirdAndFourthEpisodesOverSnow() = assertTheRingShowsOver("b-snow-day.webp")

    @Test
    fun theRingShowsRoundTheThirdAndFourthEpisodesOverBrightWindows() = assertTheRingShowsOver("b-glasshouse.webp")

    private fun assertTheRingShowsOver(backdrop: String) {
        app.backdrop = backdrop
        openTheThirdEpisode()
        compose.settledShades()

        val third = leastContrast()
        compose.press(KEYCODE_DPAD_RIGHT)
        val fourth = leastContrast()

        assertTrue("the third episode's ring is at $third, the fourth's at $fourth", min(third, fourth) >= RING_RATIO)
    }

    // The picture comes while an episode has focus: it changes nothing from the middle of the ring's line in, so not a
    // hairline of it shows along the gap, its round corners included.
    @Test
    fun nothingOfThePictureShowsInsideTheRing() = assertThePictureStaysOutsideTheRing()

    // On a screen where the design's pixels fall between the TV's own.
    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-tvdpi-notouch-dpad")
    fun nothingOfThePictureShowsInsideTheRingWherePixelsFallBetween() = assertThePictureStaysOutsideTheRing()

    private fun assertThePictureStaysOutsideTheRing() {
        app.wideGate = CompletableDeferred()
        openTheThirdEpisode()
        val ringsMiddle = 6 * PICTURE_LIFT
        val inside = pixelsRoundTheStill(-ALL_ACROSS..ringsMiddle - HALF_A_PIXEL)
        val outside = pixelsRoundTheStill(10f * PICTURE_LIFT..14f * PICTURE_LIFT)
        val before = compose.screen()

        app.wideGate.complete(Unit)
        compose.settledShades()
        val after = compose.screen()

        assertNotEquals("the picture never came", before.at(outside), after.at(outside))
        val changed = inside.count { (column, line) -> before.getPixel(column, line) != after.getPixel(column, line) }
        assertEquals("pixels inside the ring that show the picture", 0, changed)
    }

    // The title's color comes while an episode has focus, and the gap turns with it, solid in every frame.
    @Test
    fun theGapTurnsWithTheTitlesColor() {
        app.posterGate = CompletableDeferred()
        openTheThirdEpisode()
        compose.settledShades()
        val gap = pixelsRoundTheStill(GAP)
        val before = compose.screen().at(gap).distinct()
        compose.mainClock.autoAdvance = false

        app.posterGate.complete(Unit)
        val frames = List(CROSSFADE_FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            compose.screen().at(gap).distinct()
        }

        assertTrue("$frames", frames.all { it.size == 1 })
        assertNotEquals(before, frames.last())
    }

    // A key held to the row's end, and back short of its first episode: in every frame the ring and its solid gap are
    // round the focused episode alone.
    @Test
    fun theGapComesAndGoesWithTheRingWhileAKeyIsHeld() {
        openTheThirdEpisode()
        compose.settledShades()
        compose.mainClock.autoAdvance = false

        listOf(KEYCODE_DPAD_RIGHT to "Episode 7", KEYCODE_DPAD_LEFT to "Episode 2").forEach { (key, end) ->
            val held = compose.holdDown(key, repeats = 0, everyMillis = REPEAT_MILLIS)
            repeat(HELD_REPEATS) {
                watchEpisodes()
                held.repeat()
            }
            held.release()
            repeat(SETTLING) { watchEpisodes() }
            assertEquals(end, compose.focusedName().substringBefore(":"))
        }
    }

    private fun watchEpisodes() = repeat(FRAMES_A_REPEAT) {
        compose.mainClock.advanceTimeByFrame()
        val screen = compose.screen()
        val focused = focusedStill()
        stills().filter { it.width == STILL_WIDTH }.forEach { still ->
            val above = pixelsAbove(screen, still)
            val ringed = above.any(::isRing)
            assertEquals("a ring round the episode at $still, focus at $focused", still == focused, ringed)
            if (ringed) assertSolidUnderTheRing(above)
        }
    }

    // Down from the ring to the still: one pixel where the ring's edge falls, then the gap.
    private fun assertSolidUnderTheRing(above: List<Int>) {
        val gap = above.drop(above.indexOfLast(::isRing) + 2).take(2)
        assertEquals("the gap is not solid: ${above.map(Integer::toHexString)}", 1, gap.distinct().size)
        val contrast = contrastWithTheRing(gap.first())
        assertTrue("the ring is at $contrast: ${above.map(Integer::toHexString)}", contrast >= RING_RATIO)
    }

    private fun openTheThirdEpisode() {
        compose.openSaltmarshRadio()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
            .forEach(compose::press)
        assertEquals("Episode 3: The Lighthouse Keeper, Watched", compose.focusedName())
    }

    // The ring's least contrast with the pixels between it and the still.
    private fun leastContrast(): Double =
        compose.screen().at(pixelsRoundTheStill(GAP)).minOf(::contrastWithTheRing)

    private fun contrastWithTheRing(pixel: Int): Double {
        val ring = luminance(Rgb.of(StandardColors.focusRing))
        val beside = luminance(Rgb.ofPixel(pixel))
        return (max(ring, beside) + 0.05) / (min(ring, beside) + 0.05)
    }

    private fun Bitmap.at(pixels: List<Pair<Int, Int>>): List<Int> = pixels.map { (column, line) -> getPixel(column, line) }

    private fun pixelsAbove(screen: Bitmap, still: Rect): List<Int> =
        (still.top.toInt() - RING_ROOM..still.top.toInt()).map { screen.getPixel(still.center.x.toInt(), it) }

    private fun stills(): List<Rect> =
        compose.onAllNodes(hasTestTag(PICTURE_TAG), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }

    private fun focusedStill(): Rect =
        compose.onNode(hasTestTag(PICTURE_TAG) and hasAnyAncestor(isFocused()), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

    // The pixels whose middle lies within `reach` canvas pixels of the focused, lifted still's edge, round its corners.
    private fun pixelsRoundTheStill(reach: ClosedFloatingPointRange<Float>): List<Pair<Int, Int>> {
        val still = focusedStill()
        val unit = compose.activity.resources.displayMetrics.density / 2
        val corner = 12 * PICTURE_LIFT * unit
        val halfWidth = still.width / 2 * PICTURE_LIFT - corner
        val halfHeight = still.height / 2 * PICTURE_LIFT - corner
        val around = still.inflate(2 * RING_ROOM * unit)
        val pixels = (around.top.toInt()..around.bottom.toInt()).flatMap { line ->
            (around.left.toInt()..around.right.toInt()).map { column -> column to line }
        }
        return pixels.filter { (column, line) ->
            val across = abs(column + HALF_A_PIXEL - still.center.x) - halfWidth
            val down = abs(line + HALF_A_PIXEL - still.center.y) - halfHeight
            val away = hypot(max(across, 0f), max(down, 0f)) + min(max(across, down), 0f) - corner
            away / unit in reach
        }
    }

    private companion object {
        const val RING_RATIO = 3.0
        const val HALF_A_PIXEL = 0.5f

        // The lifted gap is 4.32 wide: a pixel with its middle this far out lies wholly in it, corners included.
        val GAP = 0.75f..3.5f

        // The lifted ring's room past the still, in canvas pixels, and further than any still is across.
        const val RING_ROOM = 24
        const val ALL_ACROSS = 1000f

        const val STILL_WIDTH = 480f
        const val REPEAT_MILLIS = 50L
        const val FRAMES_A_REPEAT = 3
        const val HELD_REPEATS = 4
        const val SETTLING = 10
        const val CROSSFADE_FRAMES = 40
    }
}
