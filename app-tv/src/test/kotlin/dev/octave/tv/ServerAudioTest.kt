package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSound.ATMOS_TITLE
import dev.octave.tv.QuietCoastSound.DESCRIBED
import dev.octave.tv.QuietCoastSound.ENGLISH
import dev.octave.tv.QuietCoastSound.ENGLISH_ROW
import dev.octave.tv.QuietCoastSound.FILE
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
import dev.octave.tv.QuietCoastSound.LEFT_ONE_OUT
import dev.octave.tv.QuietCoastSound.SOUNDS
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.QuietCoastSound.inStream
import dev.octave.tv.QuietCoastSound.unavailable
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

private const val UNAVAILABLE = "Not available right now"
private const val COULD_NOT_PLAY = "Couldn’t play on this TV"
private const val DESCRIBED_ROW = "English, audio description, AAC"

// All three sound tracks in the file, each played by the player itself.
private val ALL_IN_FILE = PlayedSound(
    "file",
    "[${inFile(ENGLISH, 0)},${inFile(FRENCH, 1)},${inFile(DESCRIBED, 2)}]",
)

private fun inFile(id: String, order: Int) = """{"delivery":"in-file","fileOrder":$order,"reason":null,"trackId":"$id"}"""

private const val TRACK_UNAVAILABLE = """{"action":"choose-another","reason":"track-unavailable","service":"jellyscale"}"""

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

    // Media3 lists the tracks by the renderer that plays them: a track the bundled decoder plays, as the TrueHD does
    // where the TV takes none as it is, comes after the ones the device plays, and one nothing plays comes last. The
    // file's own order still holds the match: English is checked and French is switched to.
    @Test
    fun aTrackTheBundledDecoderPlaysDoesNotBreakTheMatchToTheFile() {
        val byRenderer = listOf(SOUNDS[1], SOUNDS[2], SOUNDS[0])
        Players.make = { _, _ -> FakePlayer(audio = byRenderer).also { players += it } }
        playTheFilm()
        openAudio()
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(listOf("1"), player.audioChoices)
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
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
        // Select pauses, with the band on the timeline; Down reaches Pause, and Right reaches Subtitles and audio.
        compose.press(KEYCODE_DPAD_CENTER)
        assertFalse(player.state.playWhenReady)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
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

    // The server names the track its unpicked Play chose, but the player left a track out and can't be matched to the
    // file: which one plays isn't known, so no row is checked, each can be chosen and the film plays on as it was.
    @Test
    fun aTrackTheAnswerNamesIsNotCheckedWhereThePlayerCantBeMatched() {
        jellyscale.namesAudio = { ENGLISH }
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT).also { players += it } }
        playTheFilm()
        openAudio()

        assertNull(jellyscale.plays.single().audioTrackId)
        assertEquals(emptyList<String>(), checkedAudio())
        assertEquals(ENGLISH_ROW, compose.focusedName())
        assertFalse(focusedIsDisabled())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(FRENCH_ROW, compose.focusedName())
        assertFalse(focusedIsDisabled())
        sent()
        assertEquals(1, jellyscale.plays.size)
        assertFalse(player.released)
    }

    // The Play answer names a track other than the one the player's own selection matches: the answer wins.
    @Test
    fun theTrackTheAnswerNamesWinsOverThePlayersSelection() {
        jellyscale.namesAudio = { FRENCH }
        playTheFilm()
        openAudio()

        assertEquals(listOf(FRENCH_ROW), checkedAudio())
        assertEquals(FRENCH_ROW, compose.focusedName())
    }

    // Where the player's tracks can't be matched, a row still says what this TV does with its sound.
    @Test
    fun aTrackKeepsItsOutcomeNoteWhereThePlayerCantBeMatched() {
        jellyscale.title = ATMOS_TITLE
        jellyscale.namesAudio = { ENGLISH }
        ServerPlaying.tvSound = { TvSound(passedThrough = setOf("dts", "aac"), plays = setOf("truehd", "dts", "aac")) }
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT).also { players += it } }
        playTheFilm()
        openAudio()

        val english = compose.focusedName()
        assertTrue(english, english.startsWith("English 7.1") && english.endsWith("Plays without Atmos"))
        assertEquals(emptyList<String>(), checkedAudio())
        assertFalse(focusedIsDisabled())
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

    // The title's tracks come after the player has opened: the track the answer named is switched to as they arrive,
    // and the viewer's switch after it stays.
    @Test
    fun aSwitchInTheFileStaysWhereTheTitlesTracksComeAfterThePlayerOpens() {
        val tracksCome = CountDownLatch(1)
        jellyscale.namesAudio = { ENGLISH }
        playTheFilm {
            jellyscale.titleAnswer = {
                tracksCome.await(TIMEOUT, TimeUnit.MILLISECONDS)
                null
            }
        }
        assertTrue(player.audioChoices.isEmpty())
        tracksCome.countDown()
        openAudio()
        assertEquals(listOf("0"), player.audioChoices)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(listOf("0", "1"), player.audioChoices)
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
        assertEquals(1, jellyscale.plays.size)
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

    // The TV keeps the film's rate while the picked track's playback takes over, so it doesn't go dark again and drop its
    // sound. Leaving the film gives the TV's own rate back.
    @Test
    fun aPickInANewPlaybackKeepsTheTvAtTheFilmsRateUntilTheFilmIsLeft() {
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        playTheFilm()
        compose.playerAsksForMode(FILM_MODE)
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertEquals(FILM_MODE, compose.modeAskedFor())

        // Back closes the panel, hides the band and leaves.
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.waitForPagePlay()
        assertEquals(TV_CHOOSES, compose.modeAskedFor())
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

    // The French sound, switched to in the file, couldn't play on this TV: the English one plays on, checked, and the
    // French row says so and can still be chosen. Try again after a later failure asks for English, never French, and
    // the French row still says so.
    @Test
    fun aSwitchInTheFileThatCantPlayGoesBackAndTryAgainNeverAsksForIt() {
        jellyscale.namesAudio = { ENGLISH }
        playTheFilm()
        openAudio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()
        sent()

        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertEquals("$FRENCH_ROW $COULD_NOT_PLAY", compose.focusedName())
        assertFalse(focusedIsDisabled())

        compose.runOnUiThread { player.fail() }
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 && players.size == 2 }
        compose.waitForIdle()

        assertEquals(ENGLISH, jellyscale.plays.last().audioTrackId)
        // The new playback doesn't change that this TV couldn't play it.
        openAudio()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("$FRENCH_ROW $COULD_NOT_PLAY", compose.focusedName())
    }

    // The player went back from French for a failure of something other than its sound: English, which plays, is
    // checked and asked for again, and French isn't said to have failed.
    @Test
    fun aSwitchUndoneForAnotherFailureGoesBackWithoutANote() {
        jellyscale.namesAudio = { ENGLISH }
        playTheFilm()
        openAudio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.runOnUiThread { player.switchUndone(backTo = "0") }
        compose.waitForIdle()
        sent()

        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertEquals(FRENCH_ROW, compose.focusedName())

        compose.runOnUiThread { player.fail() }
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 && players.size == 2 }

        assertEquals(ENGLISH, jellyscale.plays.last().audioTrackId)
    }

    // After Try again, the new player switches to the French pick in the file, and it couldn't play: English, which
    // plays, is checked, and the next Try again asks for it.
    @Test
    fun aPickANewPlayerCantPlayGoesBackToTheTrackThatPlays() {
        playTheFilm()
        openAudio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        sent()
        compose.runOnUiThread { player.fail() }
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 && players.size == 2 }
        compose.waitForIdle()
        assertEquals(FRENCH, jellyscale.plays.last().audioTrackId)
        assertEquals(listOf("1"), player.audioChoices)

        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()
        sent()
        openAudio()
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())

        compose.runOnUiThread { player.fail() }
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 }

        assertEquals(ENGLISH, jellyscale.plays.last().audioTrackId)
    }

    // French and then the audio description, both in the file, couldn't play: each row says so.
    @Test
    fun eachTrackThatCouldntPlaySaysSo() {
        Players.make = { _, _ -> FakePlayer(audio = SOUNDS.map { it.copy(supported = true) }).also { players += it } }
        jellyscale.sound = { ALL_IN_FILE }
        playTheFilm()
        openAudio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()

        assertEquals("$DESCRIBED_ROW $COULD_NOT_PLAY", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("$FRENCH_ROW $COULD_NOT_PLAY", compose.focusedName())
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
    }

    // Choosing the track that couldn't play tries it again: its note goes while it plays, and comes back if it fails
    // again.
    @Test
    fun aTrackThatCouldntPlayIsTriedAgainWhenChosenAgain() {
        playTheFilm()
        openAudio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(listOf("1", "1"), player.audioChoices)
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
        assertEquals(FRENCH_ROW, compose.focusedName())

        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()

        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertEquals("$FRENCH_ROW $COULD_NOT_PLAY", compose.focusedName())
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

    private fun focusedIsDisabled(): Boolean =
        SemanticsProperties.Disabled in compose.onNode(isFocused()).fetchSemanticsNode().config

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
