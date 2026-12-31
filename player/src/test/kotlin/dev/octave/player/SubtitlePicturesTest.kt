package dev.octave.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Looper
import android.widget.FrameLayout
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.File
import java.time.Duration

private val PUBLISHED = File("../spec/contract/fixtures/subtitles/bitmap")

private const val WIDTH = 960
private const val HEIGHT = 540

// Subtitles that are pictures, handed to the player beside the film and drawn in time with it.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitlePicturesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private var screen = FrameLayout(context)
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        player = VideoPlayer(context, okhttp3.OkHttpClient())
        player.showSubtitles(screen)
    }

    @After
    fun stop() = player.release()

    @Test
    fun aFullHdTrackShowsWhatItsAnswerSaysAtEachMoment() = assertShowsItsMoments("hd")

    @Test
    fun aDvdTrackShowsWhatItsAnswerSaysAtEachMoment() = assertShowsItsMoments("sd")

    @Test
    fun aTrackWithAnEmptyPartShowsWhatItsAnswerSaysAtEachMoment() = assertShowsItsMoments("gap")

    @Test
    fun aTrackOfWidePicturesShowsWhatItsAnswerSaysAtEachMoment() = assertShowsItsMoments("tv-small-memory")

    // A DVD's canvas is narrower than the picture it is shown as.
    @Test
    fun picturesStretchWithTheFilmEachWayOnItsOwn() {
        openPaused(SubtitlePictures(480, 540, listOf(cue(0, 5_000, picture(Color.RED, x = 60, y = 432, width = 240, height = 54)))))

        waitUntil(player) { !drawn().isBlank() }

        assertEquals(Rect(120, 432, 600, 486), drawn().bounds())
    }

    @Test
    fun aPictureComesAndGoesWithTheFilm() {
        val film = PlayingFilm()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofSeconds(5))
        val timeline = PictureTimeline(film) {}
        timeline.chosen = true
        timeline.pictures = pictures(cue(500, 1_500, picture(Color.RED)))

        film.positionMs = 499
        looper.idleFor(Duration.ofMillis(499))
        assertTrue(timeline.cues.isEmpty())

        film.positionMs = 500
        looper.idleFor(Duration.ofMillis(1))
        waitUntil(player) { timeline.cues.isNotEmpty() }
        assertEquals(1, timeline.cues.size)

        film.positionMs = 1_499
        looper.idleFor(Duration.ofMillis(999))
        assertEquals(1, timeline.cues.size)

        film.positionMs = 1_500
        looper.idleFor(Duration.ofMillis(1))
        assertTrue(timeline.cues.isEmpty())
        assertEquals(Duration.ZERO, looper.nextScheduledTaskTime)
        timeline.release()
    }

    @Test
    fun picturesKeepTimeAtAnotherSpeed() {
        val film = PlayingFilm(speed = 2f)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofSeconds(5))
        val timeline = PictureTimeline(film) {}
        timeline.chosen = true
        timeline.pictures = pictures(cue(1_000, 3_000, picture(Color.RED)))

        film.positionMs = 998
        looper.idleFor(Duration.ofMillis(499))
        assertTrue(timeline.cues.isEmpty())

        film.positionMs = 1_000
        looper.idleFor(Duration.ofMillis(1))
        waitUntil(player) { timeline.cues.isNotEmpty() }
        assertEquals(1, timeline.cues.size)

        film.positionMs = 2_998
        looper.idleFor(Duration.ofMillis(999))
        assertEquals(1, timeline.cues.size)

        film.positionMs = 3_000
        looper.idleFor(Duration.ofMillis(1))
        assertTrue(timeline.cues.isEmpty())
        assertEquals(Duration.ZERO, looper.nextScheduledTaskTime)
        timeline.release()
    }

    @Test
    fun aPictureGivesWayToTheNextWithNoGap() {
        openPaused(pictures(cue(0, 1_000, picture(Color.RED)), cue(1_000, 2_000, picture(Color.GREEN))))
        waitUntil(player) { drawn().shows(Color.RED) }

        player.seekTo(1_000)

        waitUntil(player) {
            val now = drawn()
            assertFalse("nothing shown at ${player.positionMs()}", now.isBlank())
            now.shows(Color.GREEN)
        }
        assertFalse(drawn().shows(Color.RED))
    }

    @Test
    fun ofPicturesInOnePlaceTheLaterCueIsOnTop() {
        openPaused(pictures(cue(0, 5_000, picture(Color.RED)), cue(0, 5_000, picture(Color.GREEN))))

        waitUntil(player) { !drawn().isBlank() }

        assertTrue(drawn().shows(Color.GREEN))
        assertFalse(drawn().shows(Color.RED))
    }

    // The subtitles arrive in parts, so a cue can be handed in while its time is already passing.
    @Test
    fun aPictureHandedInDuringItsTimeShowsAtOnce() {
        openPaused(pictures())
        player.seekTo(2_000)

        player.setSubtitlePictures(pictures(cue(1_000, 3_000, picture(Color.RED))))

        waitUntil(player) { drawn().shows(Color.RED) }
    }

    @Test
    fun aPictureShowingIsDrawnOnANewScreenToo() {
        openPaused(pictures(cue(0, 5_000, picture(Color.RED))))
        waitUntil(player) { drawn().shows(Color.RED) }

        screen = FrameLayout(context)
        player.showSubtitles(screen)

        assertTrue(drawn().shows(Color.RED))
    }

    @Test
    fun picturesAreForgottenWithTheirFilm() {
        openPaused(pictures(cue(0, 5_000, picture(Color.RED))))
        waitUntil(player) { drawn().shows(Color.RED) }

        player.load(Media(film(wav(10)), subtitles = SubtitleChoice.Pictures))

        assertTrue(drawn().isBlank())
        waitUntil(player) { player.positionMs() > 200 }
        assertTrue(drawn().isBlank())
    }

    // The film's own lines are white with a black edge, so the picture's red tells the two apart.
    // The sound is paced, or a busy computer can take this short film past its one line before the pause.
    @Config(shadows = [PacedAudioTrack::class])
    @Test
    fun picturesAndTheFilmsOwnSubtitlesNeverShowTogether() {
        player.load(Media(film(checkNotNull(javaClass.getResource("/choices.mkv")).readBytes())))
        waitUntil(player) { player.state.subtitleTracks.isNotEmpty() }
        val own = SubtitleChoice.Track(player.state.subtitleTracks.first().id)
        player.setSubtitlePictures(pictures(cue(0, 60_000, picture(Color.RED))))
        player.selectSubtitles(own)
        waitUntil(player) { !drawn().isBlank() }
        player.pause()
        assertFalse(drawn().shows(Color.RED))

        player.selectSubtitles(SubtitleChoice.Pictures)
        assertTrue("the film's own lines still show", drawn().isBlank())
        waitUntil(player) { drawn().shows(Color.RED) }
        assertEquals(setOf(Color.RED), drawn().colors())
        waitUntil(player) { !player.state.switchingTrack && player.state.subtitleTracks.none { it.selected } }
        assertEquals(setOf(Color.RED), drawn().colors())

        player.selectSubtitles(own)
        assertFalse("the picture still shows", drawn().shows(Color.RED))
        waitUntil(player) { !drawn().isBlank() }
        assertFalse(drawn().shows(Color.RED))

        player.selectSubtitles(SubtitleChoice.Pictures)
        waitUntil(player) { drawn().shows(Color.RED) }
        player.selectSubtitles(SubtitleChoice.Off)
        assertTrue(drawn().isBlank())
    }

    // The player lets go of the film's own line a moment later, on a thread of its own.
    @Config(shadows = [PacedAudioTrack::class])
    @Test
    fun turningSubtitlesOffTakesTheFilmsOwnLineAwayAtOnce() {
        player.load(Media(film(checkNotNull(javaClass.getResource("/choices.mkv")).readBytes())))
        waitUntil(player) { player.state.subtitleTracks.isNotEmpty() }
        player.selectSubtitles(SubtitleChoice.Track(player.state.subtitleTracks.first().id))
        waitUntil(player) { !drawn().isBlank() }

        player.selectSubtitles(SubtitleChoice.Off)

        assertTrue(drawn().isBlank())
    }

    // What a server sends can be cut short or wrong. Such a picture is left out, the good one beside it shows, and the
    // film plays on.
    @Test
    fun aPictureThatCannotBeReadIsLeftOutAndTheFilmPlaysOn() {
        val good = picture(Color.GREEN)
        val red = picture(Color.RED)
        val length = red.length
        val broken = listOf(
            red.copy(offset = -1),
            red.copy(offset = length),
            red.copy(offset = Int.MAX_VALUE, length = Int.MAX_VALUE),
            red.copy(length = 0),
            red.copy(length = length + 1),
            red.copy(length = 20),
            red.copy(pack = ByteArray(length)),
            red.copy(width = red.width + 1),
            red.copy(height = red.height - 1),
            red.copy(width = 0, height = 0),
            red.copy(pack = deepPng(red.width, red.height)).let { it.copy(length = it.pack.size) },
            red.copy(pack = solid(Color.RED, red.width, red.height, Bitmap.CompressFormat.JPEG)).let { it.copy(length = it.pack.size) },
        )
        // The good one lies under the others, so any of them that was drawn would cover it.
        openPaused(pictures(PictureCue(0, 5_000, listOf(good) + broken)))

        waitUntil(player) { !drawn().isBlank() }

        assertEquals(setOf(Color.GREEN), drawn().colors())
        val before = player.positionMs()
        player.play()
        waitUntil(player) { player.positionMs() > before + 500 }
        assertEquals(null, player.state.failure)
    }

    @Test
    fun aCanvasWithNoSizeShowsNothingAndTheFilmPlaysOn() {
        open(SubtitlePictures(0, 0, listOf(cue(0, 5_000, picture(Color.RED)))))

        waitUntil(player) { player.positionMs() > 500 }

        assertTrue(drawn().isBlank())
        assertEquals(null, player.state.failure)
    }

    // Neither ever has anything to show, so the film would be asked for its place for nothing.
    @Test
    fun aCanvasWithNoSizeNeverWakes() = assertNeverWakes(SubtitlePictures(0, 0, listOf(cue(1_000, 2_000, picture(Color.RED)))))

    @Test
    fun aCueThatEndsBeforeItStartsNeverWakes() = assertNeverWakes(pictures(cue(2_000, 1_000, picture(Color.RED))))

    private fun assertNeverWakes(given: SubtitlePictures) {
        val timeline = PictureTimeline(PlayingFilm()) {}
        timeline.chosen = true
        timeline.pictures = given
        // The player beside it has work of its own waiting at first.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))

        assertEquals(Duration.ZERO, shadowOf(Looper.getMainLooper()).nextScheduledTaskTime)
        timeline.release()
    }

    @Test
    fun aCueThatEndsBeforeItStartsTakesNothingFromTheOthers() {
        openPaused(pictures(cue(900, 100, picture(Color.RED)), cue(500, 1_500, picture(Color.GREEN))))
        player.seekTo(700)

        waitUntil(player) { !drawn().isBlank() }

        assertEquals(setOf(Color.GREEN), drawn().colors())
        player.seekTo(900)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(setOf(Color.GREEN), drawn().colors())
    }

    // The list is read again as more of it is ready: new pictures, over the parts already held.
    @Test
    fun aLongerListFromTheSamePackDrawsNothingAgain() {
        val red = picture(Color.RED)
        var draws = 0
        val timeline = PictureTimeline(PlayingFilm()) { draws++ }
        timeline.chosen = true
        timeline.pictures = pictures(cue(0, 1_000, red))
        waitUntil(player) { draws == 1 }

        timeline.pictures = pictures(cue(0, 1_000, red.copy()), cue(1_000, 2_000, picture(Color.GREEN)))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

        assertEquals(1, draws)
        assertEquals(1, timeline.cues.size)
        timeline.release()
    }

    @Test
    fun aBrokenPictureDoesNotLeaveTheOneBeforeItShowing() {
        val broken = picture(Color.GREEN).let { it.copy(pack = ByteArray(it.length)) }
        openPaused(pictures(cue(0, 1_000, picture(Color.RED)), cue(1_000, 5_000, broken)))
        waitUntil(player) { drawn().shows(Color.RED) }

        player.seekTo(1_000)

        waitUntil(player) { drawn().isBlank() }
    }

    @Test
    fun aCueWithNoPicturesHidesNothingUnderIt() {
        openPaused(pictures(cue(0, 5_000, picture(Color.RED)), PictureCue(0, 5_000, emptyList())))

        waitUntil(player) { !drawn().isBlank() }

        assertEquals(setOf(Color.RED), drawn().colors())
    }

    // More than one whole 4K picture at once might not fit a small TV's memory.
    @Test
    fun picturesTooLargeToHoldTogetherAreNotAllShown() {
        val whole = picture(Color.RED, x = 0, y = 0, width = 3_840, height = 2_160)
        val more = picture(Color.GREEN, x = 0, y = 0, width = 100, height = 100)
        openPaused(SubtitlePictures(3_840, 2_160, listOf(cue(0, 5_000, whole), cue(0, 5_000, more))))

        waitUntil(player) { !drawn().isBlank() }

        assertEquals(setOf(Color.RED), drawn().colors())
    }

    // The player screen composes again on each change it hears of.
    @Test
    fun theScreenHearsNothingOfEachPicture() {
        open(pictures(*Array(10) { cue(1_000L + it * 100, 1_050L + it * 100, picture(Color.RED)) }))
        waitUntil(player) { player.positionMs() > 900 }
        var heard = 0
        player.setListener { heard++ }

        waitUntil(player) { player.positionMs() > 2_100 }

        assertEquals(0, heard)
    }

    @Test
    fun nothingWakesWhilePaused() {
        openPaused(pictures(cue(0, 1_000, picture(Color.RED)), cue(2_000, 3_000, picture(Color.GREEN))))
        waitUntil(player) { drawn().shows(Color.RED) }

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))

        assertEquals(Duration.ZERO, shadowOf(Looper.getMainLooper()).nextScheduledTaskTime)
        assertTrue(drawn().shows(Color.RED))
    }

    @Test
    fun releaseDropsShownCuesAndPendingWake() {
        // The player beside it has work of its own waiting at first.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        val timeline = PictureTimeline(PlayingFilm()) {}
        timeline.chosen = true
        timeline.pictures = pictures(cue(0, 1_000, picture(Color.RED)), cue(1_000, 2_000, picture(Color.GREEN)))
        waitUntil(player) { timeline.cues.isNotEmpty() }
        assertTrue(shadowOf(Looper.getMainLooper()).nextScheduledTaskTime > Duration.ZERO)

        timeline.release()

        assertTrue(timeline.cues.isEmpty())
        assertEquals(Duration.ZERO, shadowOf(Looper.getMainLooper()).nextScheduledTaskTime)
    }

    private fun assertShowsItsMoments(name: String) {
        val answer = JSONObject(PUBLISHED.resolve("$name/manifest.json").readText())
        val expected = JSONObject(PUBLISHED.resolve("$name/expected-cues.json").readText())
        val pictures = published(name, answer)
        val expectedPictures = expected.getJSONArray("objects").objects().groupBy { it.getInt("cue") }
        val moments = expected.getJSONArray("probes").objects()
        val lengthSeconds = (pictures.cues.last().endMs / 1_000).toInt() + 5
        openPaused(pictures, lengthSeconds)
        val someCue = pictures.cues.first { it.pictures.isNotEmpty() }

        moments.forEach { moment ->
            // From a picture each time, so that a moment with none has one to take away.
            player.seekTo(someCue.startMs)
            waitUntil(player) { !drawn(pictures.canvasWidth, pictures.canvasHeight).isBlank() }

            player.seekTo(moment.getLong("cueClockMs"))

            val shown = moment.getJSONArray("shows").let { shows -> List(shows.length(), shows::getInt) }
            val wanted = shown.flatMap { cue ->
                expectedPictures[cue].orEmpty().map { it to pictures.cues[cue].pictures[it.getInt("object")] }
            }
            waitUntil(player) { drawn(pictures.canvasWidth, pictures.canvasHeight).isExactly(wanted) }
        }
    }

    private fun Drawn.isExactly(wanted: List<Pair<JSONObject, SubtitlePicture>>): Boolean =
        opaquePixels() == wanted.sumOf { (known, _) -> known.getInt("opaquePixels") } &&
            wanted.all { (known, picture) -> pixelsSha256(picture) == known.getString("pixelsSha256") }

    private fun published(name: String, answer: JSONObject): SubtitlePictures {
        val packs = List(answer.getInt("windowCount")) { PUBLISHED.resolve("$name/windows/$it.pack").readBytes() }
        val canvas = answer.getJSONObject("canvas")
        val cues = answer.getJSONArray("cues").objects().map { cue ->
            val pack = packs[cue.getInt("window")]
            PictureCue(cue.getLong("startMs"), cue.getLong("endMs"), cue.getJSONArray("objects").objects().map { it.pictureIn(pack) })
        }
        return SubtitlePictures(canvas.getInt("width"), canvas.getInt("height"), cues)
    }

    private fun JSONObject.pictureIn(pack: ByteArray) = SubtitlePicture(
        x = getInt("x"),
        y = getInt("y"),
        width = getInt("width"),
        height = getInt("height"),
        pack = pack,
        offset = getInt("off"),
        length = getInt("len"),
    )

    private fun JSONArray.objects() = List(length(), ::getJSONObject)

    private fun open(pictures: SubtitlePictures, seconds: Int = 10) {
        player.load(Media(film(wav(seconds)), subtitles = SubtitleChoice.Pictures))
        player.setSubtitlePictures(pictures)
    }

    private fun openPaused(pictures: SubtitlePictures, seconds: Int = 10) {
        open(pictures, seconds)
        player.pause()
        waitUntil(player) { player.state.phase == PlayerPhase.READY }
    }

    private fun film(bytes: ByteArray): String = Uri.fromFile(folder.newFile().also { it.writeBytes(bytes) }).toString()

    private fun drawn(width: Int = WIDTH, height: Int = HEIGHT) = Drawn.of(screen, width, height)

    private fun pictures(vararg cues: PictureCue) = SubtitlePictures(WIDTH, HEIGHT, cues.asList())

    private fun cue(startMs: Long, endMs: Long, picture: SubtitlePicture) = PictureCue(startMs, endMs, listOf(picture))

    private fun picture(color: Int, x: Int = 300, y: Int = 440, width: Int = 360, height: Int = 40): SubtitlePicture {
        val pack = solid(color, width, height, Bitmap.CompressFormat.PNG)
        return SubtitlePicture(x, y, width, height, pack, offset = 0, length = pack.size)
    }
}

// A film ten minutes long, playing at the position and speed the test sets.
private class PlayingFilm(var positionMs: Long = 0L, var speed: Float = 1f) : SimpleBasePlayer(Looper.getMainLooper()) {
    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
        .setPlaylist(listOf(MediaItemData.Builder("film").setDurationUs(600_000_000).build()))
        .setPlaybackState(Player.STATE_READY)
        .setContentPositionMs { positionMs }
        .setPlaybackParameters(PlaybackParameters(speed))
        .setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .build()
}
