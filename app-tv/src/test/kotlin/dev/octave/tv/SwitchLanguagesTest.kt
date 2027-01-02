package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.tv.accounts.LEO
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SELECTED_PROFILE = "/api/v1/profiles/selected"
private const val ENGLISH_AUDIO = """"preferredAudioLanguage":"eng""""
private const val JAPANESE = """{"audioMode":"preferred","preferredAudioLanguage":"jpn","subtitleMode":"off"}"""
private const val JAPANESE_WORDS = "Japanese audio, no subtitles"

// The languages of two profiles on one TV, as the viewer goes from one to the other: the server keeps each save, and
// answers each read, for whichever profile the TV is on by then.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SwitchLanguagesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val madeBefore = Players.make
    private val deviceBefore = ServerPlaying.device
    private val held = CountDownLatch(1)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        jellyscale.profiles.has("credential-1", MAYA to "Maya", SAM to "Sam")
        jellyscale.profiles.has("credential-2", LEO to "Leo")
        jellyscale.languages[SAM] = JAPANESE
        app.signInToServer()
    }

    @After
    fun restore() {
        held.countDown()
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    @Test
    fun theLanguagesShownAndTheNextPlayAreTheNewProfiles() {
        compose.openAndChooseTheFirstProfile()
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_BACK)
        choose("Sam", KEYCODE_DPAD_RIGHT)
        waitForHomeAs(SAM)

        compose.openLanguages(JAPANESE_WORDS)
        compose.onNode(hasText("Sam") and isHeading()).assertIsDisplayed()
        repeat(2) { compose.press(KEYCODE_BACK) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            jellyscale.plays.isNotEmpty()
        }
        assertEquals("jpn", jellyscale.plays.single().audioLanguage)
    }

    // Two choices made faster than the server answers go out one after the other: both do before the switch.
    @Test
    fun choicesStillBeingSavedAreKeptForTheProfileTheyWereMadeFor() {
        compose.openAndChooseTheFirstProfile()
        jellyscale.keepLanguagesAnswer = { waitThen(null) }
        chooseEnglishAudioAndSubtitles()

        choose("Sam", KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(MAYA, jellyscale.profiles.actingAs(jellyscale.languagesSent.first()))
        held.countDown()
        waitForHomeAs(SAM)

        val order = jellyscale.requests.toList()
        val lastSave = order.indexOfLast { it.method == "PUT" && it.path == LANGUAGES }
        assertEquals(2, jellyscale.languagesSent.size)
        assertTrue(lastSave < order.indexOfLast { it.path == SELECTED_PROFILE })
        assertMayasChoicesAreKept()
        assertEquals(JAPANESE, jellyscale.languages[SAM])
    }

    // Another account's profile opens without waiting for the first one's server, which still gets both choices.
    @Test
    fun choicesStillBeingSavedAreKeptThoughAnotherAccountOpens() {
        compose.openAndChooseTheFirstProfile()
        val first = checkNotNull(app.signIns.active.value)
        app.signInToServer()
        app.signIns.choose(first)
        jellyscale.keepLanguagesAnswer = { waitThen(null) }
        chooseEnglishAudioAndSubtitles()

        choose("Leo", KEYCODE_DPAD_DOWN)
        waitForHomeAs(LEO)
        held.countDown()

        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            jellyscale.languagesSent.size == 2
        }
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            jellyscale.languages[MAYA].orEmpty().contains("when-needed")
        }
        assertMayasChoicesAreKept()
        assertNull(jellyscale.languages[LEO])
    }

    // Maya's languages, asked for before the switch and answered after it, never show as Sam's.
    @Test
    fun languagesOnTheirWayForTheLastProfileNeverShow() {
        jellyscale.languagesAnswer = { asked ->
            if (jellyscale.profiles.actingAs(asked) == MAYA) waitThen(answer(200, NO_LANGUAGES_SET)) else null
        }
        compose.openAndChooseTheFirstProfile()
        compose.openLanguages("Loading…")
        compose.press(KEYCODE_BACK)
        choose("Sam", KEYCODE_DPAD_RIGHT)
        waitForHomeAs(SAM)
        compose.openLanguages(JAPANESE_WORDS)

        held.countDown()
        repeat(10) {
            compose.mainClock.advanceTimeBy(200)
            compose.waitForIdle()
            assertEquals("Languages, $JAPANESE_WORDS", compose.focusedName())
        }
    }

    private fun assertMayasChoicesAreKept() {
        val kept = jellyscale.languages.getValue(MAYA)
        assertTrue(kept, ENGLISH_AUDIO in kept && "when-needed" in kept)
    }

    // The first is on its way to the server as the second is made; then the menu, beside Settings.
    private fun chooseEnglishAudioAndSubtitles() {
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        chooseBelow()
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            jellyscale.languagesSent.isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_DOWN)
        chooseBelow()
        assertEquals("Subtitles: When the audio isn’t in English", compose.focusedName())
        repeat(2) { compose.press(KEYCODE_BACK) }
    }

    // Opens the focused row's menu and chooses the row below the one in use.
    private fun chooseBelow() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // From the menu: Who's watching?, then this profile's disc, one press away from Maya's once its account's have come.
    private fun choose(profile: String, towards: Int) {
        repeat(RAIL_BUTTONS.size) { if (compose.focusedName() != "Maya") compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForWhosWatching()
        val disc = hasContentDescription(profile, substring = true)
        compose.waitUntil(TIMEOUT) { compose.onAllNodes(disc).fetchSemanticsNodes().isNotEmpty() }
        compose.press(towards)
        compose.waitForFocus(profile)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // A save goes on, and the switch behind it, as answers come back on Android's main queue, which only waiting for
    // idle runs here.
    private fun waitForHomeAs(profile: String) {
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            jellyscale.continueWatchingAsks.lastOrNull()?.let(jellyscale.profiles::actingAs) == profile
        }
        compose.waitForFocus("Play")
    }

    private fun waitThen(answer: MockResponse?): MockResponse? {
        held.await(TIMEOUT, TimeUnit.MILLISECONDS)
        return answer
    }
}
