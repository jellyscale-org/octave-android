package dev.octave.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.accessibility.CaptioningManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import org.junit.After
import org.junit.Assert.assertEquals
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

private const val WIDTH = 1920
private const val HEIGHT = 1080
private const val HALF = 0.5f

// How far above the foot of what is left uncovered the lines end.
private const val FOOT_GAP = 0.08f

// The rows a line's own room under its letters may take, as a share of the picture's height.
private const val UNDER_LETTERS = 0.03f

// Where subtitle lines sit on the picture while something covers its foot, as the player's bar and panels do.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitlePlaceTest {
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
    fun aHandedInLineEndsAboveWhatIsCoveredAndReturnsToTheFoot() {
        playText("The mast is down.")
        assertEndsAboveTheFootOf(1f)

        player.setSubtitlesCovered(HALF)
        assertEndsAboveTheFootOf(1 - HALF)

        player.setSubtitlesCovered(0f)
        assertEndsAboveTheFootOf(1f)
    }

    @Config(shadows = [PacedAudioTrack::class])
    @Test
    fun aLineInTheFilesOwnTrackEndsAboveWhatIsCovered() {
        playOwnTrack(0)
        assertEndsAboveTheFootOf(1f)

        player.setSubtitlesCovered(HALF)
        assertEndsAboveTheFootOf(1 - HALF)
    }

    @Test
    fun aLineTheTextPlacesNearTheFootEndsAboveWhatIsCovered() {
        playText("The mast is down.", "line:85%")

        player.setSubtitlesCovered(HALF)

        assertTrue("${rows()}", rows().last <= HEIGHT * HALF)
    }

    @Test
    fun aLineTheTextPlacesAtTheTopStaysThere() {
        playText("The mast is down.", "line:10%")
        val before = rows()

        player.setSubtitlesCovered(HALF)

        assertAt(before)
    }

    // Media3 draws a vertical line across the picture, as far up from the foot as its text puts it in from the left.
    @Test
    fun aVerticalLineStaysWhereItIsWhateverIsCovered() {
        playText("The mast is down.", "vertical:rl line:70% position:20%")
        val before = rows()
        assertTrue("$before", before.last <= HEIGHT * 0.3f && before.last >= HEIGHT * (0.3f - UNDER_LETTERS))

        player.setSubtitlesCovered(HALF)

        assertAt(before)
    }

    @Test
    fun linesShownAtOnceStayApartAboveWhatIsCovered() {
        play(text("The mast is down.") + "\n00:00.000 --> 00:09.000\nCut it loose.\n")
        val before = rows()

        player.setSubtitlesCovered(HALF)

        assertEquals(before.count(), rows().count())
        assertTrue("${rows()}", rows().last <= HEIGHT * HALF)
    }

    // The largest caption size and a cover that leaves little room: the lines still start on the screen, whole.
    @Test
    fun largeLinesOverATallCoverStayOnTheScreen() {
        player.setSubtitleLook(SubtitleLook(SubtitleSize.VERY_LARGE, SubtitleStyle.WHITE_ON_BLACK))
        playText("The mast is down.\nCut it loose, and mind the boom.")
        val before = rows()

        player.setSubtitlesCovered(0.72f)

        assertEquals(before.count(), rows().count())
        assertTrue("${rows()}", rows().first >= 0)
    }

    // The most a player bar covers is 48% of the picture, at the largest text with a held seek's bubble over it.
    @Test
    fun threeOfTheLargestLinesFitAboveTheTallestBar() {
        player.setSubtitleLook(SubtitleLook(SubtitleSize.VERY_LARGE, SubtitleStyle.WHITE_ON_BLACK))
        playText("The mast is down.\nCut it loose,\nand mind the boom.")
        val before = rows()

        player.setSubtitlesCovered(0.48f)

        assertEquals(before.count(), rows().count())
        assertTrue("${rows()}", rows().first >= 0 && rows().last <= HEIGHT * 0.52f)
    }

    @Config(shadows = [PacedAudioTrack::class])
    @Test
    fun aStyledTrackKeepsItsPlace() {
        playOwnTrack(2)
        val before = rows()

        player.setSubtitlesCovered(HALF)

        assertEquals(before, rows())
    }

    @OptIn(UnstableApi::class)
    @Test
    fun picturesOfTextKeepTheirPlaceAndSize() {
        val picture = Bitmap.createBitmap(40, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val cue = Cue.Builder().setBitmap(picture).setPosition(0.3f).setPositionAnchor(Cue.ANCHOR_TYPE_START)
            .setLine(0.85f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START)
            .setSize(0.4f).setBitmapHeight(0.1f).build()
        val subtitles = Subtitles(context)
        subtitles.show(screen)
        subtitles.draw(listOf(cue), ownPlaces = false)
        val before = rows()

        subtitles.covered = HALF

        assertEquals(before, rows())
    }

    @Test
    fun aCaptionSizeChangedInTheTvsSettingsAppliesToALineShowing() {
        playText("The mast is down.")
        player.setSubtitlesCovered(HALF)
        val before = rows()

        val captions = shadowOf(context.getSystemService(CaptioningManager::class.java))
        captions.setEnabled(true)
        captions.setFontScale(2f)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("$before ${rows()}", rows().count() > before.count() * 1.5f)
        assertTrue("${rows()}", rows().last <= HEIGHT * HALF)
    }

    @Test
    fun reportsTextBoundsMatchingDrawnPixelsAndClearsWhenRemoved() {
        val reported = mutableListOf<List<SubtitleTextBounds>>()
        player.setSubtitleTextBoundsListener { reported += it }
        playText("The mast is down.\nCut it loose, and mind the boom.")
        val uncoveredRows = rows()
        val uncoveredBounds = reported.last()
        assertEquals(1, uncoveredBounds.size)
        assertBoundsMatchRows(uncoveredBounds.single(), uncoveredRows)

        player.setSubtitlesCovered(HALF)
        val raisedRows = rows()
        val raisedBounds = reported.last()
        assertEquals(1, raisedBounds.size)
        assertBoundsMatchRows(raisedBounds.single(), raisedRows)

        player.setSubtitleText(null)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("expected empty bounds when text is cleared, got ${reported.last()}", reported.last().isEmpty())
    }

    @Test
    fun tallRaisedTextBoundsMatchDrawnRowsAboveTheScreenTop() {
        val reported = mutableListOf<List<SubtitleTextBounds>>()
        player.setSubtitleTextBoundsListener { reported += it }
        player.setSubtitleLook(SubtitleLook(SubtitleSize.VERY_LARGE, SubtitleStyle.WHITE_ON_BLACK))
        playText("The mast is down.\nCut it loose,\nand mind the boom.\nHold fast.")
        player.setSubtitlesCovered(0.72f)
        val drawn = rows()
        val bounds = reported.last()
        assertEquals(1, bounds.size)
        assertBoundsMatchRows(bounds.single(), drawn)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun pictureSubtitlesReportNoTextBounds() {
        val picture = Bitmap.createBitmap(40, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val cue = Cue.Builder().setBitmap(picture).setPosition(0.3f).setPositionAnchor(Cue.ANCHOR_TYPE_START)
            .setLine(0.85f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START)
            .setSize(0.4f).setBitmapHeight(0.1f).build()
        val subtitles = Subtitles(context)
        var reported: List<SubtitleTextBounds> = listOf(SubtitleTextBounds(0f, 0f, 1f, 1f))
        subtitles.onTextBounds = { reported = it }
        subtitles.show(screen)
        subtitles.draw(listOf(cue), ownPlaces = false)
        assertTrue("expected picture cue to be drawn", !rows().isEmpty())
        assertTrue("expected no text bounds for picture cue, got $reported", reported.isEmpty())
    }

    private fun assertBoundsMatchRows(bounds: SubtitleTextBounds, drawn: IntRange) {
        val topPx = bounds.top * HEIGHT
        val bottomPx = bounds.bottom * HEIGHT
        // StaticLayout includes font ascent/descent padding; drawn ink sits inside or within a couple pixels.
        assertTrue("top $topPx vs drawn first ${drawn.first}", topPx <= drawn.first + 2f && topPx >= drawn.first - 30f)
        assertTrue("bottom $bottomPx vs drawn last ${drawn.last}", bottomPx >= drawn.last - 2f && bottomPx <= drawn.last + 30f)
    }

    private fun text(words: String, settings: String = "") = "WEBVTT\n\n00:00.000 --> 00:09.000 $settings\n$words\n"

    private fun playText(words: String, settings: String = "") = play(text(words, settings))

    private fun play(text: String) {
        player.load(Media(film(wav(10)), subtitles = SubtitleChoice.Text))
        player.setSubtitleText(readSubtitleText(text))
        player.pause()
        waitUntil(player) { !rows().isEmpty() }
    }

    // The film's own subtitles: English and French as plain text, then a styled track.
    private fun playOwnTrack(place: Int) {
        player.load(Media(film(checkNotNull(javaClass.getResource("/choices.mkv")).readBytes())))
        // A playing film can end before its line is drawn, and its only line is gone once it has.
        player.pause()
        waitUntil(player) { player.state.subtitleTracks.size > place }
        player.selectSubtitles(SubtitleChoice.Track(player.state.subtitleTracks[place].id))
        waitUntil(player) { !rows().isEmpty() }
    }

    private fun film(bytes: ByteArray): String = Uri.fromFile(folder.newFile().also { it.writeBytes(bytes) }).toString()

    // The lines' foot is the usual gap above the foot of the picture's upper `share`.
    private fun assertEndsAboveTheFootOf(share: Float) {
        val foot = HEIGHT * share * (1 - FOOT_GAP)
        val ends = rows().last
        assertTrue("$ends for $foot", ends <= foot && ends >= foot - HEIGHT * UNDER_LETTERS)
    }

    // Rounding to whole pixels aside.
    private fun assertAt(place: IntRange) {
        assertEquals(place.first.toFloat(), rows().first.toFloat(), 1f)
        assertEquals(place.last.toFloat(), rows().last.toFloat(), 1f)
    }

    // From the first to the last row of the picture with anything drawn in it.
    private fun rows(): IntRange {
        screen.measure(
            View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY),
        )
        screen.layout(0, 0, WIDTH, HEIGHT)
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        screen.draw(Canvas(bitmap))
        val pixels = IntArray(WIDTH * HEIGHT)
        bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        val drawn = pixels.indices.filter { Color.alpha(pixels[it]) > 0 }
        if (drawn.isEmpty()) return IntRange.EMPTY
        return drawn.first() / WIDTH..drawn.last() / WIDTH
    }
}
