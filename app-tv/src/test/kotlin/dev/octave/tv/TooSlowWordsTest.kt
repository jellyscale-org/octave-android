package dev.octave.tv

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.session.SignIns
import dev.octave.tv.player.CantPlay
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.PlayRequest
import dev.octave.tv.player.PlaySource
import dev.octave.tv.player.Unplayable
import dev.octave.tv.ui.theme.DeviceOctaveTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The too-slow refusal's words where the server's address isn't known, and its episode wording.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class TooSlowWordsTest {
    @get:Rule
    val compose = createComposeRule()

    // An episode with no name of its own goes by its number, and the server's address falls back to "The server".
    @Test
    fun anUnnamedEpisodeWithNoKnownAddressSaysTheServer() {
        val request = PlayRequest(
            "Saltmarsh Radio",
            KIND_EPISODE,
            PlaySource.Server("episode", SignIns()),
            startMs = null,
            showName = "Saltmarsh Radio",
            seasonNumber = 2,
            episodeNumber = 4,
        )
        show(
            request,
            Unplayable.TooSlow(
                address = null,
                triedVersionIds = listOf("only"),
                otherVersionId = null,
                currentVersionId = "only",
            ),
        )

        compose.onNode(hasText("Episode 4 can’t play")).assertIsDisplayed()
        compose.onNode(hasText("Saltmarsh Radio · Season 2, episode 4")).assertIsDisplayed()
        compose.onNode(
            hasText(
                "The server can’t convert it fast enough to play on this TV. Whoever runs your server can add a faster machine, or a second one.",
            ),
        ).assertIsDisplayed()
        compose.onNode(hasContentDescription("Back to Saltmarsh Radio")).assertIsDisplayed()
        compose.onNode(hasText("Choose another version")).assertDoesNotExist()
    }

    // A named episode names its title, and another version is the primary action with Back to the show beside it.
    @Test
    fun aNamedEpisodeOffersAnotherVersionAndNamesItsShow() {
        val request = PlayRequest(
            "Storm Signal",
            KIND_EPISODE,
            PlaySource.Server("episode", SignIns()),
            startMs = null,
            showName = "Saltmarsh Radio",
            seasonNumber = 2,
            episodeNumber = 4,
        )
        show(
            request,
            Unplayable.TooSlow(
                address = "media.example.com",
                triedVersionIds = listOf("first"),
                otherVersionId = "second",
                currentVersionId = "first",
            ),
        )

        compose.onNode(hasText("Storm Signal can’t play")).assertIsDisplayed()
        compose.onNode(hasText("Saltmarsh Radio · Season 2, episode 4")).assertIsDisplayed()
        compose.onNode(
            hasText("media.example.com can’t convert it fast enough to play on this TV. Another version may play."),
        ).assertIsDisplayed()
        compose.onNode(hasContentDescription("Choose another version")).assertIsDisplayed()
        compose.onNode(hasText("Back to Saltmarsh Radio")).assertIsDisplayed()
        compose.onNode(hasText("Try again")).assertDoesNotExist()
    }

    private fun show(request: PlayRequest, why: Unplayable.TooSlow) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            DeviceOctaveTheme {
                CantPlay(why, request, onTryAgain = {}, onBack = {})
            }
        }
    }
}
