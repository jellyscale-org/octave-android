package dev.octave.player

import android.app.Activity
import android.media.MediaCodecInfo
import android.media.MediaCrypto
import android.media.MediaFormat
import android.net.Uri
import android.view.Display
import android.view.Surface
import android.view.SurfaceView
import android.view.WindowManager
import androidx.media3.common.MimeTypes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList
import java.nio.ByteBuffer

private const val FILM_RATE = 24_000f / 1_001f
private const val NO_MODE = 0
private const val VIDEO_DECODER = "test.avc.decoder"

// The TV's own mode, which the display starts in.
private const val TV_60 = 0
private const val TV_59_94 = 1
private const val TV_24 = 2
private const val TV_23_976 = 3
private const val TV_4K_23_976 = 4

/**
 * A 1080p TV on Android 11, where the window's display mode is the only way to a switch that is not seamless.
 * `film-23.976.mp4` is two seconds of red H.264 at 24000/1001 frames a second, made with ffmpeg;
 * `film-sound-23.976.mkv` is the same picture with two seconds of silent 8 kHz PCM sound.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class FrameRateTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var activity: ModeWatching
    private lateinit var view: SurfaceView
    private val frameRate = FrameRate()

    @Before
    fun start() {
        ShadowDisplayManager.setSupportedModes(
            Display.DEFAULT_DISPLAY,
            mode(TV_60, 1920, 1080, 60f),
            mode(TV_59_94, 1920, 1080, 60_000f / 1_001f),
            mode(TV_24, 1920, 1080, 24f),
            mode(TV_23_976, 1920, 1080, FILM_RATE),
            mode(TV_4K_23_976, 3840, 2160, FILM_RATE),
        )
        activity = Robolectric.buildActivity(ModeWatching::class.java).setup().get()
        view = SurfaceView(activity)
        activity.setContentView(view)
    }

    @After
    fun stop() {
        ShadowMediaCodec.clearCodecs()
        ShadowMediaCodecList.reset()
    }

    @Test
    fun switchesTheWindowToTheFilmsExactRateAtTheSameResolution() {
        frameRate.show(view)

        frameRate.request(FILM_RATE)

        assertEquals(TV_23_976, chosenMode())
    }

    @Test
    fun returnsTheTvToItsOwnModeWhenThePlayerLeaves() {
        frameRate.show(view)
        frameRate.request(FILM_RATE)

        frameRate.show(null)

        assertEquals(NO_MODE, chosenMode())
    }

    @Test
    fun returnsTheTvToItsOwnModeWhenThePictureWasTakenOffScreenFirst() {
        frameRate.show(view)
        frameRate.request(FILM_RATE)

        activity.setContentView(SurfaceView(activity))
        frameRate.show(null)

        assertEquals(NO_MODE, chosenMode())
    }

    @Test
    fun leavesTheTvAloneWhereNoModeMatches() {
        frameRate.show(view)

        frameRate.request(25f)

        assertEquals(NO_MODE, chosenMode())
    }

    @Test
    fun keepsAModeThatAlreadyMatchesRatherThanSwitchAgain() {
        val tv5994 = mode(TV_59_94, 1920, 1080, 60_000f / 1_001f)
        val tv2997 = mode(5, 1920, 1080, 30_000f / 1_001f)

        assertEquals(tv5994, modeFor(30_000f / 1_001f, current = tv5994, modes = listOf(tv2997, tv5994)))
    }

    @Test
    fun aFilmKeepsItsRateThroughAPauseAndGivesItBackAtTheEnd() {
        addVideoDecoder()
        val player = VideoPlayer(activity, okhttp3.OkHttpClient())
        player.show(view)
        player.load(Media(film()))

        waitUntil(player) { player.state.phase == PlayerPhase.READY }
        assertEquals(TV_23_976, chosenMode())

        player.pause()
        waitUntil(player) { !player.state.playWhenReady }
        assertEquals("paused, the rate stays", TV_23_976, chosenMode())

        player.play()
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }
        assertEquals(NO_MODE, chosenMode())
        player.release()
    }

    @Test
    fun anMkvFilmSwitchesToTheRateItsTrackStatesAndReportsIt() {
        addVideoDecoder()
        val player = VideoPlayer(activity, okhttp3.OkHttpClient())
        player.show(view)
        player.load(Media(film("film-23.976.mkv")))

        waitUntil(player) { player.state.phase == PlayerPhase.READY }

        assertEquals(TV_23_976, chosenMode())
        assertEquals(FILM_RATE, checkNotNull(player.state.picture?.frameRate), 0.001f)
        player.release()
    }

    // Each change of mode blanks the TV, and can drop its HDMI sound, which kills the player's sound output.
    @Test
    @Config(shadows = [DyingAudioTrack::class])
    fun aFilmKeepsItsRateWhileItsDeadSoundOutputIsOpenedAgain() {
        DyingAudioTrack.reset()
        DyingAudioTrack.deaths = 3
        addVideoDecoder()
        val player = VideoPlayer(activity, okhttp3.OkHttpClient())
        player.show(view)
        player.load(Media(film("film-sound-23.976.mkv")))

        waitUntil(player) { player.state.phase == PlayerPhase.ENDED || player.state.phase == PlayerPhase.FAILED }
        player.release()
        DyingAudioTrack.reset()

        assertNull(player.state.failure)
        assertEquals("once to the film's rate, and back at the end", listOf(TV_23_976, NO_MODE), activity.modes.dropWhile { it == NO_MODE })
    }

    private fun chosenMode() = activity.window.attributes.preferredDisplayModeId

    private fun mode(id: Int, width: Int, height: Int, rate: Float): Display.Mode =
        ShadowDisplayManager.ModeBuilder.modeBuilder(id).setWidth(width).setHeight(height).setRefreshRate(rate).build()

    // `film-23.976.mkv` is the same film copied into Matroska by ffmpeg, which states its frame duration.
    private fun film(name: String = "film-23.976.mp4"): String {
        val file = folder.newFile(name)
        checkNotNull(javaClass.getResourceAsStream("/$name")).use { input -> file.outputStream().use(input::copyTo) }
        return Uri.fromFile(file).toString()
    }

    // A decoder that turns each frame into a blank picture.
    private fun addVideoDecoder() {
        val format = MediaFormat.createVideoFormat(MimeTypes.VIDEO_H264, 1920, 1080)
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(format)
            .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
            .build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName(VIDEO_DECODER).setCapabilities(capabilities).build())
        ShadowMediaCodec.addDecoder(VIDEO_DECODER, ShadowMediaCodec.CodecConfig(64 * 1024, 64 * 64 * 3 / 2, BlankPicture))
    }
}

/** Remembers every display mode its window asked for, in order. */
class ModeWatching : Activity() {
    val modes = mutableListOf<Int>()

    override fun onWindowAttributesChanged(params: WindowManager.LayoutParams) {
        super.onWindowAttributesChanged(params)
        if (modes.lastOrNull() != params.preferredDisplayModeId) modes += params.preferredDisplayModeId
    }
}

private object BlankPicture : ShadowMediaCodec.CodecConfig.Codec {
    override fun onConfigured(format: MediaFormat?, surface: Surface?, crypto: MediaCrypto?, flags: Int) = Unit

    override fun process(input: ByteBuffer, output: ByteBuffer) {
        input.position(input.limit())
        while (output.hasRemaining()) output.put(0)
    }
}
