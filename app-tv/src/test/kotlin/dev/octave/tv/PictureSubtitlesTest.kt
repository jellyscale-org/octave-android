package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementSubtitles
import dev.octave.playback.Clock
import dev.octave.player.SubtitleChoice
import dev.octave.tv.QuietCoastSubtitles.AS_PICTURES
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.LOADING
import dev.octave.tv.QuietCoastSubtitles.NOT_LOADED
import dev.octave.tv.QuietCoastSubtitles.TITLE_WITHOUT_SIGNS
import dev.octave.tv.QuietCoastSubtitles.UNAVAILABLE
import dev.octave.tv.QuietCoastSubtitles.notYet
import dev.octave.tv.QuietCoastSubtitles.offered
import dev.octave.tv.QuietCoastSubtitles.streamWithSound
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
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

// A picture subtitle on a stream, delivered in parts beside the film: picked in Subtitles and audio, read as the film
// plays, and drawn by the player. The TV has told the server that it draws them. The film is never asked to wait.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PictureSubtitlesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val bitmaps get() = jellyscale.bitmaps
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val viewer = SubtitleViewer(compose, players, now)

    // The start of each line the player was handed.
    private val lines get() = player.subtitlePictures?.cues.orEmpty().map { it.startMs }

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = emptyList(), subtitles = emptyList()).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = {
            DeviceStatement(
                delivery = listOf("file", "hls"),
                subtitles = DeviceStatementSubtitles(listOf("bitmap-cues-png"), listOf("webvtt")),
            )
        }
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.delivery = "hls"
        jellyscale.placeMs = 4_000
        jellyscale.subtitles = { _, folder -> "[${offered(JAPANESE_PICTURES, folder)}]" }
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

    private fun pickJapanese() {
        viewer.openSubtitles()
        viewer.chooseRow(PICTURES_ROW)
    }

    private fun showsJapanese() {
        compose.waitUntil(TIMEOUT) { player.subtitlePictures?.cues?.isNotEmpty() == true }
        compose.waitForIdle()
        assertEquals(listOf("Japanese $AS_PICTURES"), viewer.checked())
    }

    // The film goes on in the same player: a track the playback offers needs no new Play. Its row reads as any other,
    // and says in words that it is pictures. A later Play asks for it.
    @Test
    fun anOfferedTrackShowsWithNoNewPlay() {
        viewer.playTheFilm()
        assertTrue(bitmaps.asked.isEmpty())
        pickJapanese()
        showsJapanese()

        assertEquals(SubtitleChoice.Pictures, player.subtitleChoices.last())
        assertEquals(1920 to 1038, player.subtitlePictures?.run { canvasWidth to canvasHeight })
        assertEquals(3_000L, lines[1])
        assertEquals(1, jellyscale.plays.size)
        assertEquals(1, players.size)

        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        assertEquals(JAPANESE_PICTURES, jellyscale.plays.last().subtitleTrackId)
    }

    // A track the playback doesn't offer comes with a new Play, whose player starts at once, whatever its pictures do.
    @Test
    fun aTrackNotOfferedComesWithANewPlayThatDoesNotWaitForIt() {
        jellyscale.subtitles = { sent, folder ->
            if (sent.subtitleTrackId == null) "[${notYet(JAPANESE_PICTURES)}]" else "[${offered(JAPANESE_PICTURES, folder)}]"
        }
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.waitUntil(TIMEOUT) { players.size == 2 && bitmaps.asked.isNotEmpty() }

        assertEquals(SubtitleChoice.Pictures, player.media?.subtitles)
        assertNull(player.subtitleText)
        assertNull(player.subtitlePictures)

        bitmaps.list = null
        showsJapanese()
    }

    // A seek asks for the part it lands in, and the player is handed that part's lines.
    @Test
    fun aSeekFarAheadShowsTheLinesThere() {
        viewer.playTheFilm()
        pickJapanese()
        showsJapanese()
        assertFalse(650_000L in lines)

        player.position = 640_000
        compose.waitUntil(TIMEOUT) { 650_000L in lines }
        player.position = 4_000
        compose.waitUntil(TIMEOUT) { 3_000L in lines }
    }

    // Off hides the lines at once and stops the reading, the one underway included.
    @Test
    fun offStopsTheReading() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.waitUntil(TIMEOUT) { bitmaps.asked.isNotEmpty() }
        viewer.chooseRow(0)

        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())
        assertNull(player.subtitlePictures)
        stopsAsking()
    }

    // Another track picked while the pictures load: they aren't asked for again while it is on its way.
    @Test
    fun anotherPickStopsTheReading() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.waitUntil(TIMEOUT) { bitmaps.asked.isNotEmpty() }
        jellyscale.subtitles = null
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.isNotEmpty() }
        stopsAsking()

        held.countDown()
        // The new playback takes over before its text is here, so wait for what the row says.
        compose.waitUntil(TIMEOUT) { players.size == 2 && viewer.checked() == listOf("English") }

        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), viewer.checked())
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
    }

    private fun stopsAsking() {
        // One request may have been on its way as it stopped.
        val asked = bitmaps.asked.size
        repeat(4) {
            compose.mainClock.advanceTimeBy(1_500)
            compose.waitForIdle()
            Thread.sleep(QUIET_MS)
        }
        assertTrue(bitmaps.asked.size <= asked + 1)
    }

    // Once the lines are two seconds late the row says so, still checked, and stops saying so as they come.
    @Test
    fun theRowSaysLoadingWhileTheLinesAreLate() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        assertEquals("Japanese $AS_PICTURES", compose.focusedName())
        compose.mainClock.advanceTimeBy(2_100)
        compose.waitUntil(TIMEOUT) { compose.focusedName() == "Japanese $LOADING $AS_PICTURES" }
        assertEquals(1, viewer.checked().size)

        bitmaps.list = null
        showsJapanese()
        assertEquals("Japanese $AS_PICTURES", compose.focusedName())
    }

    // Once the row has said so its line stays until the panel closes, so the rows under it don't jump back.
    @Test
    @Config(fontScale = 2f)
    fun theRowsUnderStayWhereTheyAreWhenTheNoteGoes() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.mainClock.advanceTimeBy(2_100)
        compose.waitUntil(TIMEOUT) { compose.focusedName() == "Japanese $LOADING $AS_PICTURES" }
        val whileLoading = spanishTop()

        bitmaps.list = null
        showsJapanese()
        assertEquals(whileLoading, spanishTop(), 0f)
    }

    private fun spanishTop(): Float {
        compose.waitForIdle()
        return compose.onNode(hasContentDescription("Spanish", substring = true)).fetchSemanticsNode().boundsInRoot.top
    }

    // Of two tracks in one language for one purpose, the text is listed first, wherever the file has it.
    @Test
    fun aTextIsListedAboveThePicturesOfTheSameWords() {
        val pictures = track("sub.en-pictures", "eng", "hdmv_pgs_subtitle", text = false)
        jellyscale.title = TITLE_WITHOUT_SIGNS.replace(track(ENGLISH, "eng"), "$pictures,${track(ENGLISH, "eng")}")
        viewer.playTheFilm()
        viewer.openSubtitles()

        listOf("English", "English (2) $AS_PICTURES", "English · Deaf & hard of hearing").forEach { row ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertEquals(row, compose.focusedName())
        }
    }

    // The server chooses the track for the profile's language. Its choice shows as it is, even pictures beside a text of
    // the same words: the app neither chooses again nor asks Play twice.
    @Test
    fun theTrackTheServerChoseForTheLanguageShows() {
        val pictures = track("sub.en-pictures", "eng", "hdmv_pgs_subtitle", text = false)
        jellyscale.title = TITLE_WITHOUT_SIGNS.replace(track(ENGLISH, "eng"), "${track(ENGLISH, "eng")},$pictures")
        jellyscale.keep(subtitles = "eng")
        jellyscale.namesSubtitles = { "sub.en-pictures" }
        jellyscale.subtitles = { _, folder -> "[${offered("sub.en-pictures", folder)}]" }
        viewer.playTheFilm()
        compose.waitUntil(TIMEOUT) { player.subtitlePictures?.cues?.isNotEmpty() == true }

        val play = jellyscale.plays.single()
        assertEquals("eng", play.subtitleLanguage)
        assertNull(play.subtitleTrackId)
        viewer.openSubtitles()
        assertEquals(listOf("English (2) $AS_PICTURES"), viewer.checked())
    }

    // A track that fails leaves the film playing with subtitles off, and says so under its row. Choosing it again
    // starts afresh.
    @Test
    fun aTrackThatFailsLeavesSubtitlesOffAndCanBeTriedAgain() {
        bitmaps.list = { answer(404, """{"action":"go-back","reason":"not-found","service":"jellyscale"}""") }
        viewer.playTheFilm()
        pickJapanese()
        compose.waitUntil(TIMEOUT) { compose.focusedName() == "Japanese $NOT_LOADED $AS_PICTURES" }
        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())
        assertFalse(player.released)

        bitmaps.list = null
        viewer.chooseRow(PICTURES_ROW)
        showsJapanese()
        assertEquals(1, jellyscale.plays.size)
    }

    // The server can't deliver the track at all: its row says so, and can't be chosen for the rest of the play.
    @Test
    fun aTrackTheServerCantDeliverCantBeChosenAgain() {
        bitmaps.list = { bitmaps.refused(422, "track-unavailable", "choose-another") }
        viewer.playTheFilm()
        pickJapanese()
        val row = "Japanese $UNAVAILABLE $AS_PICTURES"
        compose.waitUntil(TIMEOUT) { compose.focusedName() == row }
        assertEquals(listOf("Off"), viewer.checked())
        val node = compose.onAllNodes(hasContentDescription(row)).fetchSemanticsNodes().single()
        assertTrue(node.config.contains(SemanticsProperties.Disabled))
        assertFalse(node.config.contains(SemanticsActions.OnClick))

        val asked = bitmaps.asked.size
        viewer.chooseRow(PICTURES_ROW)
        viewer.sent()
        assertEquals(asked, bitmaps.asked.size)
        assertEquals(1, jellyscale.plays.size)
    }

    // The same when it is Play that refuses the track.
    @Test
    fun aTrackPlayRefusesCantBeChosenAgain() {
        jellyscale.subtitles = { _, _ -> "[]" }
        jellyscale.play = { sent ->
            sent.subtitleTrackId?.let { bitmaps.refused(422, "track-unavailable", "choose-another") }
        }
        viewer.playTheFilm()
        pickJapanese()
        compose.waitUntil(TIMEOUT) { compose.focusedName() == "Japanese $UNAVAILABLE $AS_PICTURES" }
        assertEquals(listOf("Off"), viewer.checked())

        viewer.chooseRow(PICTURES_ROW)
        viewer.sent()
        assertEquals(2, jellyscale.plays.size)
        assertEquals(1, players.size)
    }

    // The pictures say the playback has ended before a report does: the film starts again, with the subtitle.
    @Test
    fun aPlaybackThatEndedStartsAgainWithTheSubtitle() {
        viewer.playTheFilm()
        val ended = jellyscale.folderPath(1)
        bitmaps.list = { sent -> answer(410, PLAYBACK_ENDED).takeIf { sent.path.startsWith(ended) } }
        jellyscale.report = { sent ->
            if (jellyscale.playbackId(1) in sent.path) answer(410, PLAYBACK_ENDED) else empty(204)
        }
        pickJapanese()
        compose.waitUntil(TIMEOUT) { players.size == 2 }

        assertEquals(JAPANESE_PICTURES, jellyscale.plays.last().subtitleTrackId)
        showsJapanese()
    }

    // Another sound brings a new playback: the lines show in it too, read from its own links.
    @Test
    fun aSoundPickKeepsThePictures() {
        jellyscale.sound = { streamWithSound(it) }
        viewer.playTheFilm()
        pickJapanese()
        showsJapanese()
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }

        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(JAPANESE_PICTURES, jellyscale.plays.last().subtitleTrackId)
        assertEquals(SubtitleChoice.Pictures, player.media?.subtitles)
        showsJapanese()
        assertTrue(bitmaps.asked.last().path.startsWith(jellyscale.folderPath(2)))
    }

    // Put away and back, the lines read before show in the new player, and nothing is read twice.
    @Test
    fun putAwayAndBackTheSameLinesShow() {
        viewer.playTheFilm()
        pickJapanese()
        showsJapanese()
        compose.waitUntil(TIMEOUT) { bitmaps.asked.size == 3 }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.subtitlePictures != null }

        assertEquals(SubtitleChoice.Pictures, player.media?.subtitles)
        assertNotNull(lines.firstOrNull { it == 3_000L })
        assertEquals(3, bitmaps.asked.size)
    }

    // Put away while the server ends the playback, the film asks for nothing until the viewer is back, and the next
    // playback brings the pictures.
    @Test
    fun aPlaybackEndedWhileAwayComesBackWithItsPictures() {
        viewer.playTheFilm()
        pickJapanese()
        showsJapanese()
        jellyscale.report = { _ -> if (jellyscale.plays.size == 1) answer(410, PLAYBACK_ENDED) else empty(204) }
        val reportsBefore = jellyscale.reports.size
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        viewer.moveOn(10_000)

        assertTrue(jellyscale.reports.size > reportsBefore)
        assertEquals(1, jellyscale.plays.size)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { players.size == 3 && lines.contains(3_000L) }

        assertEquals(2, jellyscale.plays.size)
        assertEquals(JAPANESE_PICTURES, jellyscale.plays.last().subtitleTrackId)
        assertEquals(SubtitleChoice.Pictures, player.media?.subtitles)
        assertTrue(bitmaps.asked.last().path.startsWith(jellyscale.folderPath(2)))
    }

    // Leaving the player stops the reading too.
    @Test
    fun leavingStopsTheReading() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.waitUntil(TIMEOUT) { bitmaps.asked.isNotEmpty() }
        repeat(3) { compose.press(android.view.KeyEvent.KEYCODE_BACK) }
        compose.waitUntil(TIMEOUT) { player.released }
        stopsAsking()
    }
}

private const val PICTURES_ROW = 5

// Long enough for a request to be answered in real time, as the server's are, before the clock moves on to the next.
private const val QUIET_MS = 100L
