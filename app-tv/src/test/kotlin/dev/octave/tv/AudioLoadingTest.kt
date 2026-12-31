package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSound.DESCRIBED
import dev.octave.tv.QuietCoastSound.ENGLISH
import dev.octave.tv.QuietCoastSound.ENGLISH_ROW
import dev.octave.tv.QuietCoastSound.FILE
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LOADING = "Loading"
private const val UNAVAILABLE = "Not available right now"
private const val DESCRIBED_ROW = "English, audio description, AAC"
private const val TRACK_UNAVAILABLE = """{"action":"choose-another","reason":"track-unavailable","service":"jellyscale"}"""

private val ENGLISH_CONVERTED = PlayedSound(
    "hls",
    "[${inStream(ENGLISH)},${unavailable(FRENCH, "not-yet")},${unavailable(DESCRIBED, "not-yet")}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"truehd","filmChannels":8}""",
)

private val DESCRIBED_CONVERTED = PlayedSound(
    "hls",
    "[${unavailable(ENGLISH, "not-yet")},${unavailable(FRENCH, "not-yet")},${inStream(DESCRIBED)}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"aac","filmChannels":2}""",
)

private val FRENCH_CONVERTED = PlayedSound(
    "hls",
    "[${unavailable(ENGLISH, "not-yet")},${inStream(FRENCH)},${unavailable(DESCRIBED, "not-yet")}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"dts","filmChannels":6}""",
)

// A picked audio track waiting for a new Play reads "Loading" on its row after about half a second, clears on success
// or refusal, never flashes for a quick answer, and keeps its line room until the panel closes.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class AudioLoadingTest {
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

    @Test
    fun aSlowPickShowsLoadingAfterHalfASecondAndClearsWhenItPlays() {
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        playTheFilm()
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        val answerPlay = CountDownLatch(1)
        jellyscale.playWaitsFor = answerPlay

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        assertFalse(compose.hasWords(LOADING))
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())

        compose.mainClock.advanceTimeBy(150)
        compose.waitForIdle()
        assertEquals("$DESCRIBED_ROW $LOADING", compose.focusedName())
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertTrue(politeLoading().isNotEmpty())
        val heightWhileLoading = compose.focusedBounds().height

        answerPlay.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertFalse(compose.hasWords(LOADING))
        assertEquals(listOf(DESCRIBED_ROW), checkedAudio())
        assertEquals(heightWhileLoading, compose.focusedBounds().height, 0.5f)
    }

    @Test
    fun aQuickPickNeverShowsLoading() {
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        playTheFilm()
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        assertFalse(compose.hasWords(LOADING))
        assertEquals(listOf(DESCRIBED_ROW), checkedAudio())
    }

    @Test
    fun aRefusedPickClearsLoadingAndShowsUnavailable() {
        jellyscale.play = { asked -> if (asked.audioTrackId == DESCRIBED) answer(422, TRACK_UNAVAILABLE) else null }
        playTheFilm()
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        val answerPlay = CountDownLatch(1)
        jellyscale.playWaitsFor = answerPlay

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        assertEquals("$DESCRIBED_ROW $LOADING", compose.focusedName())

        answerPlay.countDown()
        compose.waitUntil(TIMEOUT) { compose.focusedName() == "$DESCRIBED_ROW $UNAVAILABLE" }
        assertFalse(compose.hasWords(LOADING))
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
    }

    @Test
    fun pickingAnotherTrackMovesLoadingToIt() {
        jellyscale.sound = { asked ->
            when (asked.audioTrackId) {
                DESCRIBED -> DESCRIBED_CONVERTED
                FRENCH -> FRENCH_CONVERTED
                else -> ENGLISH_CONVERTED
            }
        }
        playTheFilm()
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        val firstWait = CountDownLatch(1)
        jellyscale.playWaitsFor = firstWait

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        assertEquals("$DESCRIBED_ROW $LOADING", compose.focusedName())

        val secondWait = CountDownLatch(1)
        jellyscale.playWaitsFor = secondWait
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        assertFalse(compose.hasWords(LOADING))

        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        assertEquals("$FRENCH_ROW $LOADING", compose.focusedName())

        firstWait.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 }
        compose.waitForIdle()
        assertEquals("$FRENCH_ROW $LOADING", compose.focusedName())

        secondWait.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 }
        compose.waitForIdle()
        assertFalse(compose.hasWords(LOADING))
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
    }

    @Test
    fun withThePanelClosedNothingShowsOverTheFilm() {
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        playTheFilm()
        openAudio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        val answerPlay = CountDownLatch(1)
        jellyscale.playWaitsFor = answerPlay

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()

        assertFalse(compose.hasWords(LOADING))
        answerPlay.countDown()
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        sent()
    }

    private fun openAudio() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(FRENCH_ROW, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    private fun checkedAudio() = compose.onAllNodes(isSelected()).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.ContentDescription].joinToString(" ") }
        .filter { it == ENGLISH_ROW || it == FRENCH_ROW || it == DESCRIBED_ROW }

    private fun politeLoading() = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite) and hasText(LOADING),
        useUnmergedTree = true,
    ).fetchSemanticsNodes()

    private fun sent() {
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
