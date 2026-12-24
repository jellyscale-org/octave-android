package dev.octave.tv

import android.graphics.Color
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.title.stage.PageShade
import dev.octave.tv.title.stage.PageStand
import dev.octave.tv.title.stage.ScrimStrength
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A screen reader may ask what is on the stage at any moment, between two frames too. Asking changes nothing drawn.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ScrimSilentTest {
    @get:Rule
    val compose = createComposeRule()

    private val shade = PageShade()
    private var wordsTop by mutableStateOf(LOW)

    // The words go to the top of the screen as the page turns: the shade eases after them from where it was drawn, though
    // the stage was read once they had moved.
    @Test
    fun readingTheStageAsThePageTurnsLeavesTheScrimWhereItWasDrawn() {
        val stand = PageStand(shade, ScrollState(0), about = false)
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                Stage("Glasshouse", SampleArt(), { Rect(120f, wordsTop, 980f, 960f) }, StageMarks(), page = stand)
            }
        }
        val drawn = overTheWords()
        val stage = compose.onRoot().fetchSemanticsNode().root as RootForTest
        compose.mainClock.autoAdvance = false

        compose.runOnUiThread {
            wordsTop = HIGH
            Snapshot.sendApplyNotifications()
            val read = stage.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).mapNotNull { it.config.getOrNull(ScrimStrength) }
            assertEquals(1, read.size)
            shade.turn()
        }
        compose.mainClock.advanceTimeByFrame()
        val turned = overTheWords()
        compose.mainClock.autoAdvance = true

        assertEquals(drawn.toFloat(), turned.toFloat(), 1f)
        assertTrue("it never followed: $drawn, then ${overTheWords()}", overTheWords() < drawn - 1)
    }

    // How light, of 255, the stage is where only the words at the top have a shade.
    private fun overTheWords(): Int = Color.red(compose.onRoot().captureToImage().asAndroidBitmap().getPixel(300, 300))

    private companion object {
        const val LOW = 700f
        const val HIGH = 200f
    }
}
