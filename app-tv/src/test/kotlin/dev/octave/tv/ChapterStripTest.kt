package dev.octave.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.playback.FilmChapter
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayRequest
import dev.octave.tv.player.PlaySource
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.player.PlayerScreen
import dev.octave.tv.player.Players
import dev.octave.tv.player.TestFilm
import dev.octave.tv.ui.theme.DeviceOctaveTheme
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val CHAPTER_MS = 7_000L
private const val BAR_HIDES_MS = 5_000L

// Twelve chapters, seven seconds each. The third has no name.
private val CHAPTERS = List(12) { at ->
    FilmChapter(at * CHAPTER_MS, name = "Part ${at + 1}".takeIf { at != 2 }, picture = "picture-$at")
}

// A film's chapters in the player: the button that opens them, the remote among them, and the jumps.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ChapterStripTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val player = FakePlayer()
    private val controls = PlayerControls(0L, Locale.ENGLISH, "Unknown") { 10_000L }
    private val pictures = PictureSource { Fetched.Bytes(thinPng(640, 360)) }
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    // Partway through the fifth chapter.
    @Before
    fun playTheFilm() {
        drawPicturesInStep()
        Players.make = { _, _ -> player }
        Players.linkContext = Dispatchers.Main
        controls.chapters = CHAPTERS
        val film = PlaySource.Bundled(TestFilm("test-films/test-film.mkv", FILM_MS))
        compose.setContent {
            DeviceOctaveTheme {
                CompositionLocalProvider(LocalPictureSource provides pictures) {
                    PlayerScreen(
                        PlayRequest(title = "Storm Signal", kind = KIND_FILM, source = film, startMs = 0L),
                        controls,
                        onLeave = {},
                        onBackToTitle = { _, _ -> },
                        onPlayNext = {},
                    )
                }
            }
        }
        playsAt(30_000L)
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restorePictureDispatchers()
    }

    private fun playsAt(ms: Long) {
        player.position = ms
        pass(300L)
    }

    private fun pass(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        compose.runOnIdle { controls.press(key) }
        compose.waitForIdle()
    }

    private fun openTheChapters() {
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        assertEquals("Chapters", compose.focusedName())
        press(Key.DirectionCenter)
    }

    private fun numbered(tile: Int) =
        compose.onAllNodes(hasText("$tile"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theStripOpensOnTheChapterPlayingAndGoesToTheLastOneChosen() {
        openTheChapters()
        assertEquals("Part 5, 28 seconds, Playing, 5 of 12", compose.focusedName())

        press(Key.DirectionLeft, times = 2)
        assertEquals("Chapter 3, 14 seconds, 3 of 12", compose.focusedName())
        compose.runOnIdle { player.buffer() }
        press(Key.DirectionCenter)
        assertEquals("Chapter 3, 14 seconds, Playing, 3 of 12", compose.focusedName())
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        compose.runOnIdle { player.ready() }

        assertEquals(3 * CHAPTER_MS, player.position)
        assertEquals("Part 4, 21 seconds, Playing, 4 of 12", compose.focusedName())
    }

    @Test
    fun aJumpKeepsThePauseTheSoundAndTheSubtitles() {
        press(Key.DirectionCenter)
        press(Key.DirectionDown, times = 2)
        press(Key.DirectionRight, times = 2)
        assertEquals("Chapters", compose.focusedName())
        press(Key.DirectionCenter)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)

        assertEquals(5 * CHAPTER_MS, player.position)
        assertFalse(player.state.playWhenReady)
        assertEquals(emptyList<Any>(), player.audioChoices + player.subtitleChoices)
        // Paused, the strip waits for the viewer.
        pass(2 * BAR_HIDES_MS)
        assertEquals("Part 6, 35 seconds, Playing, 6 of 12", compose.focusedName())
    }

    @Test
    fun selectHeldFromTheButtonOnOpensTheStripAndPlaysNothing() {
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        val seeks = player.seeks
        compose.runOnIdle { (0..5).forEach { controls.keyDown(Key.DirectionCenter, repeats = it, atMs = it * 50L) } }
        compose.waitForIdle()

        assertEquals("Part 5, 28 seconds, Playing, 5 of 12", compose.focusedName())
        assertEquals(seeks, player.seeks)
    }

    // The presses come faster than the strip moves.
    @Test
    fun rightHeldGoesToTheLastChapterWithFocusAlwaysOnScreen() {
        openTheChapters()
        compose.mainClock.autoAdvance = false
        repeat(9) { step ->
            compose.runOnUiThread { controls.keyDown(Key.DirectionRight, repeats = step, atMs = step * 50L) }
            compose.mainClock.advanceTimeBy(48L)
            val at = (6 + step).coerceAtMost(12)
            val focused = compose.onNode(isFocused()).fetchSemanticsNode()
            assertTrue("$at: ${compose.focusedName()}", compose.focusedName().endsWith("$at of 12"))
            assertEquals("$at is whole", 320f, focused.boundsInRoot.width, 1f)
        }
    }

    @Test
    fun backReturnsToTheChaptersButtonAndUpAndDownDoNothing() {
        openTheChapters()
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        assertEquals("Part 5, 28 seconds, Playing, 5 of 12", compose.focusedName())

        compose.runOnIdle { assertTrue(controls.back()) }
        assertEquals("Chapters", compose.focusedName())
    }

    @Test
    fun playingTheStripHidesFiveSecondsAfterTheLastPressAndTheBarOpensOnItsButtons() {
        openTheChapters()
        pass(BAR_HIDES_MS - 500)
        press(Key.DirectionRight)
        pass(BAR_HIDES_MS - 500)
        assertEquals("Part 6, 35 seconds, 6 of 12", compose.focusedName())
        pass(1_000)
        assertFalse(compose.focusedName().startsWith("Part"))

        press(Key.DirectionDown)
        assertEquals("Subtitles and audio", compose.focusedName())
    }

    // As when the server moves the film to another version.
    @Test
    fun aVersionWithOneChapterClosesTheStripAndHasNoButton() {
        openTheChapters()
        compose.runOnIdle { controls.chapters = CHAPTERS.take(1) }
        compose.waitForIdle()

        assertEquals("Subtitles and audio", compose.focusedName())
        press(Key.DirectionRight)
        assertEquals("How it plays", compose.focusedName())
    }

    @Test
    fun aPictureThatComesLateTakesItsNumbersPlace() {
        openTheChapters()
        assertTrue(numbered(5) && numbered(6))

        compose.runOnIdle { controls.chapterStrip.downloaded = setOf("picture-4") }
        compose.waitUntil(TIMEOUT) { !numbered(5) }

        assertTrue(numbered(6))
        assertEquals("Part 5, 28 seconds, Playing, 5 of 12", compose.focusedName())
    }

    @Test
    fun theSubtitlesRiseAboveTheStrip() {
        openTheChapters()
        pass(1_000)
        val pictures = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot.top
        assertTrue("${player.subtitlesCovered}", player.subtitlesCovered > 1f - pictures / 1080f)
    }
}
