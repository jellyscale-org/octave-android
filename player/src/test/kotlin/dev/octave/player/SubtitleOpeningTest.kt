package dev.octave.player

import android.content.Context
import android.net.Uri
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

// As many cues as keep the player busy reading the text for a while, as a long film's text does on a slow TV.
private const val CUES = 20_000

// How long the screen is busy as the film opens, before it hears from the player: long enough for the player to be
// well into the text, and not done with it.
private const val BUSY_MS = 400L

// A film opened with its subtitle already chosen, as from a saved language.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubtitleOpeningTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        player = VideoPlayer(context, okhttp3.OkHttpClient())
    }

    @After
    fun stop() = player.release()

    @Test
    fun aFilmWithItsSubtitleChosenBeforehandOpensWithItShowing() {
        playToTheEnd(startPositionMs = 0)

        assertTrue(subtitle().selected)
    }

    @Test
    fun aResumedFilmWithItsSubtitleChosenBeforehandOpensWithItShowing() {
        playToTheEnd(startPositionMs = 4_000)

        assertTrue(subtitle().selected)
    }

    @Test
    fun aSubtitleTurnedOffWhileTheFilmOpensLeavesItPlaying() {
        playToTheEnd(startPositionMs = 0) { player.selectSubtitles(SubtitleChoice.Off) }

        assertFalse(subtitle().selected)
    }

    @Test
    fun aFilmWithItsSoundAndSubtitleChosenBeforehandOpensWithBoth() {
        val film = fileOf(checkNotNull(javaClass.getResource("/choices.mkv")).readBytes())
        // With text beside it, as the chosen film has, so that the sounds carry the ids it will know them by.
        player.load(Media(film, subtitleText = SubtitleText("WEBVTT\n")))
        waitUntil(player) { player.state.audioTracks.size > 1 }
        val french = player.state.audioTracks[1].id

        playToTheEnd(startPositionMs = 0, film = film, audioId = french)

        assertTrue(player.state.audioTracks.single { it.id == french }.selected)
        assertTrue(player.state.subtitleTracks.single { it.handedIn }.selected)
    }

    @Test
    fun aFilmWithItsSubtitleChosenOpensAfterOneThatLeftTheChoiceToThePlayer() {
        player.load(Media(fileOf(wav(5)), subtitleText = SubtitleText("WEBVTT\n")))
        waitUntil(player) { player.state.subtitleTracks.isNotEmpty() }

        playToTheEnd(startPositionMs = 0)

        assertTrue(subtitle().selected)
    }

    @Test
    fun aFilmThatLeavesTheChoiceToThePlayerDoesNotTakeTheLastFilmsSubtitle() {
        playToTheEnd(startPositionMs = 0)

        player.load(Media(fileOf(wav(5)), subtitleText = SubtitleText("WEBVTT\n")))
        waitUntil(player) { player.state.subtitleTracks.isNotEmpty() && player.state.phase == PlayerPhase.ENDED }

        assertFalse(subtitle().selected)
    }

    private fun subtitle() = player.state.subtitleTracks.single()

    private fun playToTheEnd(
        startPositionMs: Long,
        film: String = fileOf(wav(5)),
        audioId: String? = null,
        whileOpening: () -> Unit = {},
    ) {
        val text = SubtitleText(longText())
        player.load(Media(film, startPositionMs, audioId = audioId, subtitles = SubtitleChoice.Text, subtitleText = text))
        Thread.sleep(BUSY_MS)
        whileOpening()

        // To its end, which it reaches only once the whole text is read.
        waitUntil(player) { player.state.failure != null || player.state.phase == PlayerPhase.ENDED }

        // CI's reports leave out logs, and only the player's log says why a film stopped.
        assertNull(ShadowLog.getLogsForTag(LOG_TAG).joinToString { it.msg }, player.state.failure)
    }

    private fun fileOf(bytes: ByteArray): String {
        val file = folder.newFile()
        file.writeBytes(bytes)
        return Uri.fromFile(file).toString()
    }

    // A few lines at the start and the rest near the end, as a film has lines before and after where it is resumed.
    private fun longText(): String = (0 until CUES).joinToString(separator = "\n\n", prefix = "WEBVTT\n\n") { cue ->
        val atMs = if (cue < 100) 1 else 4_500 + cue % 400
        "00:%02d.%03d --> 00:%02d.%03d\nLine $cue of the film.".format(atMs / 1_000, atMs % 1_000, atMs / 1_000, atMs % 1_000 + 1)
    }
}
