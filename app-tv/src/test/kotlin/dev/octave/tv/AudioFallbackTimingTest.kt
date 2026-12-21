package dev.octave.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.octave.contract.Track
import dev.octave.tv.player.AudioFallbackNotice
import dev.octave.tv.player.FellBack
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.ui.theme.DeviceOctaveTheme
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// How long the notice that a failed audio switch went back stays, on the compose clock. A second failed switch inside
// the window can't happen through the screen, because a pick needs Subtitles and audio open, and opening it clears the
// notice; so replacing one is tried here.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class AudioFallbackTimingTest {
    @get:Rule
    val compose = createComposeRule()

    private val controls = PlayerControls(0L, Locale.ENGLISH, "Unknown") { 10_000L }
    private val french = soundTrack("sound.1", "fra")
    private val spanish = soundTrack("sound.2", "spa")
    private val english = soundTrack("sound.0", "eng")

    private fun soundTrack(id: String, language: String) = Track(
        audioDescription = false,
        beside = false,
        channels = 6,
        codec = "dts",
        commentary = false,
        default = false,
        forced = false,
        hearingImpaired = false,
        id = id,
        image = false,
        kind = "audio",
        language = language,
        text = false,
        title = null,
    )

    private fun show() = compose.setContent {
        DeviceOctaveTheme { Box(Modifier.fillMaxSize()) { AudioFallbackNotice(controls) } }
    }

    private fun shows(word: String) = compose.onAllNodes(hasText(word, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun holds(condition: Boolean, why: String = "") = assertTrue(why, condition)

    private fun after(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun fallBack(picked: Track) = compose.runOnUiThread { controls.fellBack = FellBack(picked, english) }

    @Test
    fun itStaysSixSecondsAndIsSpokenOnce() {
        show()
        fallBack(french)
        compose.waitForIdle()

        holds(shows("French"), "shown at once")
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assertCountEquals(1)
        after(5_000)
        holds(shows("French"), "still shown at five seconds")
        after(1_200)
        holds(!shows("French"), "gone after six")
    }

    @Test
    fun aSecondOneReplacesTheFirstAndStartsTheSixSecondsAgain() {
        show()
        fallBack(french)
        compose.waitForIdle()
        after(4_000)

        fallBack(spanish)
        compose.waitForIdle()
        holds(shows("Spanish") && !shows("French"), "replaced, not stacked")
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assertCountEquals(1)

        after(4_000)
        holds(shows("Spanish"), "the first one's six seconds don't end it")
        after(2_200)
        holds(!shows("Spanish"), "gone six seconds after the second")
    }

    @Test
    fun theEndsSoonWarningTakesItAtOnceAndItDoesNotComeBack() {
        show()
        fallBack(french)
        compose.waitForIdle()
        holds(shows("French"))

        compose.runOnUiThread { controls.endsSoon = true }
        compose.waitForIdle()
        holds(!shows("French"), "gone as the warning comes")

        compose.runOnUiThread { controls.endsSoon = false }
        compose.waitForIdle()
        holds(!shows("French"), "not back when the warning clears")
    }

    @Test
    fun oneThatComesWhileTheWarningIsUpNeverShows() {
        show()
        compose.runOnUiThread { controls.endsSoon = true }
        fallBack(french)
        compose.waitForIdle()
        compose.runOnUiThread { controls.endsSoon = false }
        compose.waitForIdle()

        holds(!shows("French"))
    }
}
