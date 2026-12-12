package dev.octave.tv

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.tv.grid.PosterCard
import dev.octave.tv.home.PICTURE_TAG
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

// A 1080p screen at a lower density than the TV's usual one: 1280x720 dp at hdpi, 1.5 pixels to the dp.
private const val TV_1080P_HDPI = "w1280dp-h720dp-land-television-hdpi-notouch-dpad"

// How far a drawn pixel may be from its color. A lifted picture's antialiased edge falls between pixels and can land
// within a shade of the place line's track, so only a pixel drawn in the color itself counts.
private const val SHADE = 8

// A focused poster's lifted ring clears the place line under it, and the caption keeps the place a poster without a
// place line gives it, at any density.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaceLineClearanceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(sdk = [36], qualifiers = TV_1080P)
    fun theRingClearsThePlaceLineAtTheTvsDensity() = assertRingClearsThePlaceLine()

    @Test
    @Config(sdk = [36], qualifiers = TV_1080P_HDPI)
    fun theRingClearsThePlaceLineAtALowerDensity() = assertRingClearsThePlaceLine()

    private fun assertRingClearsThePlaceLine() {
        // A TV is never in touch mode, where a poster could not take focus.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.activityRule.scenario.recreate()
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                Row(Modifier.padding(60.dp), horizontalArrangement = Arrangement.spacedBy(60.dp)) {
                    PosterCard(placed, 280, { true }, {}, Modifier.testTag(PLACED))
                    PosterCard(unplaced, 280, { true }, {}, Modifier.testTag(UNPLACED))
                }
            }
        }
        compose.onNodeWithTag(PLACED).performSemanticsAction(SemanticsActions.RequestFocus)
        val screen = compose.screen()
        val picture = pictureOf(PLACED)

        // Down a column the place line's track crosses, past the watched part.
        val column = (picture.right - picture.width / 10).roundToInt()
        val foot = picture.bottom.roundToInt()
        val below = (foot until foot + (picture.height / 5).roundToInt())
        val ringFoot = below.filter { screen.isShade(column, it, StandardColors.focusRing) }
        val track = below.filter { screen.isShade(column, it, StandardColors.progressTrack) }
        assertFalse("no ring under the picture", ringFoot.isEmpty())
        assertFalse("no place line under the picture", track.isEmpty())
        assertTrue("the ring's foot at $ringFoot runs into the place line at $track", ringFoot.max() < track.min())
        // The line drawn over the ring would leave its foot thinner than its top.
        val top = picture.top.roundToInt()
        val ringTop = (top - (picture.height / 5).roundToInt() until top).filter { screen.isShade(column, it, StandardColors.focusRing) }
        assertTrue("the ring's foot is ${ringFoot.size} px, its top ${ringTop.size}", ringFoot.size >= ringTop.size - 1)

        val placedGap = firstWords(screen, PLACED) - foot
        val unplacedGap = firstWords(screen, UNPLACED) - pictureOf(UNPLACED).bottom.roundToInt()
        assertTrue("the caption is $placedGap px under a placed picture, $unplacedGap without", abs(placedGap - unplacedGap) <= 1)
    }

    private fun pictureOf(card: String): Rect =
        compose.onAllNodes(hasTestTag(PICTURE_TAG) and hasAnyAncestor(hasTestTag(card)), useUnmergedTree = true)
            .fetchSemanticsNodes().first().boundsInRoot

    // The first line of pixels under the card's picture with its caption's words in it.
    private fun firstWords(screen: Bitmap, card: String): Int {
        val picture = pictureOf(card)
        val foot = picture.bottom.roundToInt()
        return (foot until screen.height).first { line ->
            screen.inkIn(Rect(picture.left, line.toFloat(), picture.right, line + 1f)) > 0
        }
    }

    private fun Bitmap.isShade(x: Int, y: Int, color: Color): Boolean {
        val pixel = getPixel(x, y)
        val wanted = color.toArgb()
        return listOf(16, 8, 0).all { shift -> abs((pixel shr shift and 0xFF) - (wanted shr shift and 0xFF)) <= SHADE }
    }

    private companion object {
        const val PLACED = "placed"
        const val UNPLACED = "unplaced"
        val placed = SampleTitle.Film("Glasshouse", 2019, 104, place = SampleProgress(watched = 0.2f, minutesLeft = 80))
        val unplaced = SampleTitle.Film("Glasshouse", 2019, 104)
    }
}
