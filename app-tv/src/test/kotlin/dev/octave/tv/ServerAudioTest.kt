package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val ENGLISH = "sound.0"
private const val FRENCH = "sound.1"
private const val DESCRIBED = "sound.2"

private const val ENGLISH_ROW = "English 7.1, Dolby TrueHD, original"
private const val FRENCH_ROW = "French 5.1, DTS"
private const val UNAVAILABLE = "Not available right now"
private const val AUDIO_NOT_LOADED = "Couldn’t load the audio tracks."
private const val TRY_AGAIN_AUDIO = "Try again: load the audio tracks"
private const val NEITHER_LOADED = "Couldn’t load subtitles and audio."
private const val TRY_AGAIN_BOTH = "Try again: load subtitles and audio"

private const val TRACK_UNAVAILABLE = """{"action":"choose-another","reason":"track-unavailable","service":"jellyscale"}"""

// The Quiet Coast with three sound tracks: English 7.1 TrueHD (the default), French 5.1 DTS and English audio
// description in AAC stereo.
private val TITLE = """{"id":"$FILM_ID","kind":"film","label":null,"name":"The Quiet Coast","poster":null,"ready":true,""" +
    """"versions":[{"chapters":null,"id":"7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69","lengthMs":5712000,""" +
    """"picture":{"codec":"hevc","hdr":"sdr","height":1080,"width":1920},"state":"ready","tracks":[""" +
    listOf(sound(ENGLISH, "eng", 8, "truehd", default = true), sound(FRENCH, "fre", 6, "dts"), described()).joinToString(",") +
    """]}],"widePicture":null,"year":1961}"""

private fun sound(id: String, language: String, channels: Int, codec: String, default: Boolean = false) =
    """{"audioDescription":false,"beside":false,"channels":$channels,"codec":"$codec","commentary":false,""" +
        """"default":$default,"forced":false,"hearingImpaired":false,"id":"$id","image":false,"kind":"audio",""" +
        """"language":"$language","text":false,"title":null}"""

private fun described() = sound(DESCRIBED, "eng", 2, "aac").replace(""""audioDescription":false""", """"audioDescription":true""")

private fun inFile(id: String, order: Int) = """{"delivery":"in-file","fileOrder":$order,"reason":null,"trackId":"$id"}"""

private fun inStream(id: String) = """{"delivery":"in-stream","fileOrder":null,"reason":null,"trackId":"$id"}"""

private fun unavailable(id: String, reason: String, fileOrder: Int? = null) =
    """{"delivery":"unavailable","fileOrder":$fileOrder,"reason":"$reason","trackId":"$id"}"""

// The file as the TV takes it: the default track and French in the file, which the player plays itself; the audio
// description in a sound the TV can't play.
private val FILE =
    PlayedSound("file", "[${inFile(ENGLISH, 0)},${inFile(FRENCH, 1)},${unavailable(DESCRIBED, "player-cannot-play", 2)}]")

// The file's three sound tracks as the Player library lists them, each with its number in the file; it can't play the
// audio description.
private val SOUNDS = listOf(
    audio("0", "en", selected = true, fileId = "1"),
    audio("1", "fr", fileId = "2"),
    audio("2", "en", fileId = "3", supported = false),
)

// The player left the French track out, as Media3 does one it can't read, and plays the audio description.
private val LEFT_ONE_OUT = listOf(audio("0", "en", fileId = "1"), audio("1", "en", selected = true, fileId = "3"))

// The default track converted to Dolby Digital Plus 5.1 in a stream, the server's own choice.
private val ENGLISH_CONVERTED = PlayedSound(
    "hls",
    "[${inStream(ENGLISH)},${unavailable(FRENCH, "not-yet")},${unavailable(DESCRIBED, "not-yet")}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"truehd","filmChannels":8}""",
)

// The audio description converted to Dolby Digital Plus 5.1 in a stream.
private val DESCRIBED_CONVERTED = PlayedSound(
    "hls",
    "[${unavailable(ENGLISH, "not-yet")},${unavailable(FRENCH, "not-yet")},${inStream(DESCRIBED)}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"aac","filmChannels":2}""",
)

