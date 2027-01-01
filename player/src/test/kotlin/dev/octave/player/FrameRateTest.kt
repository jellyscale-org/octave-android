package dev.octave.player

import android.app.Activity
import android.media.MediaCodecInfo
import android.media.MediaCrypto
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.SurfaceView
import android.view.WindowManager
import androidx.media3.common.MimeTypes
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowMediaCodecList
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.nio.ByteBuffer
import java.time.Duration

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
 * A 1080p TV on Android 11, where the window's display mode is the only way to a switch that is not seamless, with the
 * viewer's Match frame rate on.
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
        frameRate.forced = true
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
    fun returnsTheTvToItsOwnModeWhenTheFilmIsLeft() {
        frameRate.show(view)
        frameRate.request(FILM_RATE)

        giveBackFrameRate(view)

        assertEquals(NO_MODE, chosenMode())
    }

    @Test
    fun returnsTheTvToItsOwnModeWhenThePictureWasTakenOffScreenFirst() {
        frameRate.show(view)
        frameRate.request(FILM_RATE)

        activity.setContentView(SurfaceView(activity))
        giveBackFrameRate(view)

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
        player.load(Media(film(), matchFrameRate = true))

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
        player.load(Media(film("film-23.976.mkv"), matchFrameRate = true))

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
        player.load(Media(film("film-sound-23.976.mkv"), matchFrameRate = true))

        waitUntil(player) { player.state.phase == PlayerPhase.ENDED || player.state.phase == PlayerPhase.FAILED }
        player.release()
        DyingAudioTrack.reset()

        assertNull(player.state.failure)
        assertEquals("once to the film's rate, and back at the end", listOf(TV_23_976, NO_MODE), activity.modes.dropWhile { it == NO_MODE })
    }

    // Android's order for a switch that can blank the TV: ask for the rate, wait for the display to change, wait two
    // seconds, then begin playback. The TV can drop its HDMI sound meanwhile, so the film's sound opens only then.
    @Test
    fun aFilmOpensItsSoundAndPlaysOnlyTwoSecondsAfterTheTvTakesItsRate() {
        addVideoDecoder()
        val player = VideoPlayer(activity, okhttp3.OkHttpClient())
        player.show(view)
        player.load(Media(film("film-sound-23.976.mkv"), matchFrameRate = true))

        waitUntil(player) { activity.modes.contains(TV_23_976) }
        waitUntil(player) { soundClosed(player) }
        assertEquals("the TV has taken the film's rate", TV_23_976, view.display?.mode?.modeId)
        idleUntil(activity.tookAt + 1_900)
        assertStillOpening(player)
        assertTrue("says the TV is taking the rate", player.state.tvTakesRate)

        idle(ms = 200)
        waitUntil(player) { opened(player) }
        assertFalse("and that it has", player.state.tvTakesRate)
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }
        player.release()
    }

    @Test
    fun aPauseWhileTheTvSwitchesHoldsOnceTheFilmOpens() {
        addVideoDecoder()
        val player = VideoPlayer(activity, okhttp3.OkHttpClient())
        player.show(view)
        player.load(Media(film("film-sound-23.976.mkv"), matchFrameRate = true))
        waitUntil(player) { activity.modes.contains(TV_23_976) }

        player.pause()
        assertFalse("says paused at once", player.state.playWhenReady)
        idle(ms = 2_500)
        waitUntil(player) { opened(player) }
        val at = player.positionMs()
        idle(ms = 1_000)
        assertEquals("still paused", at, player.positionMs())

        player.play()
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }
        player.release()
    }

    @Test
    fun aFilmOpensAnywayWhenTheTvNeverTakesItsRate() {
        activity.tvSwitches = false
        addVideoDecoder()
        val player = VideoPlayer(activity, okhttp3.OkHttpClient())
        player.show(view)
        player.load(Media(film("film-sound-23.976.mkv"), matchFrameRate = true))
        waitUntil(player) { activity.modes.contains(TV_23_976) }
        val askedAt = SystemClock.uptimeMillis()
        waitUntil(player) { soundClosed(player) }
        idleUntil(askedAt + 2_900)
        assertStillOpening(player)

        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }
        assertTrue(ShadowLog.getLogsForTag("OctavePlayer").any { "did not change" in it.msg })
        player.release()
    }

    @Test
    fun aFilmAtTheTvsRateAlreadyOpensWithoutWaiting() {
        activity.tvSwitches = false
        displayTakes(TV_23_976)
        addVideoDecoder()
        val player = VideoPlayer(activity, okhttp3.OkHttpClient())
        player.show(view)
        player.load(Media(film("film-sound-23.976.mkv"), matchFrameRate = true))

        waitUntil(player) { opened(player) }
        assertTrue(ShadowLog.getLogsForTag("OctavePlayer").isEmpty())
        player.release()
    }

    // Another sound track, subtitle or picture limit is a new player for the same film, on the same view.
    @Test
    fun aNewPlayerForTheSameFilmLeavesTheTvAtItsRate() {
        addVideoDecoder()
        val film = Media(film("film-sound-23.976.mkv"), matchFrameRate = true)
        playerOf(film).let { first ->
            waitUntil(first) { opened(first) }
            first.release()
        }
        // Past any wait for the TV to settle.
        idle(ms = 10_000)
        val askedBefore = activity.modes.toList()

        val second = playerOf(film)
        waitUntil(second) { second.state.tracksKnown }
        assertFalse("nothing to wait for", second.state.tvTakesRate)
        waitUntil(second) { opened(second) }
        second.release()

        assertEquals("no other mode asked for", askedBefore, activity.modes)
        assertEquals(TV_23_976, chosenMode())
    }

    // The display says its old rate until the TV has changed: reading it then, the film's rate seems to be there already.
    @Test
    fun aFilmsSoundStaysClosedWhileTheTvIsStillGivingTheLastFilmsRateBack() {
        addVideoDecoder()
        val film = Media(film("film-sound-23.976.mkv"), matchFrameRate = true)
        val first = playerOf(film)
        waitUntil(first) { opened(first) }
        // Paused past any wait for the TV to settle, so that only giving the rate back counts.
        first.pause()
        idle(ms = 10_000)
        activity.tvSwitches = false
        first.release()
        giveBackFrameRate(view)

        val second = playerOf(film)
        waitUntil(second) { soundClosed(second) }
        assertEquals("the TV has not changed yet", TV_23_976, view.display?.mode?.modeId)
        idle(ms = 300)
        displayTakes(TV_60)
        idle(ms = 300)
        displayTakes(TV_23_976)
        idle(ms = 1_900)
        assertStillOpening(second)

        idle(ms = 200)
        waitUntil(second) { opened(second) }
        second.release()
    }

    // Before Android 12 only the viewer's Match frame rate lets the TV blank for the film's rate, so only then does
    // the film wait for the screen.
    @Test
    fun theFilmWaitsForTheTvOnlyWhereTheViewerChoseMatchFrameRate() {
        frameRate.show(view)
        frameRate.forced = false
        frameRate.request(FILM_RATE)

        assertFalse("off, nothing to wait for", frameRate.switching())
        assertEquals(NO_MODE, chosenMode())

        frameRate.request(null)
        frameRate.forced = true
        frameRate.request(FILM_RATE)

        assertTrue("on, the TV switches", frameRate.switching())
    }

    // Without the viewer's Match frame rate, no mode is forced, so nothing can blank the TV.
    @Test
    fun withoutTheViewersChoiceAFilmPlaysWithTheTvLeftInItsOwnMode() {
        addVideoDecoder()
        val player = VideoPlayer(activity, okhttp3.OkHttpClient())
        player.show(view)
        player.load(Media(film("film-sound-23.976.mkv")))

        waitUntil(player) { opened(player) }
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }
        player.release()

        assertTrue("no mode chosen", activity.modes.all { it == NO_MODE })
    }

    private fun playerOf(film: Media) = VideoPlayer(activity, okhttp3.OkHttpClient()).apply {
        show(view)
        load(film)
    }

    private fun assertStillOpening(player: VideoPlayer) {
        assertEquals("still loading", PlayerPhase.BUFFERING, player.state.phase)
        assertTrue("its sound not open", soundClosed(player))
        assertEquals("not moving", 0L, player.positionMs())
    }

    // Ready with its sound open. Robolectric's decoder never says a picture was shown, so that is not asked.
    private fun opened(player: VideoPlayer): Boolean =
        player.state.phase == PlayerPhase.READY && player.state.audioTracks.any { it.selected }

    private fun soundClosed(player: VideoPlayer) = player.state.audioTracks.isNotEmpty() && player.state.audioTracks.none { it.selected }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun idleUntil(uptimeMs: Long) = idle((uptimeMs - SystemClock.uptimeMillis()).coerceAtLeast(0))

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

