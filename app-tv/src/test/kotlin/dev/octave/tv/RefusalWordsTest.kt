package dev.octave.tv

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.contract.Action
import dev.octave.session.SignIns
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.Loaded
import dev.octave.tv.player.CantPlay
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayRequest
import dev.octave.tv.player.PlaySource
import dev.octave.tv.player.StopCause
import dev.octave.tv.player.Unplayable
import dev.octave.tv.ui.theme.DeviceOctaveTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Exact wording, button order, focus, alert semantics, address fallback, and episode phrasing for every Play refusal.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class RefusalWordsTest {
    @get:Rule
    val compose = createComposeRule()

    private fun film() = PlayRequest("Glasshouse", KIND_FILM, PlaySource.Server("film", SignIns()), startMs = null)

    private fun episode() = PlayRequest(
        "Storm Signal",
        KIND_EPISODE,
        PlaySource.Server("episode", SignIns()),
        startMs = null,
        showName = "Saltmarsh Radio",
        seasonNumber = 2,
        episodeNumber = 4,
    )

    private fun showCases(request: PlayRequest, first: Unplayable): (Unplayable) -> Unit {
        var current by mutableStateOf(first)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val inputMode = LocalInputModeManager.current
            SideEffect { inputMode.requestInputMode(InputMode.Keyboard) }
            DeviceOctaveTheme {
                key(current) {
                    CantPlay(current, request, onTryAgain = {}, onBack = {})
                }
            }
        }
        compose.waitForIdle()
        return { next ->
            compose.runOnIdle { current = next }
            compose.waitForIdle()
        }
    }

    private fun assertAlert(heading: String, body: String) {
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive)
                .and(hasAnyDescendant(hasText(heading)))
                .and(hasAnyDescendant(hasText(body))),
        ).assertExists()
    }

    private fun assertFocused(label: String) {
        compose.onNode(hasContentDescription(label)).assertIsDisplayed().assertIsFocused()
    }

    @Test
    fun machinesBusyShowsExactWordsAndFocusesTryAgain() {
        showCases(film(), Unplayable.Refused(Loaded.Problem("machines-busy", Action.RETRY), "media.example.com"))

        val heading = "Glasshouse can’t play right now"
        val body = "media.example.com is too busy to convert it for this TV. Try again later."
        compose.onNode(hasText(heading)).assertIsDisplayed()
        compose.onNode(hasText(body)).assertIsDisplayed()
        compose.onNode(hasText("Back to Glasshouse")).assertIsDisplayed()
        assertFocused("Try again")
        assertAlert(heading, body)
    }

    @Test
    fun cannotConvertNowShowsExactWordsAndUnknownAddressFallback() {
        showCases(film(), Unplayable.Refused(Loaded.Problem("cannot-convert-now", Action.ASK_OPERATOR), address = null))

        val heading = "Glasshouse can’t play right now"
        val body = "This address can’t convert it for this TV right now. If trying again doesn’t help, whoever runs it can find the reason in its log."
        compose.onNode(hasText(heading)).assertIsDisplayed()
        compose.onNode(hasText(body)).assertIsDisplayed()
        compose.onNode(hasText("Back to Glasshouse")).assertIsDisplayed()
        assertFocused("Try again")
        assertAlert(heading, body)
    }

    @Test
    fun retryableRefusalsUseExactWords() {
        val cases = listOf(
            Triple("not-ready", Action.RETRY, "This address is still getting it ready. Try again in a few minutes."),
            Triple("unavailable", Action.RETRY, "This address isn’t ready yet. It may be starting up. Try again in a few minutes."),
            Triple("failed", Action.RETRY, "Something went wrong at this address. Try again in a moment. If it keeps happening, whoever runs it can find the reason in its log."),
            Triple("some-new-reason", Action.ASK_OPERATOR, "Something went wrong at this address. Try again in a moment. If it keeps happening, whoever runs it can find the reason in its log."),
        )
        val setCase = showCases(film(), Unplayable.Refused(Loaded.Problem(cases.first().first, cases.first().second), address = "  "))
        cases.forEachIndexed { index, (reason, action, body) ->
            if (index > 0) setCase(Unplayable.Refused(Loaded.Problem(reason, action), address = "  "))

            compose.onNode(hasText("Glasshouse can’t play right now")).assertIsDisplayed()
            compose.onNode(hasText(body)).assertIsDisplayed()
            assertFocused("Try again")
            compose.onNode(hasText("Back to Glasshouse")).assertIsDisplayed()
            assertAlert("Glasshouse can’t play right now", body)
        }
    }

    @Test
    fun nonRetryableRefusalsShowBackOnly() {
        val cases = listOf(
            Triple("film-gone", Action.RELOAD, "Its file can’t be found at media.example.com. It may have been moved or removed."),
            Triple("film-unreadable", Action.ASK_OPERATOR, "media.example.com can’t read its file, which may be damaged. Whoever runs it can repair or replace the file."),
            Triple("cannot-play-yet", Action.CHOOSE_ANOTHER, "It’s a copy of a whole disc, and Octave can’t play those yet."),
            Triple("version-not-found", Action.RELOAD, "The version asked for is no longer there. It may have been replaced."),
            Triple("track-unavailable", Action.CHOOSE_ANOTHER, "The audio or subtitles chosen for it can’t be sent to this TV. Choose others, then play it again."),
            Triple("track-not-found", Action.RELOAD, "The audio or subtitles chosen for it can’t be sent to this TV. Choose others, then play it again."),
        )
        val setCase = showCases(film(), Unplayable.Refused(Loaded.Problem(cases.first().first, cases.first().second), address = "media.example.com"))
        cases.forEachIndexed { index, (reason, action, body) ->
            if (index > 0) setCase(Unplayable.Refused(Loaded.Problem(reason, action), address = "media.example.com"))

            compose.onNode(hasText("Glasshouse can’t play")).assertIsDisplayed()
            compose.onNode(hasText(body)).assertIsDisplayed()
            compose.onNode(hasText("Try again")).assertDoesNotExist()
            assertFocused("Back to Glasshouse")
            assertAlert("Glasshouse can’t play", body)
        }
    }

    @Test
    fun midFilmGoneAndChangedSayStopped() {
        val setCase = showCases(
            film(),
            Unplayable.Refused(Loaded.Problem("film-gone", Action.RELOAD), "media.example.com", midFilm = true),
        )
        compose.onNode(hasText("Glasshouse stopped")).assertIsDisplayed()
        compose.onNode(hasText("Its file can’t be found at media.example.com. It may have been moved or removed.")).assertIsDisplayed()
        assertFocused("Back to Glasshouse")

        setCase(Unplayable.Refused(Loaded.Problem("film-changed", Action.PLAY_AGAIN), "media.example.com", midFilm = true, placeMs = 3_733_000L))
        compose.onNode(hasText("Glasshouse stopped")).assertIsDisplayed()
        compose.onNode(hasText("Its file was changed while it was playing. Try again in a few minutes.")).assertIsDisplayed()
        assertFocused("Play from 1:02:13")
        compose.onNode(hasText("Back to Glasshouse")).assertIsDisplayed()
    }

    @Test
    fun deviceCannotPlayFocusesBackToTitle() {
        showCases(film(), Unplayable.Refused(Loaded.Problem("device-cannot-play", Action.CHOOSE_ANOTHER), "media.example.com"))

        compose.onNode(hasText("Glasshouse can’t play on this TV")).assertIsDisplayed()
        compose.onNode(hasText("Couldn’t convert it into a format this TV plays.")).assertIsDisplayed()
        compose.onNode(hasText("Try again")).assertIsDisplayed()
        assertFocused("Back to Glasshouse")
    }

    @Test
    fun renditionUnavailableShowsBothForms() {
        val setCase = showCases(film(), Unplayable.RenditionUnavailable(listOf("v1"), otherVersionId = "v2", currentVersionId = "v1"))
        compose.onNode(hasText("Glasshouse can’t play")).assertIsDisplayed()
        compose.onNode(hasText("The picture asked for can’t be made for this TV. Another version may play.")).assertIsDisplayed()
        assertFocused("Choose another version")
        compose.onNode(hasText("Back to Glasshouse")).assertIsDisplayed()

        setCase(Unplayable.RenditionUnavailable(listOf("v1"), otherVersionId = null, currentVersionId = "v1"))
        compose.onNode(hasText("Glasshouse can’t play")).assertIsDisplayed()
        compose.onNode(hasText("The picture asked for can’t be made for this TV.")).assertIsDisplayed()
        compose.onNode(hasText("Choose another version")).assertDoesNotExist()
        assertFocused("Back to Glasshouse")
    }

    @Test
    fun episodesUseShowPlaceAndBackToShow() {
        showCases(episode(), Unplayable.Refused(Loaded.Problem("machines-busy", Action.RETRY), "media.example.com"))

        compose.onNode(hasText("Saltmarsh Radio · Season 2, episode 4")).assertIsDisplayed()
        compose.onNode(hasText("Storm Signal can’t play right now")).assertIsDisplayed()
        compose.onNode(hasText("Back to Saltmarsh Radio")).assertIsDisplayed()
    }

    @Test
    fun unnamedAndUnknownDeliveryUseApprovedWords() {
        val setCase = showCases(film(), Unplayable.Refused(Loaded.Problem("forbidden", Action.ASK_OPERATOR), "media.example.com"))
        compose.onNode(hasText("Glasshouse can’t play right now")).assertIsDisplayed()
        compose.onNode(
            hasText(
                "Something went wrong at media.example.com. Try again in a moment. " +
                    "If it keeps happening, whoever runs it can find the reason in its log.",
            ),
        ).assertIsDisplayed()
        assertFocused("Try again")

        setCase(Unplayable.Refused(Loaded.Problem("invalid-request", Action.UPDATE_APP), "media.example.com"))
        compose.onNode(hasText("Glasshouse can’t play right now")).assertIsDisplayed()
        compose.onNode(
            hasText(
                "Something went wrong at media.example.com. Try again in a moment. " +
                    "If it keeps happening, whoever runs it can find the reason in its log.",
            ),
        ).assertIsDisplayed()
        assertFocused("Try again")

        setCase(Unplayable.Refused(Loaded.Problem(GENERAL_REASON, Action.CHOOSE_ANOTHER), "media.example.com"))
        compose.onNode(hasText("Octave can’t play Glasshouse")).assertIsDisplayed()
        compose.onNode(hasText("media.example.com sent something this version of Octave doesn’t understand. Updating Octave may fix it.")).assertIsDisplayed()
        compose.onNode(hasText("Try again")).assertDoesNotExist()
        assertFocused("Back to Glasshouse")

        setCase(Unplayable.Refused(Loaded.Problem("title-not-found", Action.RELOAD), "media.example.com"))
        compose.onNode(hasText("This film isn’t available any more")).assertIsDisplayed()
        assertFocused("Back")
    }

    @Test
    fun notArrivingUsesApprovedWordsAndAddressFallback() {
        val setCase = showCases(film(), Unplayable.Stopped(started = false, StopCause.NotArriving, address = null))
        compose.onNode(hasText("Glasshouse isn’t starting")).assertIsDisplayed()
        compose.onNode(hasText("It isn’t arriving from this address fast enough to play. Try again in a few minutes.")).assertIsDisplayed()
        assertFocused("Try again")
        assertAlert(
            "Glasshouse isn’t starting",
            "It isn’t arriving from this address fast enough to play. Try again in a few minutes.",
        )

        setCase(Unplayable.Stopped(started = true, StopCause.NotArriving, address = "media.example.com"))
        compose.onNode(hasText("Glasshouse stopped")).assertIsDisplayed()
        compose.onNode(hasText("It isn’t arriving from media.example.com fast enough to play. Try again in a few minutes.")).assertIsDisplayed()
        compose.onNode(hasText("Back to Glasshouse")).assertIsDisplayed()
        assertFocused("Try again")
        assertAlert(
            "Glasshouse stopped",
            "It isn’t arriving from media.example.com fast enough to play. Try again in a few minutes.",
        )
    }
}
