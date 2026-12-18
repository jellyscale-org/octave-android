package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TOO_SLOW_REFUSAL = """{"action":"choose-another","reason":"machines-too-slow","service":"jellyscale"}"""
private const val GENERIC_REFUSAL = """{"action":"choose-another","reason":"device-cannot-play","service":"jellyscale"}"""
private const val ACCOUNT_LIMIT_REFUSAL = """{"action":"retry","reason":"account-stream-limit","service":"jellyscale"}"""
private const val ACCOUNT_LIMIT_HEADING = "The Quiet Coast can’t play right now"
private const val FILM_PAGE_FACTS = "1961"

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

    // A generic refusal started from Home's lead returns to Home on Back, without opening the title's page.
    @Test
    fun aGenericRefusalStartedFromHomeReturnsHomeOnBack() {
        jellyscale.play = { answer(422, GENERIC_REFUSAL) }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Back")
        compose.onNode(hasText("The server couldn’t do that")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Play")
        compose.onNode(hasContentDescription("Details")).assertExists()
        compose.onNode(hasText(FILM_PAGE_FACTS)).assertDoesNotExist()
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
