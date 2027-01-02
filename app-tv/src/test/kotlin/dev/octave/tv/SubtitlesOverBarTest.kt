package dev.octave.tv

import android.graphics.Color
import android.provider.Settings
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import dev.octave.player.PlayerPhase
import dev.octave.player.SubtitleTextBounds
import dev.octave.player.SubtitleTrack
import dev.octave.tv.player.Players
import dev.octave.tv.player.ShownSpeed
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FILM = "The Long Quiet"
private const val PLACE_MS = 45_900L

// The place's time is read this often, and the bar hides after this long.
private const val POSITION_MS = 300L
private const val BAR_MS = 5_000L

// Frames enough for the lines to go up or come down, and for the film to open through the O.
private const val MOVE_FRAMES = 24
private const val THROUGH_THE_O_MS = 2_500L

// The lines' height is a share of the picture; a pixel's part of it is no difference.
private const val SAME = 0.001f

// The room the subtitles are told to end above while the player bar shows, as a viewer would see the lines: they go up
// with the bar, come down once it is gone, and are never under it. The Player library places the lines in that room.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SubtitlesOverBarTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        setMotion(1f)
        restoreTheClock()
    }

    private fun setMotion(scale: Float) = compose.runOnUiThread {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }

    // The film plays on past its opening, with English subtitles on.
    private fun playTheFilm(track: (SubtitleTrack) -> SubtitleTrack = { it }) {
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(THROUGH_THE_O_MS)
        compose.runOnUiThread {
            player.position = PLACE_MS
            val tracks = player.state.subtitleTracks
            player.publish(player.state.copy(subtitleTracks = listOf(track(tracks.first()).copy(selected = true)) + tracks.drop(1)))
        }
        compose.mainClock.advanceTimeBy(POSITION_MS)
        compose.waitForIdle()
    }

    private fun barShows() = compose.onAllNodes(hasText(FILM)).fetchSemanticsNodes().isNotEmpty()

    private fun titleTop() = compose.onNode(hasText(FILM)).fetchSemanticsNode().boundsInRoot.top

    // The picture stands in the middle of the 1080 px screen, as wide as it.
    private fun pictureHeight() = minOf(1080f, 1920f / checkNotNull(player.state.pictureAspectRatio))

    // How far down the screen the room for the lines reaches.
    private fun linesEnd() = 540f + pictureHeight() / 2 - player.subtitlesCovered * pictureHeight()

    private fun assertLinesClearTheBar() {
        assertTrue("${linesEnd()} against the title at ${titleTop()}", linesEnd() <= titleTop())
        assertTrue("the lines went further up than the bar: ${linesEnd()}", linesEnd() > titleTop() - 100f)
    }

    // What the lines are told in each frame drawn, and whether the bar was on screen in it.
    private class Told(val covered: Float, val bar: Boolean)

    private fun watchLines(frames: Int = MOVE_FRAMES): List<Told> {
        compose.mainClock.autoAdvance = false
        return List(frames) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            Told(player.subtitlesCovered, barShows())
        }
    }

    private fun List<Told>.assertRises() {
        val heights = map { it.covered }
        assertEquals("they turned back on the way up: $heights", heights.sorted(), heights)
        assertTrue("they did not ease: $heights", heights.distinct().size > 4)
    }

    private fun List<Told>.assertFallsOnceTheBarIsGone() {
        val heights = map { it.covered }
        assertEquals("they turned back on the way down: $heights", heights.sortedDescending(), heights)
        assertTrue("they did not ease: $heights", heights.distinct().size > 4)
        assertEquals("they moved under a bar still drawn", 1, filter { it.bar }.map { it.covered }.distinct().size)
        assertEquals(0f, last().covered)
    }

    // Down shows the bar and the lines ease up clear of it, in step from its first frames; five quiet seconds later the
    // bar goes and only then do they ease back down.
    @Test
    fun theLinesGoUpWithTheBarAndComeDownOnceItIsGone() {
        playTheFilm()
        assertEquals(0f, player.subtitlesCovered)

        compose.pressUndrawn(KEYCODE_DPAD_DOWN)
        val up = watchLines()
        up.assertRises()
        assertTrue("they waited after the bar came", up.take(4).any { it.covered > 0f })
        assertLinesClearTheBar()
        val raised = player.subtitlesCovered

        compose.mainClock.advanceTimeBy(BAR_MS - (MOVE_FRAMES + 6) * 16L)
        assertEquals(raised, player.subtitlesCovered)
        watchLines(2 * MOVE_FRAMES).assertFallsOnceTheBarIsGone()
    }

    // A screen reader is told nothing of what lies wholly under something else. The subtitles lie over the whole picture,
    // and over the bar while it shows, so they must not count as covering either.
    @Test
    fun aScreenReaderStillFindsThePictureAndTheBarUnderTheSubtitles() {
        playTheFilm()
        assertFocusIsToldOf(FILM)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusIsToldOf("Subtitles and audio")
        compose.press(KEYCODE_DPAD_UP)
        assertFocusIsToldOf("Timeline")
    }

    private fun assertFocusIsToldOf(name: String) {
        assertEquals(name, compose.focusedName())
        assertTrue("$name has focus, and Android is not told", compose.findsFocusInTheTree())
    }

    // With reduced motion the lines are at their new height at once, both ways.
    @Test
    fun withReducedMotionTheLinesMoveAtOnce() {
        setMotion(0f)
        playTheFilm()

        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        val up = watchLines().map { it.covered }.distinct()
        assertLinesClearTheBar()
        val raised = player.subtitlesCovered
        // The bar is laid out without its buttons for its first frame, so its height comes in two steps, never eased.
        assertTrue("$up", up == up.sorted() && (up - listOf(0f, raised)).size <= 1)
        compose.mainClock.autoAdvance = true
        compose.press(KEYCODE_DPAD_CENTER)
        compose.pressUndrawn(KEYCODE_BACK)
        val heights = watchLines().map { it.covered }.distinct()

        assertTrue("$heights", (heights - listOf(raised, 0f)).isEmpty())
        assertEquals(0f, heights.last())
    }

    // Paused, the lines stay clear for as long as the bar does.
    @Test
    fun pausedTheLinesStayClearOfTheBar() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.mainClock.advanceTimeBy(3 * BAR_MS)
        assertTrue(barShows())
        assertLinesClearTheBar()
    }

    // A skip on the picture keeps the bar hidden and never lifts the subtitles.
    @Test
    fun aSkipLiftsTheLinesOnlyClearOfTheTimeline() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(0f, player.subtitlesCovered, 0.001f)

        compose.press(KEYCODE_DPAD_DOWN)
        assertLinesClearTheBar()
        assertTrue(player.subtitlesCovered > 0f)
    }

    // The bubble over a held seek's marker stands above the bar's own top at the largest text; the lines clear it too.
    @Test
    @Config(fontScale = 2f)
    fun aHeldSeeksBubbleIsClearOfTheLinesAtTheLargestText() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_UP)
        val held = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 50)
        held.keep(1_500)

        val bubble = compose.onNode(SemanticsMatcher.keyIsDefined(ShownSpeed)).fetchSemanticsNode().boundsInRoot
        assertTrue("${linesEnd()} against $bubble", linesEnd() <= bubble.top + 1)
        held.release()
    }

    // "Resumed at" makes the bar taller for a first hold, and is gone by the second. The second takes the lines clear of
    // its own bubble and no further, not even for a frame.
    @Test
    @Config(fontScale = 2f)
    fun aSecondHoldAfterTheBarHasChangedHeightClearsItsOwnBubble() {
        setMotion(0f)
        playTheFilm()
        failAndTryAgain()
        holdRight()
        compose.mainClock.autoAdvance = true
        compose.press(KEYCODE_BACK)
        compose.mainClock.advanceTimeBy(BAR_MS)
        assertEquals(0f, player.subtitlesCovered)

        val heights = holdRight()

        assertEquals("$heights", heights.sorted(), heights)
    }

    // What the lines are told in each frame of a hold on the timeline that ends just under its bubble.
    private fun holdRight(): List<Float> {
        compose.press(KEYCODE_DPAD_UP)
        val held = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 50)
        compose.mainClock.autoAdvance = false
        val heights = List(60) {
            held.keep(16)
            player.subtitlesCovered
        }
        val bubble = compose.onNode(SemanticsMatcher.keyIsDefined(ShownSpeed)).fetchSemanticsNode().boundsInRoot
        assertEquals(bubble.top, linesEnd(), 1f)
        held.release()
        return heights
    }

    // At the largest text the bar is taller, and so are the lines above it.
    @Test
    @Config(fontScale = 2f)
    fun theLinesClearTheTallerBarAtTheLargestText() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        assertLinesClearTheBar()
    }

    // A film wider than the screen stands in the middle of it, so the bar covers less of its picture.
    @Test
    fun theLinesOfAWideFilmClearTheBar() {
        playTheFilm()
        compose.runOnUiThread { player.publish(player.state.copy(pictureAspectRatio = 2.39f)) }
        compose.press(KEYCODE_DPAD_DOWN)
        assertLinesClearTheBar()
    }

    // Try again picks the film up where it failed: a new player, whose bar says "Resumed at" and is taller for it.
    @Test
    fun theLinesClearTheBarThatSaysWhereTheFilmResumed() {
        playTheFilm()
        failAndTryAgain()
        assertLinesClearTheBar()
    }

    private fun failAndTryAgain() {
        compose.runOnUiThread { player.fail() }
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(2, players.size)
        compose.mainClock.advanceTimeBy(THROUGH_THE_O_MS)
        compose.waitForIdle()
        compose.onNode(hasText("Resumed at", substring = true)).assertExists()
    }

    // Subtitles and audio takes the lines to its own top at once, and Back brings them straight to the bar's height,
    // never down in between. How it plays does the same.
    @Test
    fun aPanelAndTheBarHandTheLinesStraightToEachOther() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        val overTheBar = player.subtitlesCovered

        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        assertHandedStraight(overTheBar, 0.5f)
        compose.pressUndrawn(KEYCODE_BACK)
        assertHandedStraight(0.5f, overTheBar)

        compose.mainClock.autoAdvance = true
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        val overThePanel = player.subtitlesCovered
        compose.pressUndrawn(KEYCODE_BACK)
        assertHandedStraight(overThePanel, overTheBar)
    }

    private fun assertHandedStraight(from: Float, to: Float) {
        val heights = watchLines().map { it.covered }.distinct()
        assertTrue("$heights, from $from to $to", (heights - listOf(from, to)).isEmpty())
        assertEquals(to, heights.last(), SAME)
    }

    // The bar hidden and called straight back: the lines turn round where they are, with no jump to either end.
    @Test
    fun theBarComingStraightBackTurnsTheLinesRoundWhereTheyAre() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        val raised = player.subtitlesCovered

        compose.pressUndrawn(KEYCODE_BACK)
        val lowest = watchLines(frames = 6).last().covered
        assertTrue("$lowest", lowest > 0f && lowest < raised)
        compose.pressUndrawn(KEYCODE_DPAD_DOWN)
        val back = watchLines()

        assertEquals(raised, back.last().covered, SAME)
        assertTrue("${back.map { it.covered }}", back.all { it.covered > lowest - raised / 4 })
        assertTrue("they jumped", back.first().covered < raised)
    }

    // Back from another app the bar shows, paused, and a new player opens under it: its lines start clear of the bar.
    @Test
    fun aNewPlayerUnderTheBarStartsWithItsLinesClear() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        val raised = player.subtitlesCovered

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        assertEquals(2, players.size)
        assertEquals(raised, player.subtitlesCovered)
        assertTrue(watchLines().all { it.covered == raised })
    }

    // A film that can't play has no bar and so nothing to clear.
    @Test
    fun aFilmThatCantPlayLeavesNothingToClear() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        val failed = player
        compose.runOnUiThread { failed.fail() }
        compose.waitForIdle()
        assertEquals(0f, failed.subtitlesCovered)
    }

    // The film waits with the bar on screen: the O stands in the middle of the whole picture, as it does with no bar.
    @Test
    fun theOStaysWhereItIsWhenTheBarShows() {
        playTheFilm()
        compose.runOnUiThread { player.publish(player.state.copy(phase = PlayerPhase.BUFFERING)) }
        compose.mainClock.advanceTimeBy(1_500)
        val alone = theO()

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(500)
        assertTrue(barShows())
        assertEquals(alone, theO())
    }

    // A two-line raised subtitle comes within 8 px of the O during a wait: the O jumps at once at full size to the
    // middle of the clear picture above it and stays there until the wait ends.
    @Test
    fun theOMovesAboveARaisedTwoLineSubtitleAtFullSizeAndStaysUntilTheWaitEnds() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val lineTopPx = 560f
        compose.runOnUiThread {
            player.showTextBounds(listOf(SubtitleTextBounds(0.25f, lineTopPx / 1080f, 0.75f, 720f / 1080f)))
            player.publish(player.state.copy(phase = PlayerPhase.BUFFERING))
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()

        val moved = theO()
        assertEquals("the O keeps its full height", 104f, moved.height, 0.5f)
        assertEquals("the O centers in the clear picture above the line", lineTopPx / 2f, moved.center.y, 1f)

        // Subtitle clears while the wait continues: the O stays where it moved.
        compose.runOnUiThread { player.showTextBounds(emptyList()) }
        compose.waitForIdle()
        assertEquals(moved, theO())

        // The wait ends, then a new wait starts without a nearby line: the O returns to the middle.
        compose.runOnUiThread { player.ready() }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnUiThread { player.buffer() }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        assertEquals(540f, theO().center.y, 1f)
    }

    // A very tall raised subtitle while a panel is open clamps the O 8 px from the top, and draws the line in front.
    @Test
    fun aVeryTallRaisedSubtitleOverAPanelKeepsTheOEightPxFromTopWithTheLineInFront() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        paintTheSubtitles()
        compose.runOnUiThread {
            player.showTextBounds(listOf(SubtitleTextBounds(0.25f, 40f / 1080f, 0.75f, 490f / 1080f)))
            player.buffer()
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()

        val o = theO()
        assertEquals("the O keeps 8 px from the top", 8f, o.top, 0.5f)
        assertEquals("the O keeps its full height", 104f, o.height, 0.5f)
        assertEquals("the subtitle line draws in front of the O", Color.GREEN, compose.screen().getPixel(960, 80))
    }

    private fun theO(): Rect =
        compose.onNode(hasContentDescription("Loading…")).fetchSemanticsNode().boundsInRoot

    // Plain lines are drawn over the bar's scrim, never dimmed by it. A picture track and one with a style of its own keep
    // their place, so the bar is drawn over them.
    @Test
    fun plainLinesAreDrawnOverTheScrimAndOthersUnderIt() {
        playTheFilm()
        paintTheSubtitles()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(Color.GREEN, overTheScrim())

        listOf<(SubtitleTrack) -> SubtitleTrack>({ it.copy(isPictures = true) }, { it.copy(hasOwnStyle = true) }).forEach { kind ->
            compose.runOnUiThread {
                val tracks = player.state.subtitleTracks
                val plain = tracks.first().copy(isPictures = false, hasOwnStyle = false)
                player.publish(player.state.copy(subtitleTracks = listOf(kind(plain)) + tracks.drop(1)))
            }
            assertNotEquals(Color.GREEN, overTheScrim())
        }
    }

    // While the film opens nothing is drawn over the O and its black, not even subtitles with the bar called up.
    @Test
    fun theOpeningsBlackCoversTheLinesWithTheBarUp() {
        compose.assertFocused("Play")
        Players.make = { _, _ -> FakePlayer(firstFrameLater = true).also { players += it } }
        compose.press(KEYCODE_DPAD_CENTER)
        paintTheSubtitles()
        compose.press(KEYCODE_DPAD_DOWN)
        assertNotEquals(Color.GREEN, compose.screen().getPixel(960, 100))
    }

    private fun paintTheSubtitles() = compose.runOnUiThread {
        val container = checkNotNull(player.subtitlesOn)
        container.addView(View(container.context).apply { setBackgroundColor(Color.GREEN) })
    }

    // A place on the bar's solid ground, left of its words.
    private fun overTheScrim(): Int = compose.screen().getPixel(20, 1000)
}
