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

// How long the notice that a failed audio switch went back stays, on the compose clock, and what it calls a track. A second failed switch inside
// the window can't happen through the screen, because a pick needs Subtitles and audio open, and opening it clears the
// notice; so replacing one is tried here.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class AudioFallbackComponentTest {
    @get:Rule
    val compose = createComposeRule()

    private val controls = PlayerControls(0L, Locale.ENGLISH, "Unknown") { 10_000L }
    private val french = soundTrack("sound.1", "fra")
    private val spanish = soundTrack("sound.2", "spa")
    private val english = soundTrack("sound.0", "eng")

    private fun soundTrack(id: String, language: String?, title: String? = null) = Track(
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
        title = title,
    )

    private fun show() = compose.setContent {
        DeviceOctaveTheme { Box(Modifier.fillMaxSize()) { AudioFallbackNotice(controls, opened = true) } }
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

    // The first one's six seconds end between a second one arriving and the screen drawing it: the second is not cleared
    // by them, and has its own six seconds.
    @Test
    fun aSecondOneAsTheFirstEndsKeepsItsOwnSixSeconds() {
        show()
        compose.mainClock.autoAdvance = false
        fallBack(french)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(5_990, ignoreFrameDuration = true)

        fallBack(spanish)
        compose.mainClock.advanceTimeBy(10, ignoreFrameDuration = true)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        holds(shows("Spanish"), "the second is shown as the first's time ends")
        after(5_000)
        holds(shows("Spanish"), "still shown at five seconds after it came")
        after(1_200)
        holds(!shows("Spanish"), "gone after its own six seconds")
    }

    // A track with no language the TV can name is called by its title, trimmed; a blank title is none, and the notice
    // names the track as the Audio list does.
    @Test
    fun aTrackIsNamedByItsTrimmedTitleOrAsAnUnknownLanguage() {
        show()
        fallBack(soundTrack("sound.3", language = null, title = "  Director’s commentary  "))
        compose.waitForIdle()
        holds(compose.onAllNodes(hasText("Couldn’t play Director’s commentary 5.1, DTS on this TV.")).fetchSemanticsNodes().isNotEmpty())

        fallBack(soundTrack("sound.4", language = null, title = "   "))
        compose.waitForIdle()
        holds(compose.onAllNodes(hasText("Couldn’t play Unknown language 5.1, DTS on this TV.")).fetchSemanticsNodes().isNotEmpty())
    }

    // Time that ended for a notice that has been replaced does not take the one that replaced it away.
    @Test
    fun theEndOfAnOldOneLeavesTheNewOne() {
        val first = FellBack(french, english)
        val second = FellBack(spanish, english)
        controls.fellBack = second

        controls.endFellBack(first)

        holds(controls.fellBack === second)
        controls.endFellBack(second)
        holds(controls.fellBack == null)
    }

    @Test
    fun theEndsSoonWarningTakesItAtOnceAndItDoesNotComeBack() {
        show()
        fallBack(french)
        compose.waitForIdle()
        holds(shows("French"))

        compose.runOnUiThread { controls.endsSoon.hear(true, alreadySaid = false) }
        compose.waitForIdle()
        holds(!shows("French"), "gone as the warning comes")

        compose.runOnUiThread { controls.endsSoon.hear(false, alreadySaid = false) }
        compose.waitForIdle()
        holds(!shows("French"), "not back when the warning clears")
    }

    @Test
    fun oneThatComesWhileTheWarningIsUpNeverShows() {
        show()
        compose.runOnUiThread { controls.endsSoon.hear(true, alreadySaid = false) }
        fallBack(french)
        compose.waitForIdle()
        compose.runOnUiThread { controls.endsSoon.hear(false, alreadySaid = false) }
        compose.waitForIdle()

        holds(!shows("French"))
    }

    // With the warning left to the bar, which is hidden, the corner is free.
    @Test
    fun aWarningThatIsNotOnScreenDoesNotTakeIt() {
        show()
        compose.runOnUiThread { controls.endsSoon.hear(true, alreadySaid = true) }
        fallBack(french)
        compose.waitForIdle()

        holds(shows("French"))
    }

    @Test
    fun whenPreviousIsUnknownTheSecondLineIsLeftOut() {
        show()
        compose.runOnUiThread { controls.fellBack = FellBack(french, previous = null) }
        compose.waitForIdle()

        holds(shows("Couldn’t play French 5.1, DTS on this TV."))
        holds(!shows("Playing "))
    }
}
