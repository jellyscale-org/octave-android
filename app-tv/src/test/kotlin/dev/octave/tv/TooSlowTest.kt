package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.ui.theme.BUTTON_LIFT
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TOO_SLOW = """{"action":"choose-another","reason":"machines-too-slow","service":"jellyscale"}"""
private const val FILM = "The Quiet Coast"
private const val FILM_HEADING = "The Quiet Coast can’t play"
private const val BACK_TO_FILM = "Back to The Quiet Coast"
private const val BACK_TO_SHOW = "Back to The Harbour"
private const val CHOOSE = "Choose another version"

private fun anotherVersionBody(address: String) =
    "$address can’t convert it fast enough to play on this TV. Another version may play."

private fun noOtherVersionBody(address: String) =
    "$address can’t convert it fast enough to play on this TV. Whoever runs your server can add a faster machine, or a second one."

// A server that says its machines can't convert the film fast enough: Can't play names the server and the title, never
// the device, and offers the title's other version where this play hasn't tried one.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class TooSlowTest {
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

    // A film with another version offers it, focused; choosing it opens Version on the version not tried, and a second
    // refusal says who can help with only the way back. Back to the title then starts a play that offers a version
    // again.
    @Test
    fun aFilmWithAnotherVersionOffersItThenSaysWhoCanHelpOnceNoneIsLeft() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.play = { answer(422, TOO_SLOW) }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(CHOOSE)
        compose.onNode(hasText(FILM_HEADING)).assertIsDisplayed()
        compose.onNode(hasText(anotherVersionBody(app.origin))).assertIsDisplayed()
        compose.onNode(hasText(BACK_TO_FILM)).assertIsDisplayed()
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        assertFalse(compose.hasWords("Try again"))
        compose.onNode(hasText("right now", substring = true)).assertDoesNotExist()
        assertAlert(FILM_HEADING, anotherVersionBody(app.origin))

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(BACK_TO_FILM, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(CHOOSE, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("1080p, 1080p · SDR")
        compose.onNode(hasText("Version")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(BACK_TO_FILM)
        compose.onNode(hasText(noOtherVersionBody(app.origin))).assertIsDisplayed()
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        assertFalse(compose.hasWords(CHOOSE))
        assertFalse(compose.hasWords("Try again"))
        val plays = jellyscale.plays
        assertEquals(2, plays.size)
        assertFalse(plays[0].json.has("versionId"))
        assertEquals(SECOND_VERSION_ID, plays[1].json.getString("versionId"))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(CHOOSE)
        assertEquals(3, jellyscale.plays.size)
    }

    // A film started from Home's lead with another version opens its title's page with Version open at the version
    // not tried, there being no page underneath yet.
    @Test
    fun aFilmStartedFromHomeOpensItsPageAtTheVersionNotTried() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.play = { answer(422, TOO_SLOW) }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(CHOOSE)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("1080p, 1080p · SDR")
        compose.onNode(hasText("Version")).assertIsDisplayed()
        assertFalse(jellyscale.plays.single().json.has("versionId"))
    }

    // A film with no other version, started from Home's lead, says who can help with Back to the title alone, focused,
    // and Back opens the title's page.
    @Test
    fun aFilmWithNoOtherVersionSaysWhoCanHelpWithOnlyTheWayBack() {
        jellyscale.play = { answer(422, TOO_SLOW) }
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(BACK_TO_FILM)
        compose.onNode(hasText(FILM_HEADING)).assertIsDisplayed()
        compose.onNode(hasText(noOtherVersionBody(app.origin))).assertIsDisplayed()
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        assertFalse(compose.hasWords(CHOOSE))
        assertFalse(compose.hasWords("Try again"))
        assertAlert(FILM_HEADING, noOtherVersionBody(app.origin))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.onNode(hasText("1961")).assertIsDisplayed()
    }

    // An episode whose title page offers no version choice takes the no-other-version form, with its show and place
    // above the heading and Back to its show alone.
    @Test
    fun anEpisodeWithNoVersionChoiceSaysItCantPlayWithBackToItsShow() {
        jellyscale.play = { answer(422, TOO_SLOW) }
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(BACK_TO_SHOW)
        compose.onNode(hasText("The Harbour · Season 1, episode 1")).assertIsDisplayed()
        compose.onNode(hasText("Episode 1 can’t play")).assertIsDisplayed()
        compose.onNode(hasText(noOtherVersionBody(app.origin))).assertIsDisplayed()
        assertFalse(compose.hasWords(CHOOSE))
        assertFalse(compose.hasWords("Try again"))
        assertAlert("Episode 1 can’t play", noOtherVersionBody(app.origin))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        assertTrue(compose.focusedName().startsWith("Resume episode 1"))
    }

    private fun openTheFilm() {
        compose.waitForFocus("Play")
        compose.openTheLead()
        compose.waitForPagePlay()
    }

    private fun assertAlert(heading: String, body: String) {
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive)
                .and(hasAnyDescendant(hasText(heading)))
                .and(hasAnyDescendant(hasText(body))),
        ).assertExists()
    }
}
