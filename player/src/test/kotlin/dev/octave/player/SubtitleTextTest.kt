package dev.octave.player

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.widget.FrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

// A cue over another, one that starts as it ends, and one after a gap.
private const val OVERLAPS = "WEBVTT\n\n" +
    "00:05.000 --> 00:08.000\nFirst.\n\n" +
    "00:06.000 --> 00:07.000\nOver it.\n\n" +
    "00:08.000 --> 00:09.000\nStraight after.\n\n" +
    "00:10.000 --> 00:11.000\nLater.\n"

// Subtitles handed in as text beside the media, as a server's WebVTT is once loaded.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitleTextTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private val screen = FrameLayout(context)
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        player = VideoPlayer(context, okhttp3.OkHttpClient())
        player.showSubtitles(screen)
    }

    @After
    fun stop() = player.release()

    @Test
    fun eachMomentShowsEveryCueThenShowing() {
        val text = checkNotNull(readSubtitleText(OVERLAPS))

        val shown = listOf(4_999L, 5_000L, 6_000L, 7_000L, 7_999L, 8_000L, 9_000L, 10_500L, 11_000L).map { text.words(it) }

        val expected = listOf(
            emptyList(),
            listOf("First."),
            listOf("First.", "Over it."),
            listOf("First."),
            listOf("First."),
            listOf("Straight after."),
            emptyList(),
            listOf("Later."),
            emptyList(),
        )
        assertEquals(expected, shown)
        assertEquals(listOf(5_000L, 6_000L, 9_000L, 10_000L, null), listOf(0L, 5_000L, 8_500L, 9_000L, 11_000L).map(text::nextChangeAfter))
    }

    // Signs made into text run to tens of thousands of cues.
    @Test
    fun aCueDeepInALongTrackIsFound() {
        val cues = (0 until 5_000).joinToString("\n\n", prefix = "WEBVTT\n\n") { cue ->
            "%02d:%02d.000 --> %02d:%02d.500\nSign $cue.".format(cue / 60, cue % 60, cue / 60, cue % 60)
        }
        val text = checkNotNull(readSubtitleText(cues))

        assertEquals(listOf("Sign 4321."), text.words(4_321_200))
        assertEquals(emptyList<String>(), text.words(4_321_700))
        assertEquals(4_322_000L, text.nextChangeAfter(4_321_700))
    }

    // A stream whose zero is four seconds into the file shows the cue four seconds earlier on its own clock.
    @Test
    fun theTextShowsOnTheMediasClockMovedByItsShift() {
        val text = checkNotNull(readSubtitleText(CUE_AT_FIVE_SECONDS, -4_000))

        assertEquals(listOf("The mast is down."), text.words(1_500))
        assertEquals(emptyList<String>(), text.words(5_500))

        player.load(Media(wavFilm(), startPositionMs = 1_500, subtitles = SubtitleChoice.Text))
        player.setSubtitleText(text)
        player.pause()
        waitUntil(player) { !drawn().isBlank() }
    }

    // The sound is paced, or a stalled player thread can take this short film past its one line before it is drawn.
    @Config(shadows = [PacedAudioTrack::class])
    @Test
    fun linesComeAndGoWithTheFilm() {
        player.load(Media(wavFilm(), subtitles = SubtitleChoice.Text))
        player.setSubtitleText(readSubtitleText("WEBVTT\n\n00:00.500 --> 00:01.500\nThe mast is down.\n"))

        waitUntil(player) { !drawn().isBlank() }
        assertTrue("shown at ${player.positionMs()}", player.positionMs() in 500 until 1_500)
        waitUntil(player) { drawn().isBlank() }
        assertTrue("gone at ${player.positionMs()}", player.positionMs() >= 1_500)
    }

    // The film's own lines and those handed in are told apart by the latter's red.
    // The sound is paced, or a busy computer can take this short film past its one line before the pause.
    @Config(shadows = [PacedAudioTrack::class])
    @Test
    fun theTextAndTheFilmsOwnSubtitlesNeverShowTogether() {
        player.load(Media(resourceFilm("choices.mkv")))
        waitUntil(player) { player.state.subtitleTracks.isNotEmpty() }
        val own = SubtitleChoice.Track(player.state.subtitleTracks.first().id)
        player.setSubtitleText(readSubtitleText("WEBVTT\n\nSTYLE\n::cue { color: red; }\n\n00:00.000 --> 01:00.000\nRed.\n"))
        player.selectSubtitles(own)
        waitUntil(player) { !drawn().isBlank() }
        player.pause()
        assertFalse(drawn().shows(Color.RED))

        player.selectSubtitles(SubtitleChoice.Text)
        waitUntil(player) { !player.state.switchingTrack && player.state.subtitleTracks.none { it.selected } }
        assertTrue(drawn().shows(Color.RED))
        assertFalse("the film's own line still shows", drawn().shows(Color.WHITE))

        player.selectSubtitles(own)
        assertFalse("the text still shows", drawn().shows(Color.RED))
        waitUntil(player) { !drawn().isBlank() }
        assertFalse(drawn().shows(Color.RED))

        player.selectSubtitles(SubtitleChoice.Text)
        waitUntil(player) { drawn().shows(Color.RED) }
        player.selectSubtitles(SubtitleChoice.Off)
        assertTrue(drawn().isBlank())
    }

    @Test
    fun aNewFilmForgetsTheTextOfTheLast() {
        player.load(Media(wavFilm(), subtitles = SubtitleChoice.Text))
        player.setSubtitleText(readSubtitleText("WEBVTT\n\n00:00.000 --> 00:09.000\nThe mast is down.\n"))
        player.pause()
        waitUntil(player) { !drawn().isBlank() }

        player.load(Media(wavFilm(), subtitles = SubtitleChoice.Text))
        player.pause()
        waitUntil(player) { player.state.phase == PlayerPhase.READY }

        assertTrue(drawn().isBlank())
    }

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
        readable.forEach { text -> assertNotNull(text, readSubtitleText(text)) }
        unreadable.forEach { text -> assertNull(text, readSubtitleText(text)) }
    }

    private fun SubtitleText.words(positionMs: Long) = at(positionMs).map { it.text.toString() }

    private fun drawn() = Drawn.of(screen, WIDTH, HEIGHT)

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
}