// Choosing the sound for one play, from the player's Subtitles and audio, on a server whose Play takes an exact track.
// The Player library stands behind its interface, with the English and French sounds of the file.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ServerAudioTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val soundBefore = ServerPlaying.tvSound

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = SOUNDS).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        // Every format goes to this TV's output as it is, so no track carries a note before it is chosen.
        ServerPlaying.tvSound = {
            TvSound(passedThrough = setOf("truehd", "dts", "aac"), plays = setOf("truehd", "dts", "aac"))
        }
        jellyscale.takesAudioPick = true
        jellyscale.title = TITLE
        jellyscale.sound = { FILE }
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.tvSound = soundBefore
        app.server.close()
    }

    // With hls the stream's one track is the one playing, and what plays after the conversion is said under it.
    @Test
    fun theStreamsTrackIsCheckedWithWhatPlaysAfterTheConversion() {
        jellyscale.sound = { ENGLISH_CONVERTED }
        playTheFilm()
        openAudio()

        val english = "$ENGLISH_ROW Plays in 5.1"
        assertEquals(listOf(english), checkedAudio())
        assertEquals(english, compose.focusedName())
        // No pick until the viewer makes one: the server chose.
        assertNull(jellyscale.plays.single().audioTrackId)
    }

    // With a file the player's own track is the one playing. The French one is in the file: the player switches to
    // it at once, with no new Play and the panel still open.
    @Test
    fun aTrackInTheFileIsCheckedFromThePlayerAndSwitchedToThere() {
        playTheFilm()
        openAudio()
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertEquals(ENGLISH_ROW, compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(listOf("1"), player.audioChoices)
        assertEquals(FRENCH_ROW, compose.focusedName())
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
        sent()
        assertEquals(1, jellyscale.plays.size)
    }

    // The pick that plays holds for this visit, whatever pick the server refused since: when the server ends the
    // playback, the next Play asks for it, and the new player switches to it in the file.
    @Test
    fun aPlaybackTheServerEndedPlaysAgainWithThePickThatPlays() {
        jellyscale.play = { asked -> if (asked.audioTrackId == DESCRIBED) answer(422, TRACK_UNAVAILABLE) else null }
        playTheFilm()
        openAudio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        sent()
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }

        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        assertEquals(FRENCH, jellyscale.plays.last().audioTrackId)
        assertEquals(listOf("1"), player.audioChoices)
    }

    // Picked while paused, the new playback waits paused, and the panel stays open on the row picked.
    @Test
    fun aPickWhilePausedKeepsThePanelOpenOnItsRow() {
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        playTheFilm()
        // Select pauses, with the band on Play; Right twice reaches Subtitles and audio.
        compose.press(KEYCODE_DPAD_CENTER)
        assertFalse(player.state.playWhenReady)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        openAudio()

        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        assertEquals(DESCRIBED, jellyscale.plays.last().audioTrackId)
        assertFalse(player.state.playWhenReady)
        // Converted with no channel or Atmos loss, the row carries no note.
        assertEquals("English, audio description, AAC", compose.focusedName())
    }

    // The player left a sound track of the file out, as Media3 does one it can't read, and plays the last one: which
    // of the server's tracks that is isn't known for sure, so none is checked, and a track in the file isn't switched
    // to by a guess. Its row says it isn't available and can't be chosen, and the film plays on as it was.
    @Test
    fun aTrackThePlayerLeftOutLeavesNothingCheckedAndItsRowsSaySo() {
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT).also { players += it } }
        playTheFilm()
        openAudio()
        assertTrue(checkedAudio().isEmpty())

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("$FRENCH_ROW $UNAVAILABLE", compose.focusedName())
        assertTrue(focusedIsDisabled())
        compose.press(KEYCODE_DPAD_CENTER)
        sent()
        assertTrue(player.audioChoices.isEmpty())
        assertEquals(1, jellyscale.plays.size)
        assertFalse(player.released)
    }

    // A server that names the track its unpicked Play chose: that row is checked, even where the player left a track
    // out and plays one Octave can't match; a track in the file the player can't be matched to still says so.
    @Test
    fun theTrackThePlayAnswerNamesIsChecked() {
        jellyscale.namesAudio = { ENGLISH }
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT).also { players += it } }
        playTheFilm()
        openAudio()

        assertNull(jellyscale.plays.single().audioTrackId)
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertEquals(ENGLISH_ROW, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("$FRENCH_ROW $UNAVAILABLE", compose.focusedName())
    }

    // The Play answer names the track the server chose, which the player switches to in the file; once the viewer
    // switches to another there, the check follows the player, not the answer.
    @Test
    fun switchingInTheFileMovesTheCheckFromTheTrackTheAnswerNamed() {
        jellyscale.namesAudio = { ENGLISH }
        playTheFilm()
        openAudio()
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("1", player.audioChoices.last())
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("0", player.audioChoices.last())
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertEquals(1, jellyscale.plays.size)
    }

    // The title's tracks didn't load: the Audio column says so with Try again, never the player's own tracks, and the
    // film plays on. Try again that fails keeps focus on it; one that loads shows the rows with focus on the track
    // playing.
    @Test
    fun audioTracksThatDidntLoadOfferTryAgain() {
        playTheFilm(beforePlay = { jellyscale.titleAnswer = { answer(500, "") } })
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { shows(AUDIO_NOT_LOADED) }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(TRY_AGAIN_AUDIO, compose.focusedName())
        // No row under it: the player's own tracks aren't listed.
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(TRY_AGAIN_AUDIO, compose.focusedName())

        val asked = titleRequests()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { titleRequests() > asked }
        compose.waitForIdle()
        assertEquals(TRY_AGAIN_AUDIO, compose.focusedName())
        assertTrue(shows(AUDIO_NOT_LOADED))

        jellyscale.titleAnswer = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == ENGLISH_ROW }
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertFalse(shows(AUDIO_NOT_LOADED))
        assertEquals(1, players.size)
        assertFalse(player.released)
        assertTrue(player.state.playWhenReady)
        assertEquals(1, jellyscale.plays.size)
    }

    // Subtitles and audio both didn't load from the same answer: one message for both, with one Try again, which takes
    // focus as the panel opens; Back closes the panel on the bar's Subtitles and audio.
    @Test
    fun subtitlesAndAudioThatDidntLoadShareOneMessage() {
        jellyscale.takesSubtitlePick = true
        playTheFilm(beforePlay = { jellyscale.titleAnswer = { answer(500, "") } })
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { shows(NEITHER_LOADED) }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == TRY_AGAIN_BOTH }
        assertFalse(shows(AUDIO_NOT_LOADED))

        compose.press(KEYCODE_BACK)
        assertEquals("Subtitles and audio", compose.focusedName())
        assertTrue(player.state.playWhenReady)
    }

    // The server ended the playback and the film plays again: until the new playback comes, no track is known to play,
    // so none is checked; the rows stay, and focus with them.
    @Test
    fun theCheckClearsWhileTheServerPlaysTheFilmAgain() {
        playTheFilm()
        openAudio()
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        val answerPlay = CountDownLatch(1)
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        jellyscale.playWaitsFor = answerPlay

        player.position += 10_000
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.waitUntil(TIMEOUT) { checkedAudio().isEmpty() }
        assertEquals(ENGLISH_ROW, compose.focusedName())

        jellyscale.report = null
        answerPlay.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertEquals(ENGLISH_ROW, compose.focusedName())
    }

    // A track the TV can't play plays in a new playback the server converts, from where the film is. The panel stays
    // open on it, now checked; converted with no loss, it carries no note.
    @Test
    fun aPickTheTvCantPlayPlaysConvertedInANewPlayback() {
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        playTheFilm()
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        val pick = jellyscale.plays.last()
        assertEquals(DESCRIBED, pick.audioTrackId)
        assertEquals(SERVER_PLACE_MS, pick.json.getLong("startMs"))
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)
        assertEquals(app.origin + jellyscale.linkPath(2, "hls"), player.media?.link)
        val described = "English, audio description, AAC"
        assertEquals(described, compose.focusedName())
        assertEquals(listOf(described), checkedAudio())
    }

    // The server can't send the pick now: the film plays on as it was, and the picked row says so.
    @Test
    fun aRefusedPickKeepsTheTrackThatPlaysAndSaysSo() {
        jellyscale.play = { asked -> asked.audioTrackId?.let { answer(422, TRACK_UNAVAILABLE) } }
        playTheFilm()
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        sent()
        compose.waitForIdle()

        assertEquals("English, audio description, AAC $UNAVAILABLE", compose.focusedName())
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertEquals(1, players.size)
        assertFalse(player.released)
        assertTrue(jellyscale.ends.isEmpty())
    }

    // A pick is for this play only: the next Play asks for none, and its player keeps its own track.
    @Test
    fun theNextPlayAsksForNoPick() {
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        playTheFilm()
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertEquals(DESCRIBED, jellyscale.plays.last().audioTrackId)

        // Back closes the panel, hides the band and leaves.
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 && players.size == 3 }
        compose.waitForIdle()

        assertNull(jellyscale.plays.last().audioTrackId)
        assertTrue(player.audioChoices.isEmpty())
    }

    // `beforePlay` sets up the server once the title's page has loaded.
    private fun playTheFilm(beforePlay: () -> Unit = {}) {
        compose.openTheLead()
        compose.waitForPagePlay()
        beforePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        sent()
    }

    // Down shows the band on Subtitles and audio, Select opens it on Subtitles, Right reaches Audio. The title's
    // tracks are asked beside Play, so the column waits for them.
    private fun openAudio() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(FRENCH_ROW, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    private fun shows(words: String): Boolean =
        compose.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun focusedIsDisabled(): Boolean =
        SemanticsProperties.Disabled in compose.onNode(isFocused()).fetchSemanticsNode().config

    private fun titleRequests(): Int = jellyscale.requests.count { it.path == "/api/v1/titles/$FILM_ID" }

    // The rows of Audio checked as playing, by what a screen reader says of them.
    private fun checkedAudio(): List<String> = compose.onAllNodes(isSelected()).fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        .filter { it.startsWith("English") || it.startsWith("French") }

    private fun moveOn(ms: Long) {
        player.position += ms
        now.addAndGet(ms)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        sent()
    }

    // Everything handed to the reporting thread has been sent.
    private fun sent() {
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
