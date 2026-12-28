package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.media3.common.Format
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.player.AudioTrack
import dev.octave.tv.QuietCoastSound.FILE
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The file's sounds as the player lists an MPEG-TS file's: each with its place in the program table, from 0, and
// here in another order than the table's.
private val ENGLISH_HEARD = audio("0", "en", selected = true, fileId = "0").copy(channels = 8)
private val FRENCH_HEARD = audio("1", "fr", fileId = "1").copy(channels = 6)
private val DESCRIBED_HEARD = audio("2", "en", fileId = "2", supported = false)

// Choosing a sound of an MPEG-TS film, whose file states no track ids the server shares.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ServerTsAudioTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val deviceBefore = ServerPlaying.device
    private val soundBefore = ServerPlaying.tvSound

    @Before
    fun open() {
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        ServerPlaying.tvSound = {
            TvSound(passedThrough = setOf("truehd", "dts", "aac"), plays = setOf("truehd", "dts", "aac"))
        }
        // With French as the contract names it, which is the form the player's "fr" is compared with.
        jellyscale.title = TITLE
        jellyscale.sound = { FILE }
        jellyscale.mimeType = "video/mp2t"
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.tvSound = soundBefore
        app.server.close()
    }

    @Test
    fun aSoundIsSwitchedToInTheFileByItsPlaceInTheProgramTable() {
        playTheFilm(listOf(FRENCH_HEARD, DESCRIBED_HEARD, ENGLISH_HEARD))

        pickFrench()

        assertEquals(listOf(FRENCH_HEARD.id), player.audioChoices)
        assertEquals(1, jellyscale.plays.size)
    }

    @Test
    fun aSoundThePlayerSaysNothingOfIsStillMatched() {
        val unstated = FRENCH_HEARD.copy(language = null, channels = null)
        playTheFilm(listOf(ENGLISH_HEARD, unstated, DESCRIBED_HEARD))

        pickFrench()

        assertEquals(listOf(unstated.id), player.audioChoices)
    }

    // The player writes Croatian as "hbs-hrv", where the server writes "hrv".
    @Test
    fun aSoundWhoseLanguageThePlayerWritesAnotherWayIsSwitchedToInTheFile() {
        jellyscale.title = TITLE.replace("\"fra\"", "\"hrv\"")
        val croatian = FRENCH_HEARD.copy(language = Format.Builder().setLanguage("hrv").build().language)
        playTheFilm(listOf(ENGLISH_HEARD, croatian, DESCRIBED_HEARD))

        pickSecondSound(row = "Croatian 5.1, DTS")

        assertEquals(listOf(croatian.id), player.audioChoices)
        assertEquals(1, jellyscale.plays.size)
    }

    @Test
    fun aSoundInAnotherLanguageThanTheServerSaysIsNotSwitchedToInTheFile() {
        playTheFilm(listOf(ENGLISH_HEARD, FRENCH_HEARD.copy(language = "de"), DESCRIBED_HEARD))

        pickFrench()

        assertAsksForFrenchInAStream()
    }

    @Test
    fun aSoundWithOtherChannelsThanTheServerSaysIsNotSwitchedToInTheFile() {
        playTheFilm(listOf(ENGLISH_HEARD, FRENCH_HEARD.copy(channels = 2), DESCRIBED_HEARD))

        pickFrench()

        assertAsksForFrenchInAStream()
    }

    // Its place is certain, but switching to it in the file would leave another sound playing.
    @Test
    fun aSoundThisTvCantPlayInTheFileIsAskedForInAStream() {
        playTheFilm(listOf(ENGLISH_HEARD, FRENCH_HEARD.copy(supported = false), DESCRIBED_HEARD))

        pickFrench()

        assertAsksForFrenchInAStream()
    }

    private fun assertAsksForFrenchInAStream() {
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        assertEquals(FRENCH, jellyscale.plays.last().audioTrackId)
        assertEquals("""["hls"]""", jellyscale.plays.last().delivery)
        assertEquals(emptyList<String>(), players.first().audioChoices)
    }

    private fun playTheFilm(sounds: List<AudioTrack>) {
        Players.make = { _, _ -> FakePlayer(audio = sounds).also { players += it } }
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
    }

    private fun pickFrench() = pickSecondSound(FRENCH_ROW)

    // Down shows the band on Subtitles and audio, Select opens it, Right reaches Audio, and Down the second row.
    private fun pickSecondSound(row: String) {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(row, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
    }
}
