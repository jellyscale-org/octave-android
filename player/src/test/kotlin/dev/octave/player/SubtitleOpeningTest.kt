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

    private fun subtitle() = player.state.subtitleTracks.single()

    private fun playToTheEnd(startPositionMs: Long, whileOpening: () -> Unit = {}) {
        val media = Media(film(), startPositionMs, subtitles = SubtitleChoice.Text, subtitleText = SubtitleText(longText()))
        player.load(media)
        Thread.sleep(BUSY_MS)
        whileOpening()

        // To its end, which it reaches only once the whole text is read.
        waitUntil(player) { player.state.failure != null || player.state.phase == PlayerPhase.ENDED }

        assertNull(player.state.failure)
    }

    private fun film(): String {
        val file = folder.newFile()
        file.writeBytes(wav(5))
        return Uri.fromFile(file).toString()
    }

    // A few lines at the start and the rest near the end, as a film has lines before and after where it is resumed.
    private fun longText(): String = (0 until CUES).joinToString(separator = "\n\n", prefix = "WEBVTT\n\n") { cue ->
        val atMs = if (cue < 100) 1 else 4_500 + cue % 400
        "00:%02d.%03d --> 00:%02d.%03d\nLine $cue of the film.".format(atMs / 1_000, atMs % 1_000, atMs / 1_000, atMs % 1_000 + 1)
    }
}
