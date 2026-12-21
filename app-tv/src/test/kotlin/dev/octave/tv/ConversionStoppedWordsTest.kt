package dev.octave.tv

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.session.SignIns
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

// The stopped conversion's words where the server's address isn't known, and its episode wording.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ConversionStoppedWordsTest {
    @get:Rule
    val compose = createComposeRule()

    // An episode names its title, its show and place above it, and the place it plays from; with no known address the
    // words say "This address".
    @Test
    fun anEpisodeWithNoKnownAddressSaysThisAddress() {
        val request = PlayRequest(
            "Storm Signal",
            KIND_EPISODE,
            PlaySource.Server("episode", SignIns()),
            startMs = null,
            showName = "Saltmarsh Radio",
            seasonNumber = 2,
            episodeNumber = 4,
        )
        show(request, Unplayable.ConversionStopped(address = null, placeMs = 3_733_000L))

        compose.onNode(hasText("Storm Signal stopped")).assertIsDisplayed()
        compose.onNode(hasText("Saltmarsh Radio · Season 2, episode 4")).assertIsDisplayed()
        compose.onNode(
            hasText(
                "It’s converted for this TV as it plays, and the conversion fell behind the film. " +
                    "This address may be busy, or need a faster machine.",
            ),
        ).assertIsDisplayed()
        compose.onNode(hasContentDescription("Play from 1:02:13")).assertIsDisplayed()
        compose.onNode(hasText("Back to Saltmarsh Radio")).assertIsDisplayed()
        compose.onNode(hasText("Play in lower quality")).assertDoesNotExist()
        compose.onNode(hasText("Try again")).assertDoesNotExist()
    }

    // A known address is named in the body, and no word says "server".
    @Test
    fun aKnownAddressIsNamedAndTheWordsNeverSayServer() {
        val request = PlayRequest("Glasshouse", KIND_FILM, PlaySource.Server("film", SignIns()), startMs = null)
        show(request, Unplayable.ConversionStopped(address = "media.example.com", placeMs = 62_000L))

        compose.onNode(hasText("Glasshouse stopped")).assertIsDisplayed()
        compose.onNode(
            hasText(
                "It’s converted for this TV as it plays, and the conversion fell behind the film. " +
                    "media.example.com may be busy, or need a faster machine.",
            ),
        ).assertIsDisplayed()
        compose.onNode(hasContentDescription("Play from 1:02")).assertIsDisplayed()
        compose.onNode(hasText("Back to Glasshouse")).assertIsDisplayed()
        compose.onNode(hasText("server", substring = true, ignoreCase = true)).assertDoesNotExist()
    }

    private fun show(request: PlayRequest, why: Unplayable.ConversionStopped) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            DeviceOctaveTheme {
                CantPlay(why, request, onTryAgain = {}, onBack = {})
            }
        }
    }
}
