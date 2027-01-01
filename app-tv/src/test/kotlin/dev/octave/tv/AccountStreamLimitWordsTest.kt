package dev.octave.tv

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.contract.Action
import dev.octave.session.SignIns
import dev.octave.tv.library.Loaded
import dev.octave.tv.player.ACCOUNT_STREAM_LIMIT
import dev.octave.tv.player.CantPlay
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.KIND_FILM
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

private fun limitBody(addressWords: String) =
    "Your account is already playing on as many screens as $addressWords allows. " +
        "Paused ones count too, until they’re stopped or left for a while."

// The account at its screen limit: Can't play names the title, never the device or the account, says the server by
// its address or as "this address", and offers Try again with Back to the title beside it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class AccountStreamLimitWordsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aFilmWithItsServersAddressSaysSo() {
        val request = PlayRequest(
            "The Quiet Coast",
            KIND_FILM,
            PlaySource.Server("film", SignIns()),
            startMs = null,
        )
        show(request, refused(address = "media.example.com"))

        compose.onNode(hasText("The Quiet Coast can’t play right now")).assertIsDisplayed()
        compose.onNode(hasText(limitBody("media.example.com"))).assertIsDisplayed()
        compose.onNode(hasContentDescription("Try again")).assertIsDisplayed()
        compose.onNode(hasText("Back to The Quiet Coast")).assertIsDisplayed()
        compose.onNode(hasText("on this TV", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("on this device", substring = true)).assertDoesNotExist()
    }

    @Test
    fun aNamedEpisodeNamesItselfAboveItsPlaceWithBackToItsShow() {
        val request = PlayRequest(
            "Storm Signal",
            KIND_EPISODE,
            PlaySource.Server("episode", SignIns()),
            startMs = null,
            showName = "Saltmarsh Radio",
            seasonNumber = 2,
            episodeNumber = 4,
        )
        show(request, refused(address = "media.example.com"))

        compose.onNode(hasText("Saltmarsh Radio · Season 2, episode 4")).assertIsDisplayed()
        compose.onNode(hasText("Storm Signal can’t play right now")).assertIsDisplayed()
        compose.onNode(hasText(limitBody("media.example.com"))).assertIsDisplayed()
        compose.onNode(hasText("Try again")).assertIsDisplayed()
        compose.onNode(hasText("Back to Saltmarsh Radio")).assertIsDisplayed()
    }

    @Test
    fun anUntitledEpisodeGoesByItsNumber() {
        val request = PlayRequest(
            "Saltmarsh Radio",
            KIND_EPISODE,
            PlaySource.Server("episode", SignIns()),
            startMs = null,
            showName = "Saltmarsh Radio",
            seasonNumber = 2,
            episodeNumber = 4,
        )
        show(request, refused(address = "media.example.com"))

        compose.onNode(hasText("Saltmarsh Radio · Season 2, episode 4")).assertIsDisplayed()
        compose.onNode(hasText("Episode 4 can’t play right now")).assertIsDisplayed()
        compose.onNode(hasText("Back to Saltmarsh Radio")).assertIsDisplayed()
    }

    @Test
    fun anUnknownAddressIsThisAddress() {
        val request = PlayRequest(
            "The Quiet Coast",
            KIND_FILM,
            PlaySource.Server("film", SignIns()),
            startMs = null,
        )
        show(request, refused(address = null))

        compose.onNode(hasText(limitBody("this address"))).assertIsDisplayed()
    }

    @Test
    fun aBlankAddressIsThisAddress() {
        val request = PlayRequest(
            "The Quiet Coast",
            KIND_FILM,
            PlaySource.Server("film", SignIns()),
            startMs = null,
        )
        show(request, refused(address = "  "))

        compose.onNode(hasText(limitBody("this address"))).assertIsDisplayed()
    }

    // A reason Octave doesn't know gets the same retryable words as failed, with Try again and Back to the title.
    @Test
    fun anUnknownReasonUsesTheFailedWords() {
        val request = PlayRequest(
            "The Quiet Coast",
            KIND_FILM,
            PlaySource.Server("film", SignIns()),
            startMs = null,
        )
        show(request, Unplayable.Refused(Loaded.Problem("something-new", Action.RETRY), "media.example.com"))

        compose.onNode(hasText("The Quiet Coast can’t play right now")).assertIsDisplayed()
        compose.onNode(
            hasText(
                "Something went wrong at media.example.com. Try again in a moment. " +
                    "If it keeps happening, whoever runs it can find the reason in its log.",
            ),
        ).assertIsDisplayed()
        compose.onNode(hasText("Try again")).assertIsDisplayed()
        compose.onNode(hasText("Back to The Quiet Coast")).assertIsDisplayed()
        compose.onNode(hasText("Back to details")).assertDoesNotExist()
    }

    // device-cannot-play uses its own heading, body, and button order with Back to the title primary.
    @Test
    fun deviceCannotPlayUsesItsOwnWordsAndButtonOrder() {
        val request = PlayRequest(
            "The Quiet Coast",
            KIND_FILM,
            PlaySource.Server("film", SignIns()),
            startMs = null,
        )
        show(request, Unplayable.Refused(Loaded.Problem("device-cannot-play", Action.CHOOSE_ANOTHER), "media.example.com"))

        compose.onNode(hasText("The Quiet Coast can’t play on this TV")).assertIsDisplayed()
        compose.onNode(hasText("Couldn’t convert it into a format this TV plays.")).assertIsDisplayed()
        compose.onNode(hasText("Try again")).assertIsDisplayed()
        compose.onNode(hasText("Back to The Quiet Coast")).assertIsDisplayed()
    }

    private fun refused(address: String?) =
        Unplayable.Refused(Loaded.Problem(ACCOUNT_STREAM_LIMIT, Action.RETRY), address)

    private fun show(request: PlayRequest, why: Unplayable.Refused) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            DeviceOctaveTheme {
                CantPlay(why, request, onTryAgain = {}, onBack = {})
            }
        }
    }
}
