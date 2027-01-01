package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TOO_SLOW_REFUSAL = """{"action":"choose-another","reason":"machines-too-slow","service":"jellyscale"}"""
private const val ACCOUNT_LIMIT_REFUSAL = """{"action":"retry","reason":"account-stream-limit","service":"jellyscale"}"""
private const val ACCOUNT_LIMIT_HEADING = "The Quiet Coast can’t play right now"
private const val FILM_PAGE_FACTS = "1961"
private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"

// Back from Can't play: the too-slow and account-limit Back to the title buttons open the title's page; other
// refusals and remote Back return to where the play came from.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PlayerCantPlayBackTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true) }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // A generic refusal (title-not-found) started from Home's lead returns to Home on Back, without opening the page.
    @Test
    fun aKeptRefusalStartedFromHomeReturnsHomeOnBack() {
        jellyscale.play = { answer(404, """{"action":"reload","reason":"title-not-found","service":"jellyscale"}""") }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Back")
        compose.onNode(hasText("This film isn’t available any more")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Play")
        compose.onNode(hasContentDescription("Details")).assertExists()
        compose.onNode(hasText(FILM_PAGE_FACTS)).assertDoesNotExist()
    }

    // Back to the title on version-not-found re-reads the title's page so its versions are current.
    @Test
    fun versionNotFoundReloadsTheTitlePageOnBack() {
        val requestsBefore = jellyscale.requests.count { it.path == "/api/v1/titles/$FILM_ID" }
        jellyscale.play = { answer(404, """{"action":"reload","reason":"version-not-found","service":"jellyscale"}""") }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.openTheLead()
        compose.waitForPagePlay()
        val afterOpen = jellyscale.requests.count { it.path == "/api/v1/titles/$FILM_ID" }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Back to The Quiet Coast")
        compose.onNode(hasText("The Quiet Coast can’t play")).assertIsDisplayed()
        compose.onNode(hasText("The version asked for is no longer there. It may have been replaced.")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) {
            jellyscale.requests.count { it.path == "/api/v1/titles/$FILM_ID" } > afterOpen
        }
        assertTrue(afterOpen > requestsBefore)
    }

    // rendition-unavailable offers Choose another version when another version is untried, then Back only when none is left.
    @Test
    fun renditionUnavailableOffersAnotherVersionThenOnlyBack() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.play = { answer(422, """{"action":"choose-another","reason":"rendition-unavailable","service":"jellyscale"}""") }
        compose.waitForFocus("Play")
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Choose another version")
        compose.onNode(hasText("The Quiet Coast can’t play")).assertIsDisplayed()
        compose.onNode(hasText("The picture asked for can’t be made for this TV. Another version may play.")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("1080p, 1080p · SDR")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Back to The Quiet Coast")
        compose.onNode(hasText("The picture asked for can’t be made for this TV.")).assertIsDisplayed()
        compose.onNode(hasText("Choose another version")).assertDoesNotExist()
    }

    // Try again on the account-limit screen asks again from the same place, and asks only once.
    @Test
    fun tryAgainAfterAnAccountLimitRefusalAsksAgainFromTheSamePlace() {
        jellyscale.play = { answer(409, ACCOUNT_LIMIT_REFUSAL) }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Try again")
        compose.onNode(hasText(ACCOUNT_LIMIT_HEADING)).assertIsDisplayed()
        compose.onNode(
            hasText(
                "Your account is already playing on as many screens as ${app.origin} allows. " +
                    "Paused ones count too, until they’re stopped or left for a while.",
            ),
        ).assertIsDisplayed()
        compose.onNode(hasText("Back to The Quiet Coast")).assertIsDisplayed()

        jellyscale.play = null
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
    }

    // The Back to the title button on the account-limit screen opens the title's page, even started from Home.
    @Test
    fun backToTheTitleAfterAnAccountLimitRefusalOpensTheTitlePage() {
        jellyscale.play = { answer(409, ACCOUNT_LIMIT_REFUSAL) }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Back to The Quiet Coast")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForPagePlay()
        compose.onNode(hasText(FILM_PAGE_FACTS)).assertIsDisplayed()
    }

    // Remote Back on an account-limit screen closes the player to where it came from; it does not open the page.
    @Test
    fun remoteBackFromAnAccountLimitRefusalReturnsHome() {
        jellyscale.play = { answer(409, ACCOUNT_LIMIT_REFUSAL) }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Try again")
        compose.press(KEYCODE_BACK)

        compose.waitForFocus("Play")
        compose.onNode(hasContentDescription("Details")).assertExists()
        compose.onNode(hasText(FILM_PAGE_FACTS)).assertDoesNotExist()
    }

    // Remote Back on a too-slow screen closes the player to where it came from; it does not open the title's page.
    @Test
    fun remoteBackFromATooSlowRefusalReturnsHome() {
        jellyscale.play = { answer(422, TOO_SLOW_REFUSAL) }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Back to The Quiet Coast")

        compose.press(KEYCODE_BACK)

        compose.waitForFocus("Play")
        compose.onNode(hasContentDescription("Details")).assertExists()
        compose.onNode(hasText(FILM_PAGE_FACTS)).assertDoesNotExist()
    }
}
