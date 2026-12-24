package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.playback.PictureLimit
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.settings.KeptSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

private const val NOT_MET = """{"action":"choose-another","reason":"data-cap-not-met","service":"jellyscale"}"""
private const val HEADING = "The Quiet Coast can’t play within your limit"
private const val WITHOUT = "Play without the limit"
private const val BACK_TO_FILM = "Back to The Quiet Coast"

private fun asItIs(width: Int, height: Int) =
    """{"delivery":"file","id":"original","picture":{"codec":"h264","hdr":"sdr","sent":"as-it-is",""" +
        """"shown":"sdr","width":$width,"height":$height}}"""

private fun version(id: String, rendition: String) =
    """{"id":"$id","playableHere":{"playable":true,"renditions":[$rendition]}}"""

// A film played under the picture limit this TV keeps.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PictureLimitTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        ServerPlaying.clock = Clock { 1_000_000 }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        runBlocking { KeptSettings.of(app).choosePictureLimit(PictureLimit.UpTo720) }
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

    @Test
    fun aFilmTheLimitCannotHoldPlaysWithoutItOnlyWhereTheViewerAsks() {
        playability(version(FIRST_VERSION_ID, asItIs(3840, 2160)))
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(WITHOUT)
        compose.onNode(hasText(HEADING)).assertIsDisplayed()
        compose.onNode(hasText("Couldn’t convert it to 720p for this TV. Without the limit, it plays in 4K."))
            .assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(BACK_TO_FILM, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        waitForThePicture()

        assertFalse(jellyscale.plays.single().json.has("maxBitrate"))
        assertEquals(PictureLimit.UpTo720, runBlocking { KeptSettings.of(app).choices.first() }.pictureLimit)
    }

    @Test
    fun backToTheTitleFromTheRefusalReturnsToItsPage() {
        playability(version(FIRST_VERSION_ID, asItIs(3840, 2160)))
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(WITHOUT)

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForPagePlay()
    }

    @Test
    fun theVersionPickedByHandIsNotSwappedForASmallerOne() {
        jellyscale.titles = ::withASecondVersionReady
        playability(
            version(FIRST_VERSION_ID, asItIs(3840, 2160)),
            version(SECOND_VERSION_ID, asItIs(1280, 720)),
        )
        openTheFilm()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(WITHOUT)
        compose.onNode(hasText("That picture is larger than your limit.")).assertIsDisplayed()
        assertEquals(0, jellyscale.plays.size)
    }

    @Test
    fun aFilmWithinTheLimitIsPlayedUnderIt() {
        jellyscale.titles = ::withASecondVersionReady
        playability(
            version(FIRST_VERSION_ID, asItIs(3840, 2160)),
            version(SECOND_VERSION_ID, asItIs(1280, 720)),
        )
        jellyscale.pictureSize = 1280 to 720
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        waitForThePicture()

        val play = jellyscale.plays.single().json
        assertEquals(PictureLimit.UpTo720.maxBitrate, play.getLong("maxBitrate"))
        assertEquals(SECOND_VERSION_ID, play.getString("versionId"))
    }

    @Test
    fun theTitlePageSaysTheLimitAheadOfPlaysLineAndHomeDoesNot() {
        assertFalse(compose.focusedName().contains("Up to"))

        openTheFilm()

        val play = compose.focusedName()
        assertTrue(play, play.startsWith("Play, Up to 720p, "))
        // Too long for one line, it breaks between its parts.
        compose.onNode(hasText("Up to 720p · ", substring = true)).assertIsDisplayed()
    }

    private fun playability(vararg versions: String) {
        jellyscale.playability = { answer(200, """{"versions":[${versions.joinToString(",")}]}""") }
    }

    private fun openTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
    }

    private fun waitForThePicture() = compose.waitUntil(TIMEOUT) { players.lastOrNull()?.media != null }
}
