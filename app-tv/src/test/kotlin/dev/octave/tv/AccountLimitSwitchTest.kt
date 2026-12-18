package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.player.SubtitleChoice
import dev.octave.tv.QuietCoastSound.DESCRIBED
import dev.octave.tv.QuietCoastSound.ENGLISH
import dev.octave.tv.QuietCoastSound.FILE
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
import dev.octave.tv.QuietCoastSound.SOUNDS
import dev.octave.tv.QuietCoastSound.inStream
import dev.octave.tv.QuietCoastSound.unavailable
import dev.octave.tv.QuietCoastSubtitles.ENGLISH as ENGLISH_SUBTITLES
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The audio description converted to Dolby Digital Plus 5.1 in a stream, as the TV can't play it from the file.
private val DESCRIBED_CONVERTED = PlayedSound(
    "hls",
    "[${unavailable(ENGLISH, "not-yet")},${unavailable(FRENCH, "not-yet")},${inStream(DESCRIBED)}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"aac","filmChannels":2}""",
)

// The server for an account that may hold one live playback: a Play while one is live is refused, and starts and ends
// nothing.
private fun PlaybackJellyscale.holdsOneLivePlayback() {
    val started = AtomicInteger()
    play = {
        val live = started.get() - ends.size
        if (live >= 1) {
            refusal(409, "account-stream-limit")
        } else {
            started.incrementAndGet()
            null
        }
    }
}

// Choosing audio or subtitles while the account is at its limit of one playback: the playback being replaced counts,
// so the pick plays in a new one that takes its place, and nothing is refused.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class AccountLimitSwitchTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val viewer = SubtitleViewer(compose, players, now)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val soundBefore = ServerPlaying.tvSound

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = SOUNDS).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.holdsOneLivePlayback()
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
    fun aSubtitleTrackPlaysInTheNewPlaybackAndTheFilmGoesOn() {
        jellyscale.takesSubtitlePick = true
        jellyscale.title = QuietCoastSubtitles.TITLE
        jellyscale.delivery = "hls"
        viewer.playTheFilm()
        player.position = 600_000
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        // Refused once while the first playback lived, then asked again after it ended.
        assertEquals(listOf(null, ENGLISH_SUBTITLES, ENGLISH_SUBTITLES), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)
        assertEquals(600_000L, player.media?.startPositionMs)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals("English", compose.focusedName())
        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun anAudioTrackPlaysInTheNewPlaybackAndTheFilmGoesOn() {
        jellyscale.takesAudioPick = true
        jellyscale.title = QuietCoastSound.TITLE
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        ServerPlaying.tvSound = { TvSound(passedThrough = setOf("truehd", "dts", "aac"), plays = setOf("truehd", "dts", "aac")) }
        viewer.playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(FRENCH_ROW, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        assertEquals(listOf(null, DESCRIBED, DESCRIBED), jellyscale.plays.map { it.audioTrackId })
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)
        assertEquals("English, audio description, AAC", compose.focusedName())
        assertFalse(compose.focusedName().contains("Not available"))
    }
}
