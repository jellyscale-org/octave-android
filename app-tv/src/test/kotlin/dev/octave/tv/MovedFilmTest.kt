package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_INFO
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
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

private const val FIRST_SOUND = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.0"
private const val SECOND_SOUND = "second-sound"
private const val SUBTITLE = "e2f4a6c8-1b3d-4f59-8a7c-9d0e1f2a3b4c.0"

// What the server says it delivers once it has moved the film to the second version's stream.
private const val MOVED = """{"revision":1,"versionId":"$SECOND_VERSION_ID","selectedAudioTrackId":"$SECOND_SOUND",""" +
    """"how":{"as":"converted","container":{"sent":"converted"},""" +
    """"picture":{"codec":"h264","hdr":"sdr","height":1080,"sent":"re-encoded","shown":"sdr","width":1920},""" +
    """"sound":{"channels":2,"codec":"aac","filmChannels":2,"filmCodec":"ac3","sent":"converted"},""" +
    """"why":["sound-not-played"]}}"""

// A film the server moves to another version's stream while it plays: its reports say the delivery changed.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class MovedFilmTest {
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

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        app.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith("/delivery")) answer(200, MOVED) else jellyscale.dispatch(request)
        }
        jellyscale.titles = { withAStereoSecondVersion(it) }
        jellyscale.delivery = "hls"
        jellyscale.namesAudio = { FIRST_SOUND }
        jellyscale.namesSubtitles = { SUBTITLE }
        jellyscale.sound = {
            PlayedSound(
                "hls",
                """[{"delivery":"in-stream","fileOrder":null,"reason":null,"trackId":"$FIRST_SOUND"}]""",
                """{"channels":8,"codec":"truehd","sent":"as-it-is"}""",
            )
        }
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
    fun aPausedFilmMovedToAnotherVersionStaysPausedAndShowsThatVersionsSound() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        val played = players.size

        jellyscale.report = { MockResponse.Builder().code(204).addHeader("Jellyscale-Delivery-Revision", "1").build() }
        reportIsDue()

        assertEquals(played, players.size)
        assertEquals(1, jellyscale.plays.size)
        assertFalse(player.state.playWhenReady)
        assertTrue(jellyscale.reports.last().path.contains(jellyscale.playbackId(1)))

        compose.press(KEYCODE_INFO)
        compose.onNode(hasText("English stereo, Dolby Digital", substring = true)).assertExists()
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        val checked = compose.onAllNodes(isSelected()).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        // The new version's sound, and the subtitles as they were.
        val subtitles = "English, for deaf and hard of hearing Not available yet"
        assertEquals(listOf(subtitles, "English, Dolby Digital, original"), checked)
    }

    // The new version lists fewer sounds than the menu shows, and the row the viewer is on is one that goes.
    @Test
    fun theOpenSoundMenuKeepsFocusOnARowWhenTheMoveTakesTheFocusedOneAway() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        val before = compose.focusedName()

        jellyscale.report = { MockResponse.Builder().code(204).addHeader("Jellyscale-Delivery-Revision", "1").build() }
        reportIsDue()

        assertEquals("before: $before", "English, Dolby Digital, original", compose.focusedName())
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        reportsSent()
    }

    // The app's clock passes a report's interval while the film stands.
    private fun reportIsDue() {
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        reportsSent()
        compose.waitForIdle()
    }

    private fun reportsSent() {
        val sent = CountDownLatch(1)
        ServerPlaying.reports.execute { sent.countDown() }
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}

// The example film with its second version ready: one stereo sound, and the first version's subtitles.
private fun withAStereoSecondVersion(body: String): String {
    val title = JSONObject(withASecondVersionReady(body))
    if (title.getString("kind") != "film") return body
    val versions = title.getJSONArray("versions")
    val tracks = versions.getJSONObject(0).getJSONArray("tracks")
    val all = List(tracks.length()) { JSONObject(tracks.getJSONObject(it).toString()) }
    val stereo = JSONObject(all.first { it.getString("id") == FIRST_SOUND }.toString())
        .put("id", SECOND_SOUND).put("codec", "ac3").put("channels", 2).put("atmos", false).put("profile", JSONObject.NULL)
    val kept = all.filter { it.getString("kind") == "subtitle" }
    versions.getJSONObject(1).put("tracks", JSONArray(listOf(stereo) + kept))
    return title.toString()
}
