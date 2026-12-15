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
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.player.SubtitleChoice
import dev.octave.player.SubtitleTrack
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
private const val ENGLISH = "sub.en"
private const val ENGLISH_DEAF = "sub.en-sdh"
private const val ENGLISH_FORCED = "sub.en-forced"
private const val FRENCH = "sub.fr"
private const val JAPANESE_PICTURES = "sub.ja"
private const val SPANISH_BESIDE = "sub.es"
private const val ENGLISH_SOUND = "sound.0"
private const val FRENCH_SOUND = "sound.1"

private const val UNAVAILABLE = "This track isn’t available right now."
private const val CANNOT_SHOW = "This TV can’t show these subtitles."
private const val NOT_YET = "These subtitles aren’t available yet."
private const val NOT_LOADED = "Couldn’t load these subtitles."

private val NOTES = listOf(UNAVAILABLE, CANNOT_SHOW, NOT_YET, NOT_LOADED)

// The rows of Subtitles, in order, as a screen reader names them, on a converted stream.
private val ROWS = listOf(
    "Off",
    "English",
    "English, for deaf and hard of hearing",
    "English (signs and foreign words only)",
    "French",
    "Japanese $CANNOT_SHOW",
    "Spanish $NOT_YET",
)

// The Quiet Coast with two sound tracks, English and French, and six subtitle tracks: English text, for the deaf and hard of hearing and
// forced; French text; Japanese pictures; and Spanish text in a file beside the film.
private val TITLE = """{"id":"$FILM_ID","kind":"film","label":null,"name":"The Quiet Coast","poster":null,"ready":true,""" +
    """"versions":[{"chapters":null,"id":"7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69","lengthMs":5712000,""" +
    """"picture":{"codec":"hevc","hdr":"sdr","height":1080,"width":1920},"state":"ready","tracks":[""" +
    listOf(
        track(ENGLISH_SOUND, "eng", "aac", kind = "audio"),
        track(FRENCH_SOUND, "fre", "aac", kind = "audio"),
        track(ENGLISH, "eng"),
        track(ENGLISH_DEAF, "eng", hearingImpaired = true),
        track(ENGLISH_FORCED, "eng", forced = true),
        track(FRENCH, "fre"),
        track(JAPANESE_PICTURES, "jpn", "hdmv_pgs_subtitle", text = false),
        track(SPANISH_BESIDE, "spa", beside = true),
    ).joinToString(",") +
    """]}],"widePicture":null,"year":1961}"""

private fun track(
    id: String,
    language: String,
    codec: String = "subrip",
    kind: String = "subtitle",
    text: Boolean = kind == "subtitle",
    forced: Boolean = false,
    hearingImpaired: Boolean = false,
    beside: Boolean = false,
) = """{"audioDescription":false,"beside":$beside,"channels":null,"codec":"$codec","commentary":false,""" +
    """"default":false,"forced":$forced,"hearingImpaired":$hearingImpaired,"id":"$id","image":${!text && kind == "subtitle"},""" +
    """"kind":"$kind","language":"$language","text":$text,"title":null}"""

private fun inFile(id: String, order: Int) = """{"delivery":"in-file","fileOrder":$order,"reason":null,"trackId":"$id"}"""

// The film as the TV takes it, with every subtitle in the file but the one beside it.
private val IN_THE_FILE = listOf(ENGLISH, ENGLISH_DEAF, ENGLISH_FORCED, FRENCH, JAPANESE_PICTURES)
    .mapIndexed { order, id -> inFile(id, order) }
    .plus("""{"delivery":"unavailable","fileOrder":null,"reason":"not-yet","trackId":"$SPANISH_BESIDE"}""")
    .joinToString(",", prefix = "[", postfix = "]")

// The file's subtitles as the Player library lists them, each with its number in the file after the sound's.
private val FILE_SUBTITLES: List<SubtitleTrack> =
    listOf("en", "en", "en", "fr", "ja").mapIndexed { order, language -> subtitleTrack("s$order", language, fileId = "${order + 2}") }

private fun inStream(id: String) = """{"delivery":"in-stream","fileOrder":null,"reason":null,"trackId":"$id"}"""

private fun notYet(id: String) = """{"delivery":"unavailable","fileOrder":null,"reason":"not-yet","trackId":"$id"}"""

// The stream with the sound the Play asked for in it, English when it asked for none.
private fun streamWithSound(asked: Sent): PlayedSound {
    val french = asked.audioTrackId == FRENCH_SOUND
    val english = if (french) notYet(ENGLISH_SOUND) else inStream(ENGLISH_SOUND)
    val other = if (french) inStream(FRENCH_SOUND) else notYet(FRENCH_SOUND)
    return PlayedSound("hls", "[$english,$other]")
}

