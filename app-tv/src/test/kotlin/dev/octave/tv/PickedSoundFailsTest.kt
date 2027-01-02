package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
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
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
import dev.octave.tv.QuietCoastSound.SOUNDS
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.QuietCoastSound.inStream
import dev.octave.tv.QuietCoastSound.unavailable
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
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

private const val PLACE_MS = 600_000L
private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val CANT_PLAY = "Octave couldn’t tell why. Try again, or choose something else."
private const val TRACK_UNAVAILABLE = """{"action":"choose-another","reason":"track-unavailable","service":"jellyscale"}"""

// Each track converted in a stream of its own, so that every pick is a new playback.
private fun converted(trackId: String) = PlayedSound(
    "hls",
    listOf(ENGLISH, FRENCH, DESCRIBED).joinToString(",", "[", "]") {
        if (it == trackId) inStream(it) else unavailable(it, "not-yet")
    },
    """{"sent":"converted","codec":"ac3","channels":6,"filmCodec":"dts","filmChannels":6}""",
)

// A sound track picked in a converted film plays in a new playback. Where its sound then can't play on this TV, the film
// goes on with the track from before, where it was.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PickedSoundFailsTest {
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
        Players.make = { _, _ -> FakePlayer(audio = SOUNDS.take(1)).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("hls")) }
        ServerPlaying.tvSound = { TvSound(passedThrough = setOf("ac3"), plays = setOf("ac3")) }
        jellyscale.title = TITLE
        jellyscale.sound = { asked -> converted(asked.audioTrackId ?: ENGLISH) }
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
    fun theFilmGoesOnWithTheTrackBeforeAndSaysSo() {
        playTheFilm()
        pickFrench()
        compose.press(KEYCODE_BACK)
        player.position = PLACE_MS

        compose.runOnUiThread { player.failOnSound() }
        waitForPlayer(3)

        val back = jellyscale.plays.last()
        assertEquals(ENGLISH, back.audioTrackId)
        assertEquals(PLACE_MS, back.json.getLong("startMs"))
        assertTrue(player.state.playWhenReady)
        compose.onNode(hasText("Couldn’t play $FRENCH_ROW on this TV.")).assertIsDisplayed()
        compose.onNode(hasText("Playing $ENGLISH_ROW.")).assertIsDisplayed()
        assertFalse(compose.hasWords(CANT_PLAY))

        openAudio()
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName().startsWith("$FRENCH_ROW Couldn’t play on this TV"))
    }

    // The viewer never heard it, so what the profile kept before stays.
    @Test
    fun theSoundKeptBeforeStaysKept() {
        val kept = trackPicksOf(audio = DESCRIBED, off = true)
        jellyscale.trackPicks[FILM_ID] = kept
        playTheFilm()
        pickFrench()
        compose.waitUntil(TIMEOUT) { jellyscale.trackPicks[FILM_ID] == trackPicksOf(audio = FRENCH, off = true) }

        compose.runOnUiThread { player.failOnSound() }

        compose.waitUntil(TIMEOUT) { jellyscale.trackPicks[FILM_ID] == kept }
    }

    @Test
    fun aPausedFilmStaysPaused() {
        playTheFilm()
        compose.press(KEYCODE_MEDIA_PAUSE)
        compose.press(KEYCODE_BACK)
        pickFrench()

        compose.runOnUiThread { player.failOnSound() }
        waitForPlayer(3)

        assertEquals(ENGLISH, jellyscale.plays.last().audioTrackId)
        assertFalse(player.state.playWhenReady)
    }

    @Test
    fun theFilmEndsWhenTheTrackBeforeFailsToo() {
        playTheFilm()
        pickFrench()
        compose.runOnUiThread { player.failOnSound() }
        waitForPlayer(3)

        compose.runOnUiThread { player.failOnSound() }

        compose.waitForFocus("Try again")
        compose.onNode(hasText(CANT_PLAY)).assertIsDisplayed()
        assertEquals(3, jellyscale.plays.size)
    }

    // The server can't send the track from before now: the film can't play, rather than load forever.
    @Test
    fun theFilmEndsWhenTheTrackBeforeIsRefused() {
        playTheFilm()
        pickFrench()
        jellyscale.play = { asked -> if (asked.audioTrackId == ENGLISH) answer(422, TRACK_UNAVAILABLE) else null }

        compose.runOnUiThread { player.failOnSound() }

        compose.waitForFocus("Try again")
        compose.onNode(hasText(CANT_PLAY)).assertIsDisplayed()
        assertEquals(3, jellyscale.plays.size)
    }

    // The pick played well for a while, so what fails now is not the track, as where a sound system drops.
    @Test
    fun aPickThatHasPlayedAWhileIsNotBlamed() {
        playTheFilm()
        pickFrench()
        player.onTrial = false

        compose.runOnUiThread { player.failOnSound() }

        compose.waitForFocus("Try again")
        compose.onNode(hasText(CANT_PLAY)).assertIsDisplayed()
        assertEquals(2, jellyscale.plays.size)
    }

    @Test
    fun aSecondPickGoesBackToTheTrackThatPlayedRatherThanTheFirstPick() {
        playTheFilm()
        pickFrench()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        waitForPlayer(3)
        assertEquals(DESCRIBED, jellyscale.plays.last().audioTrackId)

        compose.runOnUiThread { player.failOnSound() }
        waitForPlayer(4)

        assertEquals(ENGLISH, jellyscale.plays.last().audioTrackId)
    }

    // No pick brought this playback, so the track from before the last pick is no longer the one to go back to.
    @Test
    fun aFilmTheServerStartsAgainForgetsTheTrackBefore() {
        playTheFilm()
        pickFrench()
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        waitForPlayer(3)
        jellyscale.report = null
        assertEquals(FRENCH, jellyscale.plays.last().audioTrackId)

        compose.runOnUiThread { player.failOnSound() }

        compose.waitForFocus("Try again")
        assertEquals(3, jellyscale.plays.size)
    }

    // Another sound wouldn't help a film whose picture can't play.
    @Test
    fun aFailureThatIsNotTheSoundsEndsTheFilm() {
        playTheFilm()
        pickFrench()

        compose.runOnUiThread { player.fail() }

        compose.waitForFocus("Try again")
        assertEquals(2, jellyscale.plays.size)
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        waitForPlayer(1)
    }

    private fun pickFrench() {
        openAudio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        waitForPlayer(2)
        assertEquals(FRENCH, jellyscale.plays.last().audioTrackId)
    }

    private fun waitForPlayer(count: Int) {
        compose.waitUntil(TIMEOUT) { players.size == count && player.media != null }
        compose.waitForIdle()
    }

    private fun openAudio() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(FRENCH_ROW, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    private fun checkedAudio(): List<String> = compose.onAllNodes(isSelected()).fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        .filter { row -> listOf(ENGLISH_ROW, FRENCH_ROW).any(row::startsWith) }
        .map { row -> row.removeSuffix(" Plays in 5.1") }
}
