package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSound.ENGLISH
import dev.octave.tv.QuietCoastSound.ENGLISH_ROW
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
import dev.octave.tv.QuietCoastSound.SOUNDS
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.MockResponse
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

private const val ENDS_SOON = "Jellyscale-Ends-Soon"
private const val ENDS_SOON_HEADER = "conversion-stopped"
private const val ENDS_SOON_TITLE = "This may stop soon"
private const val COULD_NOT_PLAY = "Couldn’t play on this TV"
private const val DESCRIBED_ROW = "English, audio description, AAC"
private const val DESCRIBED = "sound.2"
private val COULD_NOT_PLAY_FRENCH = "Couldn’t play $FRENCH_ROW on this TV."
private val PLAYING_ENGLISH = "Playing $ENGLISH_ROW."

private val ALL_IN_FILE = PlayedSound("file", "[${inFile(ENGLISH, 0)},${inFile(FRENCH, 1)},${inFile(DESCRIBED, 2)}]")

private fun inFile(id: String, order: Int) = """{"delivery":"in-file","fileOrder":$order,"reason":null,"trackId":"$id"}"""

// A sound switched to in the file that can't play on this TV: the film plays on with the track before it, and a short
// notice over the picture says so, without taking focus or pausing anything, unless Subtitles and audio is open, where
// the track's own row says so.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class AudioFallbackNoticeTest {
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
        Players.make = { _, _ -> FakePlayer(audio = SOUNDS.map { it.copy(supported = true) }).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        ServerPlaying.tvSound = {
            TvSound(passedThrough = setOf("truehd", "dts", "aac"), plays = setOf("truehd", "dts", "aac"))
        }
        jellyscale.takesAudioPick = true
        jellyscale.title = TITLE
        jellyscale.sound = { ALL_IN_FILE }
        jellyscale.namesAudio = { ENGLISH }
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

    // Two lines in one polite live region, so they are spoken once, in order; the film plays on and the keys do what
    // they did.
    @Test
    fun aFailedSwitchSaysWhatPlaysInsteadWithoutTakingTheKeys() {
        playTheFilm()
        switchAndClosePanel()
        val focusBefore = compose.focusedNameOrNull()

        failSound()

        compose.onNode(hasText(COULD_NOT_PLAY_FRENCH)).assertIsDisplayed()
        compose.onNode(hasText(PLAYING_ENGLISH)).assertIsDisplayed()
        assertPolite(COULD_NOT_PLAY_FRENCH, PLAYING_ENGLISH)
        assertTrue(player.state.playWhenReady)
        assertEquals(focusBefore, compose.focusedNameOrNull())

        compose.press(KEYCODE_DPAD_RIGHT)
        assertTrue(compose.focusedNameOrNull() != focusBefore)
    }

    // With Subtitles and audio open, the failed row's note says it and no notice shows, not later either; opening it
    // takes the notice away for good.
    @Test
    fun noNoticeWhileSubtitlesAndAudioIsOpenOrAfter() {
        playTheFilm()
        openAudio()
        pickNextRow()

        failSound()

        assertFalse(noticeShown())
        assertEquals("$FRENCH_ROW $COULD_NOT_PLAY", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertFalse(noticeShown())

        switchAndClosePanel()
        failSound()
        assertTrue(noticeShown())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { !noticeShown() }
        compose.press(KEYCODE_BACK)
        assertFalse(noticeShown())
    }

    // The viewer picks a second track before the first has failed: the player says the first failed before its tracks
    // say which plays, so for a moment the failed one still shows as playing. The notice waits for the tracks, and names
    // the track that failed and the one that plays.
    @Test
    fun aPickMadeOverAnotherNamesTheFailedTrackAndTheOneStillPlaying() {
        playTheFilm()
        openAudio()
        pickNextRow()
        pickNextRow()
        compose.press(KEYCODE_BACK)
        val frenchStillPlays = player.state.audioTracks.map { it.copy(selected = it.id == "1") }

        compose.runOnUiThread {
            player.publish(player.state.copy(trackSwitchFailed = true, failedAudioId = "1", audioTracks = frenchStillPlays))
        }
        compose.waitForIdle()
        assertFalse(compose.hasWords(COULD_NOT_PLAY_FRENCH))
        assertFalse(compose.hasWords("Playing $FRENCH_ROW."))

        compose.runOnUiThread {
            player.publish(player.state.copy(audioTracks = player.state.audioTracks.map { it.copy(selected = it.id == "0") }))
        }
        compose.waitForIdle()
        compose.onNode(hasText(COULD_NOT_PLAY_FRENCH)).assertIsDisplayed()
        compose.onNode(hasText(PLAYING_ENGLISH)).assertIsDisplayed()
    }

    // A sound that fell back to another still on trial can fail too, and goes back further. The second notice replaces
    // the first, and has its own six seconds.
    @Test
    fun aSecondFallbackWhileTheFirstShowsReplacesItAndHasItsOwnSixSeconds() {
        playTheFilm()
        openAudio()
        pickNextRow()
        pickNextRow()
        compose.press(KEYCODE_BACK)
        compose.runOnUiThread { player.soundFailed(backTo = "1") }
        compose.waitForIdle()
        assertTrue(compose.hasWords("Playing $FRENCH_ROW."))
        compose.mainClock.advanceTimeBy(4_000)

        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()
        compose.onNode(hasText(COULD_NOT_PLAY_FRENCH)).assertIsDisplayed()
        compose.onNode(hasText(PLAYING_ENGLISH)).assertIsDisplayed()
        assertFalse(compose.hasWords("Playing $FRENCH_ROW."))
        assertPolite(COULD_NOT_PLAY_FRENCH, PLAYING_ENGLISH)

        compose.mainClock.advanceTimeBy(4_000)
        compose.waitForIdle()
        assertTrue(noticeShown())
        compose.mainClock.advanceTimeBy(2_200)
        compose.waitForIdle()
        assertFalse(noticeShown())
    }

    // A switch that went back for a reason that isn't its sound names no failed track, and one that worked says nothing.
    @Test
    fun aSwitchThatNamesNoFailedTrackOrWorksShowsNothing() {
        playTheFilm()
        switchAndClosePanel()
        compose.waitForIdle()
        assertFalse(noticeShown())

        compose.runOnUiThread { player.switchUndone(backTo = "0") }
        compose.waitForIdle()
        assertFalse(noticeShown())
    }

    // Picked and failed before the title's tracks came to name it: the notice comes with them. The sound isn't tried again,
    // and the next playback asks for the one that plays.
    @Test
    fun aSoundThatFailedBeforeTheTitlesTracksCameIsNotTriedAgain() {
        val tracksCome = CountDownLatch(1)
        compose.openTheLead()
        compose.waitForPagePlay()
        jellyscale.titleAnswer = {
            tracksCome.await(TIMEOUT, TimeUnit.MILLISECONDS)
            null
        }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        pickNextRow()
        compose.press(KEYCODE_BACK)
        assertEquals(listOf("1"), player.audioChoices)
        failSound()

        tracksCome.countDown()
        compose.waitUntil(TIMEOUT) { noticeShown() }
        compose.onNode(hasText(COULD_NOT_PLAY_FRENCH)).assertIsDisplayed()
        assertEquals(listOf("1"), player.audioChoices)

        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        assertEquals(ENGLISH, jellyscale.plays.last().audioTrackId)
        assertFalse("1" in player.audioChoices)
    }

    // The warning that the film may stop soon outranks it: with that up, the notice doesn't show, and when the warning
    // arrives while it shows, the warning replaces it, and the notice doesn't return when the warning clears.
    @Test
    fun theEndsSoonWarningTakesTheCornerAndTheNoticeDoesNotComeBack() {
        playTheFilm()
        switchAndClosePanel()
        failSound()
        assertTrue(noticeShown())

        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)
        compose.onNode(hasText(ENDS_SOON_TITLE)).assertIsDisplayed()
        assertFalse(noticeShown())

        answerWith(null)
        moveOn(10_000)
        assertFalse(compose.hasWords(ENDS_SOON_TITLE))
        assertFalse(noticeShown())

        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords("Subtitles and audio") }
        compose.press(KEYCODE_BACK)
        compose.onNode(hasText(ENDS_SOON_TITLE)).assertIsDisplayed()
        compose.waitForIdle()
        assertFalse(noticeShown())
    }

    // A film that then can't play shows its message alone, and the notice doesn't return when it plays again.
    @Test
    fun aFilmThatStopsPlayingDoesNotBringItBack() {
        playTheFilm()
        switchAndClosePanel()
        failSound()
        assertTrue(noticeShown())

        compose.runOnUiThread { player.fail() }
        compose.waitForFocus("Try again")
        assertFalse(noticeShown())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()

        assertFalse(noticeShown())
        assertEquals(0, politeRegions().size)
    }

    // Leaving the film and playing it again starts without the notice.
    @Test
    fun aNewFilmStartsWithoutIt() {
        playTheFilm()
        switchAndClosePanel()
        failSound()
        assertTrue(noticeShown())

        repeat(2) { compose.press(KEYCODE_BACK) }
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()

        assertFalse(noticeShown())
    }

    // The viewer picks the French track, and closes Subtitles and audio before the player says it can't play it.
    private fun switchAndClosePanel() {
        openAudio()
        pickNextRow()
        compose.press(KEYCODE_BACK)
    }

    // Down moves to the next row of the open Audio column, Select picks it.
    private fun pickNextRow() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // The player says the sound it switched to couldn't play, and goes back to the English one.
    private fun failSound() {
        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()
        sent()
    }

    private fun noticeShown() = compose.hasWords(PLAYING_ENGLISH)

    private fun answerWith(value: String?) {
        jellyscale.report = {
            val response = MockResponse.Builder().code(204)
            if (value != null) response.addHeader(ENDS_SOON, value)
            response.build()
        }
    }

    private fun politeRegions() = compose
        .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        .fetchSemanticsNodes()

    // One polite live region holds both lines as a single node, so they are spoken once.
    private fun assertPolite(vararg lines: String) {
        val polite = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        polite.assertCountEquals(1)
        val spoken = polite[0].fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(lines.toList(), spoken)
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        sent()
    }

    // Down shows the band on Subtitles and audio, Select opens it on Subtitles, Right reaches Audio.
    private fun openAudio() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(FRENCH_ROW, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    private fun moveOn(ms: Long) {
        player.position += ms
        now.addAndGet(ms)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        sent()
        compose.waitForIdle()
    }

    private fun sent() {
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
