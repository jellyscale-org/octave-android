package dev.octave.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.view.View
import android.view.accessibility.CaptioningManager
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val WIDTH = 640
private const val HEIGHT = 360

/**
 * `choices.mkv` is three seconds of silence with, in order: English mono sound (the default), French stereo
 * sound named "Commentaire", English SRT, forced French SRT and ASS of unknown language. Made with ffmpeg.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChoicesTest {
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
    fun offersTheFilesSoundAndSubtitlesWithOnlyTheFactsItReports() {
        open(Media(film()))

        val (english, french) = player.state.audioTracks
        assertEquals(listOf("en", 1, null), listOf(english.language, english.channels, english.name))
        assertTrue(english.selected && english.isDefault && english.supported)
        assertEquals(listOf("fr", 2, "Commentaire"), listOf(french.language, french.channels, french.name))

        val subtitles = player.state.subtitleTracks
        assertEquals(listOf("en", "fr", null), subtitles.map { it.language })
        assertEquals(listOf(false, true, false), subtitles.map { it.forced })
        assertEquals(listOf(false, false, true), subtitles.map { it.hasOwnStyle })
        assertTrue(subtitles.none { it.isPictures })
    }

    // Each sound track carries its own number in the file, so a track is known by it, not by its place in the list.
    @Test
    fun eachSoundTrackCarriesItsNumberInTheFile() {
        open(Media(film()))

        assertEquals(listOf("1", "2"), player.state.audioTracks.map { it.fileId })
    }

    // `skipped.mkv` is one second of silence with English PCM, French WavPack and German PCM sound, made with ffmpeg.
    // Media3 can't read WavPack in Matroska and leaves it out: German is second in the list but third in the file.
    @Test
    fun aSoundTrackThePlayerCantReadIsLeftOutAndTheOthersKeepTheirNumbers() {
        open(Media(film(name = "skipped.mkv")))

        val sounds = player.state.audioTracks
        assertEquals(listOf("en", "de"), sounds.map { it.language })
        assertEquals(listOf("1", "3"), sounds.map { it.fileId })
    }

    @Test
    fun startsWithTheViewersChoicesAndForgetsThemForTheNextLoad() {
        open(Media(film()))
        val french = player.state.audioTracks[1].id
        val frenchSubtitles = player.state.subtitleTracks[1].id

        open(Media(film(), audioId = french, subtitles = SubtitleChoice.Track(frenchSubtitles)))
        waitUntil(player) { selectedAudio() == french && selectedSubtitles() == frenchSubtitles }

        open(Media(film()))
        waitUntil(player) { selectedAudio() != french && selectedSubtitles() != frenchSubtitles }
    }

    // Left alone, the player turns the file's default subtitles on; with Off they stay off, load after load.
    @Test
    fun offKeepsTheFilesOwnDefaultSubtitlesOff() {
        open(Media(film(name = "red.mkv")))
        waitUntil(player) { selectedSubtitles() != null }

        repeat(2) {
            open(Media(film(name = "red.mkv"), subtitles = SubtitleChoice.Off))
            assertNull(selectedSubtitles())
        }
    }

    @Test
    fun turnsSubtitlesBackOnAfterOffAndIgnoresAnIdTheFileLacks() {
        open(Media(film(), subtitles = SubtitleChoice.Off))
        assertNull(selectedSubtitles())
        val french = player.state.subtitleTracks[1].id

        player.selectSubtitles(SubtitleChoice.Track(french))
        waitUntil(player) { selectedSubtitles() == french }

        // The player's own pick, as if nothing had been chosen.
        player.selectSubtitles(SubtitleChoice.Track("no such track"))
        waitUntil(player) { selectedSubtitles() != french }
        assertNull(player.state.failure)
    }

    @Config(shadows = [PacedAudioTrack::class])
    @Test
    fun aChosenStyleReplacesTheFilesColours() {
        val screen = FrameLayout(context)
        player.showSubtitles(screen)
        player.load(Media(film(name = "red.mkv")))
        player.pause()
        waitUntil(player) { Color.RED in drawn(screen) }

        player.setSubtitleLook(SubtitleLook(style = SubtitleStyle.WHITE_ON_BLACK))
        assertTrue(Color.WHITE in drawn(screen) && Color.RED !in drawn(screen))

        player.setSubtitleLook(SubtitleLook())
        assertTrue(Color.RED in drawn(screen))
    }

    @Test
    fun switchesSoundAndSubtitlesWithoutPausing() {
        open(Media(film()))
        val french = player.state.audioTracks[1].id
        val english = player.state.subtitleTracks[0].id

        player.selectAudio(french)
        player.selectSubtitles(SubtitleChoice.Track(english))
        waitUntil(player) { selectedAudio() == french && selectedSubtitles() == english }
        assertTrue(player.state.playWhenReady)
        assertNull(player.state.failure)

        player.selectSubtitles(SubtitleChoice.Off)
        waitUntil(player) { selectedSubtitles() == null }
        player.selectAudio("no such track")
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }
        assertNull(player.state.failure)
    }

    @Config(shadows = [PacedAudioTrack::class])
    @Test
    fun drawsTheChosenSubtitlesAndNothingOnceTheyAreOff() {
        val screen = FrameLayout(context)
        player.showSubtitles(screen)
        // Paused before it starts, so the subtitle's moment does not pass.
        player.load(Media(film()))
        player.pause()
        waitUntil(player) { player.state.phase == PlayerPhase.READY }

        player.selectSubtitles(SubtitleChoice.Track(player.state.subtitleTracks[0].id))
        waitUntil(player) { drawn(screen).isNotEmpty() }

        player.selectSubtitles(SubtitleChoice.Off)
        waitUntil(player) { drawn(screen).isEmpty() }

        player.showSubtitles(null)
        assertEquals(0, screen.childCount)
    }

    @Test
    fun drawsTheViewersStyleAndSize() {
        val small = sample(SubtitleLook(SubtitleSize.SMALL, SubtitleStyle.YELLOW_ON_BLACK))
        val veryLarge = sample(SubtitleLook(SubtitleSize.VERY_LARGE, SubtitleStyle.YELLOW_ON_BLACK))
        val white = sample(SubtitleLook(style = SubtitleStyle.WHITE_ON_BLACK))

        // Small text is all soft edges, so the colour is read from the large one.
        assertTrue(Color.YELLOW in veryLarge && Color.BLACK in small)
        assertTrue(veryLarge.size > small.size * 4)
        assertTrue(Color.WHITE in white && Color.YELLOW !in white)
    }

    @Test
    fun followsTheDevicesCaptionSizeUntilTheViewerChoosesOne() {
        val captions = shadowOf(context.getSystemService(CaptioningManager::class.java))
        val normal = sample(SubtitleLook()).size

        captions.setEnabled(true)
        captions.setFontScale(2f)

        assertTrue(sample(SubtitleLook()).size > normal * 2)
        assertTrue(sample(SubtitleLook(SubtitleSize.NORMAL)).size < normal * 2)
    }

    @Test
    fun doesNotClaimToPlayWhileAnotherAppHasTheAudioFocus() {
        // Taken before the sound starts: Robolectric runs through a film far faster than a device.
        player.load(Media(film(seconds = 10)))
        val audio = shadowOf(context.getSystemService(AudioManager::class.java))
        waitUntil(player) { audio.lastAudioFocusRequest != null }
        val focus = audio.lastAudioFocusRequest.listener

        focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        waitUntil(player) { player.state.suppressed && player.state.phase == PlayerPhase.READY }
        assertFalse(player.state.isPlaying)
        assertTrue(player.state.playWhenReady)
        assertFalse(player.state.pausedForSound)

        // Robolectric's sound output may not move again, so only the hold's end is checked.
        focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        waitUntil(player) { !player.state.suppressed }
        assertTrue(player.state.playWhenReady)
    }

    @Test
    fun keepsTheChosenSpeedForTheNextTitle() {
        open(Media(film()))

        player.setSpeed(1.5f)
        waitUntil(player) { player.state.speed == 1.5f }

        open(Media(film()))
        assertEquals(1.5f, player.state.speed)
    }

    @Test
    fun saysWhichChapterPlaysAndKeepsPausedOrPlayingOnAJump() {
        // Far apart, as Robolectric runs through a film fast; short enough to be read at once, so loading says nothing on the way.
        val chapters = listOf(Chapter(30_000, "The causeway"), Chapter(15_000))
        player.load(Media(film(seconds = 45), chapters = chapters))
        val seen = mutableListOf<PlayerState>()
        player.setListener { seen += it }
        waitUntil(player, timeoutSeconds = 120) { player.state.phase == PlayerPhase.ENDED }
        // Said on the way, not only at the end. Which chapter it is by then depends on how far Robolectric has run.
        assertTrue(seen.any { it.phase == PlayerPhase.READY && it.chapter != null })
        assertEquals(1, player.state.chapter)

        player.load(Media(film(seconds = 45), chapters = chapters))
        player.pause()
        player.seekTo(30_000)
        waitUntil(player) { player.state.phase == PlayerPhase.READY }
        assertEquals(1, player.state.chapter)
        assertFalse(player.state.playWhenReady)

        player.load(Media(film()))
        assertNull(player.state.chapter)
    }

    private fun open(media: Media) {
        player.load(media)
        waitUntil(player) { player.state.phase == PlayerPhase.READY }
    }

    private fun selectedAudio() = player.state.audioTracks.singleOrNull { it.selected }?.id

    private fun selectedSubtitles() = player.state.subtitleTracks.singleOrNull { it.selected }?.id

    // A WAV when only time matters, else a file from the test resources. `red.mkv` has one SRT line in red.
    private fun film(seconds: Int? = null, name: String = "choices.mkv"): String {
        val file = folder.newFile()
        val bytes = seconds?.let { wav(it) } ?: checkNotNull(javaClass.getResource("/$name")).readBytes()
        file.writeBytes(bytes)
        return Uri.fromFile(file).toString()
    }

    private fun sample(look: SubtitleLook): List<Int> {
        val box = FrameLayout(context)
        showSubtitleSample(box, "She can see the mast.", look, HEIGHT)
        return drawn(box)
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