/**
 * Remembers every display mode its window asked for, in order. Like a TV, the display takes the mode asked for a
 * moment later, unless [tvSwitches] is false; no mode asked for is the TV's own, [TV_60].
 */
class ModeWatching : Activity() {
    val modes = mutableListOf<Int>()
    var tvSwitches = true

    // When the display last took a mode.
    var tookAt = 0L

    override fun onWindowAttributesChanged(params: WindowManager.LayoutParams) {
        super.onWindowAttributesChanged(params)
        val asked = params.preferredDisplayModeId
        if (modes.lastOrNull() == asked) return
        modes += asked
        if (!tvSwitches) return
        Handler(Looper.getMainLooper()).post {
            displayTakes(asked)
            tookAt = SystemClock.uptimeMillis()
        }
    }
}

// Robolectric's display keeps its mode, so the test sets it as a TV would, and tells the display's listeners.
private fun displayTakes(modeId: Int) {
    val global = ReflectionHelpers.callStaticMethod<Any>(Class.forName("android.hardware.display.DisplayManagerGlobal"), "getInstance")
    val info = ReflectionHelpers.callInstanceMethod<Any>(global, "getDisplayInfo", ClassParameter.from(Int::class.javaPrimitiveType, Display.DEFAULT_DISPLAY))
    ReflectionHelpers.setField(info, "modeId", modeId)
    ReflectionHelpers.callInstanceMethod<Any>(
        Shadow.extract(global),
        "changeDisplay",
        ClassParameter.from(Int::class.javaPrimitiveType, Display.DEFAULT_DISPLAY),
        ClassParameter.from(info.javaClass, info),
    )
}

private object BlankPicture : ShadowMediaCodec.CodecConfig.Codec {
    override fun onConfigured(format: MediaFormat?, surface: Surface?, crypto: MediaCrypto?, flags: Int) = Unit

    override fun process(input: ByteBuffer, output: ByteBuffer) {
        input.position(input.limit())
        while (output.hasRemaining()) output.put(0)
    }
}
