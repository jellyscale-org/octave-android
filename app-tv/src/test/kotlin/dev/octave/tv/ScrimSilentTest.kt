package dev.octave.tv

import android.graphics.Color
import android.graphics.Rect as Pixels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.title.stage.PageShade
import dev.octave.tv.title.stage.PageStrengths
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.Strengths
import dev.octave.tv.title.stage.PageStand
import dev.octave.tv.title.stage.ScrimStrength
import dev.octave.tv.title.stage.ShadePatch
import dev.octave.tv.title.stage.ShadePatches
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.ui.theme.OctaveColors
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
        val stand = PageStand(shade.apply {
            val safe = Strengths(SAFE_STRENGTH, SAFE_STRENGTH, SAFE_STRENGTH, SAFE_STRENGTH)
            strengths = PageStrengths(safe, safe)
        }, ScrollState(0))
        val source = object : PictureSource {
            override val server = "white-stage"
            override suspend fun fetch(name: String) = Fetched.Bytes(blackBut(Pixels(0, 0, 1920, 1080)))
        }
        compose.setContent {
            CompositionLocalProvider(LocalPictureSource provides source) {
                OctaveTheme(higherContrast = false, reducedMotion = false) {
                    Box(Modifier.fillMaxSize().background(OctaveColors.ground)) {
                        Stage("Glasshouse", SampleArt(wide = "b-white.png"), { Rect(120f, wordsTop, 980f, 984f) }, StageMarks(), page = stand)
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 10_000) { overTheWords() > 200 }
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

    // Where two shade patches overlap, the stronger shows and never the sum.
    @Test
    fun overlappingShadePatchesShowTheStrongerNeverTheSum() {
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                Box(Modifier.fillMaxSize().background(ComposeColor.White)) {
                    ShadePatches {
                        listOf(
                            ShadePatch(top = 100f, right = 1000f, strength = 0.5f, fadeAbove = 0f, fadeAcross = 1f),
                            ShadePatch(top = 300f, right = 1600f, strength = 0.6f, fadeAbove = 0f, fadeAcross = 1f),
                        )
                    }
                }
            }
        }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val onlyWeaker = Color.red(bitmap.getPixel(500, 200))
        val overlap = Color.red(bitmap.getPixel(500, 500))
        val onlyStronger = Color.red(bitmap.getPixel(1300, 500))

        assertTrue("expected stronger patch darker than weaker: $onlyStronger < $onlyWeaker", onlyStronger < onlyWeaker)
        assertEquals("overlap darkened past the stronger patch", onlyStronger.toFloat(), overlap.toFloat(), 1f)
    }

    // How light, of 255, the stage is where only the words at the top have a shade.
    private fun overTheWords(): Int = Color.red(compose.onRoot().captureToImage().asAndroidBitmap().getPixel(300, 300))

    private companion object {
        const val LOW = 700f
        const val HIGH = 200f
    }
}
