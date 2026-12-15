package dev.octave.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.annotation.GraphicsMode

private const val WIDTH = 640
private const val HEIGHT = 360

// One cue, five seconds into the file it was made from.
private const val CUE_AT_FIVE_SECONDS = "WEBVTT\n\n00:05.000 --> 00:06.000\nThe mast is down.\n"

// Subtitles handed in as text beside the media, as a server's WebVTT is once loaded.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitleTextTest {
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

    // A stream whose zero is four seconds into the file shows the cue four seconds earlier on its own clock.
    @Test
    fun theTextShowsOnTheMediasClockMovedByItsShift() {
        val screen = FrameLayout(context)
        player.showSubtitles(screen)
        player.load(Media(wavFilm(), startPositionMs = 1_500, subtitles = SubtitleChoice.Text, subtitleText = SubtitleText(CUE_AT_FIVE_SECONDS, -4_000)))
        player.pause()

        waitUntil(player) { drawn(screen).isNotEmpty() }
        val handedIn = player.state.subtitleTracks.single()
        assertTrue(handedIn.handedIn && handedIn.selected)
    }

    // The media's own tracks keep their numbers in the file with text beside them, so a server's track is still
    // matched to the player's.
    @Test
    fun theMediasOwnTracksKeepTheirNumbersBesideTheText() {
        player.load(Media(resourceFilm("choices.mkv"), subtitles = SubtitleChoice.Text, subtitleText = SubtitleText(CUE_AT_FIVE_SECONDS)))
        waitUntil(player) { player.state.subtitleTracks.any { it.handedIn && it.selected } }

        assertEquals(listOf("1", "2"), player.state.audioTracks.map { it.fileId })
        val own = player.state.subtitleTracks.filterNot { it.handedIn }
        assertEquals(listOf("3", "4", "5"), own.map { it.fileId })
    }

    // Text that isn't WebVTT shows nothing, and the film plays on.
    // Only a file the player can show is taken: a signature line of its own, and cues when there is more than a header.
    @Test
    fun onlyWebVttThePlayerCanShowIsTaken() {
        val readable = listOf(
            CUE_AT_FIVE_SECONDS,
            "\uFEFF$CUE_AT_FIVE_SECONDS",
            "WEBVTT made by the server\r\n\r\n00:05.000 --> 00:06.000\r\nThe mast is down.\r\n",
            "WEBVTT\n",
            "WEBVTT",
        )
        val unreadable = listOf(
            "WEBVTTX\n\n00:05.000 --> 00:06.000\nThe mast is down.\n",
            "WEBVTT\n\n<html><body>Service unavailable</body></html>\n",
            "WEBVTT\n\n00:05.000 --> soon\nThe mast is down.\n",
            "<html><body>WEBVTT</body></html>",
            "",
        )
        readable.forEach { text -> assertTrue(text, readableWebVtt(text)) }
        unreadable.forEach { text -> assertFalse(text, readableWebVtt(text)) }
    }

    @Test
    fun textThatDoesntParseLeavesTheFilmPlaying() {
        player.load(Media(wavFilm(), subtitles = SubtitleChoice.Text, subtitleText = SubtitleText("<html>not subtitles</html>")))

        waitUntil(player) { player.state.phase == PlayerPhase.READY }
        assertNull(player.state.failure)
    }

    private fun wavFilm(): String {
        val file = folder.newFile()
        file.writeBytes(wav(10))
        return Uri.fromFile(file).toString()
    }

    private fun resourceFilm(name: String): String {
        val file = folder.newFile()
        file.writeBytes(checkNotNull(javaClass.getResource("/$name")).readBytes())
        return Uri.fromFile(file).toString()
    }

    // The colour of every pixel that has anything in it.
    private fun drawn(view: View): List<Int> {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, WIDTH, HEIGHT)
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val pixels = IntArray(WIDTH * HEIGHT)
        bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        return pixels.filter { Color.alpha(it) > 0 }
    }
}