private fun refusal(status: Int, reason: String, action: String = "retry") =
    answer(status, """{"action":"$action","reason":"$reason","service":"jellyscale"}""")

// Choosing subtitles for one play, from the player's Subtitles and audio, on a server whose Play takes an exact
// subtitle track. The Player library stands behind its interface; the server converts the film to a stream unless a
// test says otherwise.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ServerSubtitlesTest {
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
    private var fileSubtitles = emptyList<SubtitleTrack>()

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = emptyList(), subtitles = fileSubtitles).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.takesSubtitlePick = true
        jellyscale.title = TITLE
        jellyscale.delivery = "hls"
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

    // Off, then every track by its language and purpose. On a stream, pictures can't show and a file beside the film
    // isn't sent yet: both stay listed and focusable, are read as disabled, and Select on them asks for nothing.
    @Test
    fun everyTrackIsListedAndOnesThatCantBeChosenSayWhy() {
        playTheFilm()
        openSubtitles()

        assertEquals("Off", compose.focusedName())
        assertEquals(listOf("Off"), checked())
        ROWS.drop(1).forEach { row ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertEquals(row, compose.focusedName())
        }
        listOf(ROWS[5], ROWS[6]).forEach { row ->
            val node = compose.onAllNodes(hasContentDescription(row)).fetchSemanticsNodes().single()
            assertTrue(row, node.config.contains(SemanticsProperties.Disabled))
        }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        sent()
        assertEquals(1, jellyscale.plays.size)
    }

    // A track asks for a new Play from where the film is; its WebVTT loads with no credential, and the new player
    // starts with it at the same place. The panel stays open on the track, now checked.
    @Test
    fun aTrackPlaysInANewPlaybackWithItsTextFromTheSamePlace() {
        playTheFilm()
        player.position = 600_000
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        val pick = jellyscale.plays.last()
        assertEquals(ENGLISH, pick.subtitleTrackId)
        assertEquals(600_000L, pick.json.getLong("startMs"))
        val text = jellyscale.subtitleTexts.single()
        assertEquals(jellyscale.folderPath(2) + "subtitles/selected.vtt", text.path)
        assertNull(text.authorization)
        assertEquals(ONE_CUE, player.media?.subtitleText?.text)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals(600_000L, player.media?.startPositionMs)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)
        assertEquals("English", compose.focusedName())
        assertEquals(listOf("English"), checked())
    }

    // While the new playback's text loads, the film plays on in the playback before it, its subtitle still showing,
    // and that playback keeps reporting. The new one takes over at the place the film has reached.
    @Test
    fun theSubtitleShowingStaysUntilTheNewTextIsReady() {
        playTheFilm()
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held

        chooseRow(4)
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.size == 2 }
        moveOn(10_000)
        assertEquals(2, players.size)
        assertFalse(player.released)
        assertEquals(listOf("English"), checked())
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}/reports", jellyscale.reports.last().path)
        assertEquals(1, jellyscale.ends.size)

        held.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 }
        compose.waitForIdle()
        assertEquals(SERVER_PLACE_MS + 10_000, player.media?.startPositionMs)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}", jellyscale.ends.last().path)
        assertEquals(listOf("French"), checked())
    }

    // Off asks for no Play and keeps the playback; when the server later ends it, the next Play asks for no subtitles.
    @Test
    fun offKeepsThePlaybackAndNoLaterPlayAsksForSubtitles() {
        playTheFilm()
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        chooseRow(0)
        sent()
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())
        assertEquals(2, jellyscale.plays.size)
        assertEquals(2, players.size)
        assertEquals(listOf("Off"), checked())

        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 }
        assertNull(jellyscale.plays.last().subtitleTrackId)
    }

    // Whatever the reason the server refuses the pick, the film plays on with subtitles off, the check on Off and the
    // row saying so. Choosing the row again asks again.
    @Test
    fun everyRefusalKeepsTheFilmPlayingWithOffChecked() {
        val refusals = listOf(
            refusal(422, "track-unavailable", "choose-another"),
            refusal(429, "too-busy"),
            refusal(503, "unavailable"),
            refusal(500, "failed"),
            refusal(500, "some-reason-from-later", "some-action-from-later"),
        )
        playTheFilm()
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        refusals.forEachIndexed { index, refused ->
            jellyscale.play = { asked -> refused.takeIf { asked.subtitleTrackId != null } }
            chooseRow(4)
            compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 + index }
            sent()
            compose.waitForIdle()

            assertEquals("French $UNAVAILABLE", compose.focusedName())
            assertEquals(listOf("Off"), checked())
            assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())
            assertEquals(2, players.size)
            assertFalse(player.released)
        }
        assertEquals(1, jellyscale.ends.size)
    }

    // The new playback's WebVTT doesn't load: the film plays on with subtitles off, the new playback ends, and the
    // row says so. Choosing it again tries again.
    @Test
    fun aTextThatDoesntLoadLeavesSubtitlesOffAndCanBeTriedAgain() {
        jellyscale.subtitleText = { refusal(500, "failed") }
        playTheFilm()
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { jellyscale.ends.isNotEmpty() }
        sent()
        compose.waitForIdle()

        assertEquals("English $NOT_LOADED", compose.focusedName())
        assertEquals(listOf("Off"), checked())
        assertEquals(1, players.size)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}", jellyscale.ends.single().path)

        jellyscale.subtitleText = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), checked())
    }

    // Android rebuilding the app keeps the choice with the player: the track is asked for again and shows; Off stays off.
    @Test
    fun theChoiceStaysWithThePlayerWhenAndroidRebuildsTheApp() {
        playTheFilm()
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertNotNull(player.media?.subtitleText)

        // Back paused on the band's Play: Right twice reaches Subtitles and audio.
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        waitForTracks()
        assertEquals(listOf("English"), checked())
        chooseRow(0)
        sent()
        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 4 && player.media != null }
        compose.waitForIdle()
        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
    }

    // The choice is for this play only: the title page's next Play asks for none, and the player picks.
    @Test
    fun aFreshPlayStartsWithNoPick() {
        playTheFilm()
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        // Back closes the panel, hides the band and leaves.
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()

        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(SubtitleChoice.Automatic, player.media?.subtitles)
    }

    // Played as a file, a track in it switches at once in the player, with no new Play; pictures show from a file.
    @Test
    fun aTrackInTheFilePlayingSwitchesThereWithNoNewPlay() {
        jellyscale.delivery = "file"
        jellyscale.subtitles = { _, _ -> IN_THE_FILE }
        fileSubtitles = FILE_SUBTITLES
        playTheFilm()
        openSubtitles()

        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Japanese", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        sent()

        assertEquals(SubtitleChoice.Track("s3"), player.subtitleChoices.last())
        assertEquals(1, jellyscale.plays.size)
        assertEquals(listOf("French"), checked())
    }

    // A sound picked while a subtitle from beside the stream shows: the new Play asks for both, and the new player
    // starts with the subtitle's text, still checked.
    @Test
    fun aSoundPickKeepsTheSubtitleShowing() {
        jellyscale.takesAudioPick = true
        jellyscale.sound = ::streamWithSound
        playTheFilm()
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()

        val pick = jellyscale.plays.last()
        assertEquals(FRENCH_SOUND, pick.audioTrackId)
        assertEquals(ENGLISH, pick.subtitleTrackId)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals(ONE_CUE, player.media?.subtitleText?.text)
        assertEquals(listOf("English"), checked())
    }

    // The same, with the new playback's text not loading: the film plays on in French with subtitles off, the row
    // says so, and nothing says the film couldn't play.
    @Test
    fun aSoundPickWhoseSubtitleDoesntLoadPlaysWithSubtitlesOff() {
        jellyscale.takesAudioPick = true
        jellyscale.sound = ::streamWithSound
        playTheFilm()
        openSubtitles()
        chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        jellyscale.subtitleText = { refusal(500, "failed") }
        chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()

        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertNull(player.media?.subtitleText)
        assertEquals(listOf("Off"), checked())
        compose.onNode(hasContentDescription("English $NOT_LOADED")).assertExists()
        assertFalse(compose.hasWords("This device couldn’t play this film"))
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        sent()
    }

    // Down shows the band on Subtitles and audio, and Select opens it on Subtitles. The title's tracks are asked beside
    // Play, so the column waits for them.
    private fun openSubtitles() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        waitForTracks()
    }

    // Spanish is a subtitle track only, so its row shows the server's list has come.
    private fun waitForTracks() = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasContentDescription("Spanish", substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    // Moves focus to the row at `index` from wherever it is in the column, and chooses it.
    private fun chooseRow(index: Int) {
        val focused = NOTES.fold(compose.focusedName()) { name, note -> name.removeSuffix(" $note") }
        val at = ROWS.map { row -> NOTES.fold(row) { name, note -> name.removeSuffix(" $note") } }.indexOf(focused)
        assertTrue(focused, at >= 0)
        val key = if (index > at) KEYCODE_DPAD_DOWN else KEYCODE_DPAD_UP
        repeat(kotlin.math.abs(index - at)) { compose.press(key) }
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // From the Subtitles column, Right to Audio, Down to French, and Select.
    private fun chooseFrenchSound() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("French"))
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // The rows checked as showing in the Subtitles column, by name, without their notes.
    private fun checked(): List<String> {
        val audioLeft = compose.onNode(hasText("Audio")).fetchSemanticsNode().boundsInRoot.left
        return compose.onAllNodes(isSelected()).fetchSemanticsNodes()
            .filter { it.boundsInRoot.right < audioLeft }
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
    }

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
