package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementSubtitles
import dev.octave.playback.Clock
import dev.octave.player.SubtitleChoice
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_SOUND
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.LOADING
import dev.octave.tv.QuietCoastSubtitles.NOT_LOADED
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.inFile
import dev.octave.tv.QuietCoastSubtitles.offered
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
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

private const val STILL_LOADING = "Japanese subtitles are still loading."
private const val WHEN_READY = "They’ll show when they’re ready."
private const val COULD_NOT_LOAD = "Couldn’t load Japanese subtitles."
private const val ARE_OFF = "Subtitles are off."

// What the viewer is told over the film about subtitles that are slow or fail, with Subtitles and audio closed: one
// short notice, which takes neither focus nor a press. With it open the track's own row says it, and nothing is said
// again later.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SubtitleNoticesTest {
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
        jellyscale.takesSubtitlePick = true
        jellyscale.title = TITLE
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

    // The server gives the track up, and the app has heard it.
    private fun failNow() {
        val heard = CountDownLatch(1)
        bitmaps.list = { fail().also { heard.countDown() } }
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeBy(STEP_MS)
            heard.count == 0L
        }
        compose.waitUntil(TIMEOUT) { player.subtitleChoices.last() == SubtitleChoice.Off }
        compose.waitForIdle()
    }

    private fun fail() = refusal(404, "not-found", "go-back")

    // The film's own time passes while the server answers in real time.
    private fun waitFor(ms: Long) = repeat((ms / STEP_MS).toInt()) {
        compose.mainClock.advanceTimeBy(STEP_MS)
        compose.waitForIdle()
        Thread.sleep(ANSWERED_MS)
    }

    private fun linesShow() = compose.waitUntil(TIMEOUT) { player.subtitlePictures?.cues?.isNotEmpty() == true }

    private fun says(vararg lines: String) = lines.all { compose.hasWords(it) }

    private fun saysAnything() = compose.hasWords(WHEN_READY) || compose.hasWords(ARE_OFF)

    private fun rowSays(note: String) =
        compose.onAllNodes(hasContentDescription("Japanese $note", substring = true)).fetchSemanticsNodes().isNotEmpty()

    // Ten seconds of the server reading: said once, politely, for six seconds. The wait can go on; it isn't said again.
    @Test
    fun aLongWaitIsSaidOnceWithThePanelClosed() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.press(KEYCODE_BACK)
        waitFor(9_000)
        assertFalse(saysAnything())
        waitFor(1_500)

        assertTrue(says(STILL_LOADING, WHEN_READY))
        val polite = compose
            .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .fetchSemanticsNodes().single()
        assertEquals(listOf(STILL_LOADING, WHEN_READY), polite.config[SemanticsProperties.Text].map { it.text })
        waitFor(6_000)
        assertFalse(saysAnything())

        bitmaps.list = null
        linesShow()
        bitmaps.pack = { _, _ -> bitmaps.reading() }
        player.position = 650_500
        waitFor(13_000)
        compose.waitUntil(TIMEOUT) { bitmaps.asked.count { it.path.endsWith("2.pack") } > 2 }
        assertFalse(saysAnything())
    }

    // The lines came while the notice was up: it goes at once, and the track's next long wait isn't said again.
    @Test
    fun theLongWaitsNoticeGoesAsTheLinesCome() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.press(KEYCODE_BACK)
        waitFor(10_500)
        assertTrue(says(STILL_LOADING, WHEN_READY))

        bitmaps.list = null
        linesShow()
        waitFor(STEP_MS)
        assertFalse(saysAnything())

        bitmaps.pack = { _, _ -> bitmaps.reading() }
        player.position = 650_500
        waitFor(13_000)
        assertFalse(saysAnything())
    }

    // The ten seconds passed with the panel open, where the row said it: nothing is said once it closes.
    @Test
    fun aLongWaitSeenInThePanelIsNotSaidAgain() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        waitFor(10_500)
        assertTrue(rowSays(LOADING))
        assertFalse(saysAnything())

        compose.press(KEYCODE_BACK)
        waitFor(2_000)
        assertFalse(saysAnything())
    }

    // Signs that show by themselves were never asked for, so their wait isn't spoken of.
    @Test
    fun signsThatShowByThemselvesWaitInSilence() {
        japaneseIsForSigns()
        jellyscale.namesSubtitles = { JAPANESE_PICTURES }
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        waitFor(12_000)

        assertTrue(bitmaps.asked.size > 1)
        assertFalse(saysAnything())
    }

    // Picked by hand, the same track was asked for, so its wait is said.
    @Test
    fun signsPickedByHandSayTheirLongWait() {
        japaneseIsForSigns()
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        viewer.openSubtitles()
        repeat(PICTURES_ROW) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        waitFor(10_500)

        assertTrue(compose.hasWords(WHEN_READY))
    }

    // The title's tracks come after the ten seconds: only they say that the track is one for signs.
    @Test
    fun signsWaitInSilenceBeforeTheTracksHaveNamesToo() {
        japaneseIsForSigns()
        bitmaps.list = { bitmaps.reading() }
        val tracksCome = playBeforeTheTracksHaveNames()
        waitFor(10_500)
        assertFalse(saysAnything())

        tracksCome.countDown()
        repeat(4) {
            waitFor(STEP_MS)
            assertFalse(saysAnything())
        }
        viewer.openSubtitles()
        assertEquals(1, compose.onAllNodes(hasContentDescription(LOADING, substring = true)).fetchSemanticsNodes().size)
    }

    // The server chose a track that isn't for signs: its long wait is said once its name is known.
    @Test
    fun aLongWaitBeforeTheTracksHaveNamesIsSaidOnceTheyCome() {
        bitmaps.list = { bitmaps.reading() }
        val tracksCome = playBeforeTheTracksHaveNames()
        waitFor(10_500)
        assertFalse(saysAnything())

        tracksCome.countDown()
        compose.waitUntil(TIMEOUT) { says(STILL_LOADING, WHEN_READY) }
    }

    // The film plays with the Japanese the server chose itself. The title's tracks come once the answer is let go.
    private fun playBeforeTheTracksHaveNames(): CountDownLatch {
        val tracksCome = CountDownLatch(1)
        jellyscale.namesSubtitles = { JAPANESE_PICTURES }
        compose.openTheLead()
        compose.waitForPagePlay()
        jellyscale.titleAnswer = {
            tracksCome.await(TIMEOUT, TimeUnit.MILLISECONDS)
            null
        }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { bitmaps.asked.isNotEmpty() }
        return tracksCome
    }

    private fun japaneseIsForSigns() {
        val signs = track(JAPANESE_PICTURES, "jpn", "hdmv_pgs_subtitle", text = false, forced = true)
        jellyscale.title = TITLE.replace(track(JAPANESE_PICTURES, "jpn", "hdmv_pgs_subtitle", text = false), signs)
    }

    // A track that fails with the panel closed says so, and that subtitles are off. It isn't said a second time unless
    // the track has shown in between.
    @Test
    fun aFailureIsSaidAgainOnlyIfTheTrackHasShownSince() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.press(KEYCODE_BACK)
        failNow()
        assertTrue(says(COULD_NOT_LOAD, ARE_OFF))
        assertTrue(player.state.playWhenReady)
        waitFor(6_000)
        assertFalse(saysAnything())

        // The band has gone by itself by now, so Down brings it back first.
        bitmaps.list = { bitmaps.reading() }
        pickJapanese()
        compose.press(KEYCODE_BACK)
        failNow()
        assertFalse(saysAnything())

        bitmaps.list = null
        chooseAgainAndClose()
        linesShow()
        bitmaps.pack = { _, _ -> fail() }
        player.position = 640_000
        compose.waitUntil(TIMEOUT) { says(COULD_NOT_LOAD, ARE_OFF) }
    }

    // Back on the band, Select opens the panel again on Off, which is what shows.
    private fun chooseAgainAndClose() {
        compose.press(KEYCODE_DPAD_CENTER)
        viewer.waitForTracks()
        viewer.chooseRow(PICTURES_ROW)
        compose.press(KEYCODE_BACK)
    }

    // A failure seen in the panel has been said by its row. Opening the panel takes a notice away for good.
    @Test
    fun aFailureSeenInThePanelIsNotSaidAgain() {
        bitmaps.list = { fail() }
        viewer.playTheFilm()
        pickJapanese()
        compose.waitUntil(TIMEOUT) { rowSays(NOT_LOADED) }
        assertFalse(saysAnything())
        compose.press(KEYCODE_BACK)
        waitFor(1_000)
        assertFalse(saysAnything())

        bitmaps.list = { bitmaps.reading() }
        chooseAgainAndClose()
        failNow()
        assertTrue(says(COULD_NOT_LOAD, ARE_OFF))
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { !saysAnything() }
        compose.press(KEYCODE_BACK)
        assertFalse(saysAnything())
    }

    // The warning that the film may stop soon takes the corner, and the notice isn't kept for later.
    @Test
    fun theWarningThatTheFilmMayStopTakesTheNoticesPlace() {
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        compose.press(KEYCODE_BACK)
        failNow()
        assertTrue(says(COULD_NOT_LOAD, ARE_OFF))

        jellyscale.report = { answer(204, "").newBuilder().addHeader("Jellyscale-Ends-Soon", "conversion-stopped").build() }
        viewer.moveOn(10_000)
        assertTrue(compose.hasWords(ENDS_SOON_TITLE))
        assertFalse(saysAnything())

        jellyscale.report = null
        viewer.moveOn(10_000)
        assertFalse(compose.hasWords(ENDS_SOON_TITLE))
        assertFalse(saysAnything())
    }

    // Pictures the server chose itself failed before the title's tracks came to name them: the notice comes with them.
    @Test
    fun aFailureBeforeTheTracksHaveNamesIsSaidOnceTheyCome() {
        bitmaps.list = { fail() }
        val tracksCome = playBeforeTheTracksHaveNames()
        waitFor(500)
        assertFalse(saysAnything())

        tracksCome.countDown()
        compose.waitUntil(TIMEOUT) { saysAnything() }
        assertTrue(says(COULD_NOT_LOAD, ARE_OFF))
    }

    // The notice about a sound that fell back stands in the same place, so this one waits for it, and then has its own
    // six seconds.
    @Test
    fun itWaitsForTheNoticeAboutTheSound() {
        pickJapaneseAndFrenchSound()
        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        failNow()
        assertTrue(compose.hasWords(PLAYING_ENGLISH))
        assertFalse(saysAnything())

        waitFor(6_000)
        assertFalse(compose.hasWords(PLAYING_ENGLISH))
        assertTrue(says(COULD_NOT_LOAD, ARE_OFF))
    }

    // A long wait's notice, too, waits its turn, and is then said only if the wait still goes on.
    @Test
    fun aLongWaitIsSaidAfterTheNoticeAboutTheSoundWhileItLasts() {
        pickJapaneseAndFrenchSound()
        waitForSlowUnderTheSoundsNotice()

        waitFor(4_000)
        assertFalse(compose.hasWords(PLAYING_ENGLISH))
        assertTrue(says(STILL_LOADING, WHEN_READY))
        waitFor(4_500)
        assertTrue(says(STILL_LOADING, WHEN_READY))
        waitFor(2_000)
        assertFalse(saysAnything())
    }

    @Test
    fun aLongWaitThatEndedUnderTheNoticeAboutTheSoundIsNotSaid() {
        pickJapaneseAndFrenchSound()
        waitForSlowUnderTheSoundsNotice()
        bitmaps.list = null
        linesShow()
        assertTrue(compose.hasWords(PLAYING_ENGLISH))

        repeat(12) {
            waitFor(STEP_MS)
            assertFalse(saysAnything())
        }
        assertFalse(compose.hasWords(PLAYING_ENGLISH))
    }

    // Both picked, and the panel closed, with the server still reading the subtitles.
    private fun pickJapaneseAndFrenchSound() {
        Players.make = { _, _ -> FakePlayer(audio = SOUNDS, subtitles = emptyList()).also { players += it } }
        jellyscale.takesAudioPick = true
        jellyscale.sound = { PlayedSound("file", "[${inFile(ENGLISH_SOUND, 0)},${inFile(FRENCH_SOUND, 1)}]") }
        jellyscale.namesAudio = { ENGLISH_SOUND }
        bitmaps.list = { bitmaps.reading() }
        viewer.playTheFilm()
        pickJapanese()
        viewer.chooseFrenchSound()
        compose.press(KEYCODE_BACK)
    }

    // The sound falls back eight seconds into the wait, so the ten seconds pass under its notice.
    private fun waitForSlowUnderTheSoundsNotice() {
        waitFor(8_000)
        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        waitFor(3_000)
        assertTrue(compose.hasWords(PLAYING_ENGLISH))
        assertFalse(saysAnything())
    }

    // The server refuses the track just picked, as one it can't deliver: the film goes on without it, and says so.
    @Test
    fun aPickTheServerRefusesIsSaid() {
        jellyscale.subtitles = { _, _ -> "[]" }
        val closed = CountDownLatch(1)
        jellyscale.play = { sent ->
            sent.subtitleTrackId?.let {
                closed.await(TIMEOUT, TimeUnit.MILLISECONDS)
                refusal(422, "track-unavailable", "choose-another")
            }
        }
        viewer.playTheFilm()
        pickJapanese()
        compose.press(KEYCODE_BACK)
        closed.countDown()
        compose.waitUntil(TIMEOUT) { saysAnything() }

        assertTrue(says(COULD_NOT_LOAD, ARE_OFF))
        assertEquals(1, players.size)
    }

    // Text that doesn't load is said in the same way.
    @Test
    fun aTextThatDoesNotLoadIsSaid() {
        jellyscale.subtitles = null
        val closed = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = closed
        jellyscale.subtitleText = { refusal(500, "failed") }
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.press(KEYCODE_BACK)
        closed.countDown()
        compose.waitUntil(TIMEOUT) { saysAnything() }

        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertTrue(says("Couldn’t load English subtitles.", ARE_OFF))
    }
}

private const val PICTURES_ROW = 5
private const val ENDS_SOON_TITLE = "This may stop soon"
private const val PLAYING_ENGLISH = "Playing English, AAC."
private val SOUNDS = QuietCoastSound.SOUNDS.take(2)
private const val STEP_MS = 500L
private const val ANSWERED_MS = 20L
