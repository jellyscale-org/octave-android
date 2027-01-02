package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_INFO
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
private const val SURROUND_SOUND = "surround-sound"
private const val STEREO_ROW = "English, Dolby Digital"
private const val SUBTITLE_ROW = "English · Deaf & hard of hearing"
private const val SUBTITLE = "e2f4a6c8-1b3d-4f59-8a7c-9d0e1f2a3b4c.0"

// The picture of each version's only chapter that has one.
private const val FIRST_CHAPTER =
    "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/chapter/Hs2Kd9fLqX1vTb7mNc4pRz8wYj3eGa6uQo0iVh5tMkE"
private const val SECOND_CHAPTER =
    "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/chapter/Second9fLqX1vTb7mNc4pRz8wYj3eGa6uQo0iVh5tMk"

// Past the time the film plays before its chapters' pictures are asked for.
private const val STEADY_MS = 11_000L

// What the server says it delivers once it has moved the film to the second version's stream, sending `soundId`.
internal fun movedTo(soundId: String, subtitleId: String? = null): String {
    val subtitle = subtitleId?.let { ""","selectedSubtitleTrackId":"$it"""" } ?: ""
    return """{"revision":1,"versionId":"$SECOND_VERSION_ID","selectedAudioTrackId":"$soundId"$subtitle,""" +
        """"how":{"as":"converted","container":{"sent":"converted"},""" +
        """"picture":{"codec":"h264","hdr":"sdr","height":1080,"sent":"re-encoded","shown":"sdr","width":1920},""" +
        """"sound":{"channels":2,"codec":"aac","filmChannels":2,"filmCodec":"ac3","sent":"converted"},""" +
        """"why":["sound-not-played"]}}"""
}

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

    // The second version's sounds, and the one the server sends once it has moved the film there.
    private var secondSounds = listOf(SECOND_SOUND)
    private var sentSound = SECOND_SOUND
    private var sentSubtitle: String? = null
    private val deliveryRequests = AtomicInteger(0)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        app.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when {
                    request.url.encodedPath.endsWith("/delivery") -> {
                        deliveryRequests.incrementAndGet()
                        answer(200, movedTo(sentSound, sentSubtitle))
                    }
                    else -> jellyscale.dispatch(request)
                }
        }
        jellyscale.titles = { withASecondVersionOf(it, secondSounds) }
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
        sentSubtitle = "second-$SUBTITLE"
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        val played = players.size
        compose.waitUntil(TIMEOUT) { player.showsText }
        val textFetchesBefore = jellyscale.subtitleTexts.size
        val textBefore = player.subtitleText

        theServerMovesTheFilm()
        // The new version's text comes in an answer of its own, after the delivery's.
        compose.waitUntil(TIMEOUT) { player.showsText && player.subtitleText !== textBefore }

        assertEquals(played, players.size)
        assertEquals(1, jellyscale.plays.size)
        assertTrue(jellyscale.subtitleTexts.size > textFetchesBefore)
        assertFalse(player.state.playWhenReady)
        assertTrue(jellyscale.reports.last().path.contains(jellyscale.playbackId(1)))

        compose.press(KEYCODE_INFO)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasText("English stereo, Dolby Digital", substring = true))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNode(hasText("English stereo, Dolby Digital", substring = true)).assertExists()
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(listOf(SUBTITLE_ROW, STEREO_ROW), checkedRows())
    }

    @Test
    fun movingToADeliveryWithNoSubtitleClearsTheAutomaticSubtitle() {
        sentSubtitle = null
        playTheFilm()
        compose.waitUntil(TIMEOUT) { player.showsText }

        theServerMovesTheFilm()

        compose.waitUntil(TIMEOUT) { !player.showsText }
        assertFalse(player.showsText)
    }

    @Test
    fun theOpenSoundMenuPutsFocusOnTheCheckedRowWhenTheMoveTakesTheFocusedOneAway() {
        secondSounds = listOf(SURROUND_SOUND, SECOND_SOUND)
        openTheSounds()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        val before = compose.focusedName()

        theServerMovesTheFilm()

        assertNotEquals(before, compose.focusedName())
        assertEquals("before: $before", STEREO_ROW, compose.focusedName())
    }

    @Test
    fun withNoSoundCheckedTheFocusGoesToTheFirstRow() {
        secondSounds = listOf(SECOND_SOUND, SURROUND_SOUND)
        sentSound = "a-sound-not-listed"
        openTheSounds()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }

        theServerMovesTheFilm()

        assertEquals(listOf("Off"), checkedRows())
        assertEquals(STEREO_ROW, compose.focusedName())
    }

    @Test
    fun focusStaysOnASoundTheNewListHoldsTooThoughItsRowMoves() {
        secondSounds = listOf(SECOND_SOUND, FIRST_SOUND)
        openTheSounds()
        val before = compose.focusedName()

        theServerMovesTheFilm()

        assertEquals(before, compose.focusedName())
    }

    @Test
    fun focusInSubtitlesStaysWhereItIsWhenTheSoundsChange() {
        playTheFilm()
        openTheSubtitles()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Off", compose.focusedName())

        theServerMovesTheFilm()

        assertEquals("Off", compose.focusedName())
    }

    // A subtitle track's row does not outlast its version, and no row is checked after a move to another one, so the ring
    // goes to the column's first row.
    @Test
    fun focusOnASubtitleTrackGoesToTheFirstRowWhenTheFilmMovesToAnotherVersion() {
        playTheFilm()
        openTheSubtitles()
        assertNotEquals("Off", compose.focusedName())

        theServerMovesTheFilm()

        assertEquals("Off", compose.focusedName())
    }

    // The chapters are the playing version's own, so the pictures downloaded as it plays change with it.
    @Test
    fun theChaptersFollowTheFilmToTheOtherVersion() {
        playTheFilm()
        playUntil { chapterPicturesAsked().isNotEmpty() }
        assertEquals(listOf(FIRST_CHAPTER), chapterPicturesAsked())

        theServerMovesTheFilm()
        playUntil { chapterPicturesAsked().size > 1 }
        assertEquals(listOf(FIRST_CHAPTER, SECOND_CHAPTER), chapterPicturesAsked())
    }

    // The chapters come with the title's answer, and the film plays steadily from then on.
    private fun playUntil(condition: () -> Boolean) = compose.waitUntil(TIMEOUT) {
        compose.mainClock.advanceTimeBy(STEADY_MS)
        condition()
    }

    private fun chapterPicturesAsked() = app.picturesAsked.filter { "/chapter/" in it }

    private fun checkedRows(): List<String> = compose.onAllNodes(isSelected()).fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }

    // The film plays, the panel is open and focus is on the sound in use.
    private fun openTheSounds() {
        playTheFilm()
        openTheSubtitles()
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    // The title's tracks are asked beside Play, so until they come the panel lists the player's own. Only the server's
    // list has a subtitle for the deaf and hard of hearing.
    private fun openTheSubtitles() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(SUBTITLE_ROW)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
    }

    private fun theServerMovesTheFilm() {
        val reportsBefore = jellyscale.reports.size
        val deliveriesBefore = deliveryRequests.get()
        jellyscale.report = { MockResponse.Builder().code(204).addHeader("Jellyscale-Delivery-Revision", "1").build() }
        reportIsDue()
        compose.waitUntil(TIMEOUT) {
            jellyscale.reports.size > reportsBefore && deliveryRequests.get() > deliveriesBefore
        }
        reportsSent()
        compose.waitForIdle()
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

// The example film with its second version ready, with the sounds named and the first version's subtitles. As a
// server's do, those subtitles have ids of their own.
private fun withASecondVersionOf(body: String, soundIds: List<String>): String {
    val title = JSONObject(withASecondVersionReady(body))
    if (title.getString("kind") != "film") return body
    val versions = title.getJSONArray("versions")
    val tracks = versions.getJSONObject(0).getJSONArray("tracks")
    val all = List(tracks.length()) { JSONObject(tracks.getJSONObject(it).toString()) }
    val first = all.first { it.getString("id") == FIRST_SOUND }
    val subtitles = all.filter { it.getString("kind") == "subtitle" }.map { it.put("id", "second-${it.getString("id")}") }
    val second = versions.getJSONObject(1)
    second.put("tracks", JSONArray(soundIds.map { secondVersionSound(first, it) } + subtitles))
    val chapters = JSONArray(second.getJSONArray("chapters").toString())
    chapters.getJSONObject(0).put("picture", SECOND_CHAPTER)
    second.put("chapters", chapters)
    return title.toString()
}

// The first version's main sound, or a stereo or surround one of the same language, each a row of its own.
private fun secondVersionSound(first: JSONObject, id: String): JSONObject {
    val sound = JSONObject(first.toString()).put("id", id)
    if (id == FIRST_SOUND) return sound
    val (codec, channels) = if (id == SURROUND_SOUND) "eac3" to 6 else "ac3" to 2
    return sound.put("codec", codec).put("channels", channels).put("atmos", false).put("profile", JSONObject.NULL)
}
