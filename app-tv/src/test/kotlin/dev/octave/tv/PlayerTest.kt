package dev.octave.tv

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
import android.view.KeyEvent.KEYCODE_MEDIA_REWIND
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.player.SubtitleChoice
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.player.LoadedShare
import dev.octave.tv.player.Players
import dev.octave.tv.title.PageColor
import dev.octave.tv.title.ShownColor
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.nameColour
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
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

private const val FILM = "The Long Quiet"

// The film's poster, whose color the band takes, and the app's own pictures, told apart from a server's by no server.
private const val NINE_WINTERS_POSTER = "p-nine-winters.webp"
private const val APP_PICTURES = ""

// A sample film with no picture at all, whose color comes from its name.
private const val NO_PICTURE_FILM = "Rust Valley Lullaby"

private const val HIGH_TEXT_CONTRAST = "high_text_contrast_enabled"

// Where each track row in Subtitles and audio is laid out.
private fun AndroidComposeTestRule<*, *>.trackRowBounds(): List<Rect> =
    onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        .fetchSemanticsNodes()
        .map { it.boundsInRoot }

// Where each of the bar's buttons is laid out.
private fun AndroidComposeTestRule<*, *>.buttonBounds(): List<Rect> =
    listOf("Play", "Subtitles and audio", "How it plays")
        .map { onNode(hasContentDescription(it)).fetchSemanticsNode().boundsInRoot }

// How much of the film the timeline shows loaded.
private fun AndroidComposeTestRule<*, *>.loadedShare(): Float =
    onNode(SemanticsMatcher.keyIsDefined(LoadedShare)).fetchSemanticsNode().config[LoadedShare]

// Whether the words shown end cut, with an ellipsis or lines that don't fit.
private fun AndroidComposeTestRule<*, *>.isCut(words: String): Boolean {
    val node = onNode(hasText(words), useUnmergedTree = true).fetchSemanticsNode()
    val layouts = mutableListOf<TextLayoutResult>()
    node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    val layout = layouts.single()
    return layout.hasVisualOverflow || layout.isLineEllipsized(layout.lineCount - 1)
}

// Where the film has played on to before each test's keys, 51% of the way through the test film.
private const val PLACE_MS = 45_900L

// The player with the remote. The Long Quiet, played from the start by Home's Play, plays the debug build's test film;
// the Player library stands behind its interface, as a player that plays at once.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class PlayerTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        // The film's link is read in step with the screen, so the player opens once the press is handled.
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        setHighTextContrast(false)
        restoreTheClock()
    }

    private fun setHighTextContrast(enabled: Boolean) {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Secure.putInt(resolver, HIGH_TEXT_CONTRAST, if (enabled) 1 else 0)
        ShadowLooper.idleMainLooper()
    }

    // The color the player shows its band, its sheets and its menus on, and how far in it has come.
    private fun shownColor(): ShownColor? = compose
        .onNode(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
        .fetchSemanticsNode()
        .config
        .getOrNull(PageColor)

    // Home's Play plays the lead from its start; the film then plays on to `PLACE_MS`.
    private fun playTheFilm() {
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.position = PLACE_MS }
        compose.mainClock.advanceTimeBy(POSITION_MS)
        compose.waitForIdle()
    }

    // Played from Home, the film starts at its start, with no resumed bar, and plays.
    @Test
    fun playStartsAtTheStart() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        assertEquals(0L, player.media?.startPositionMs)
        assertTrue(player.state.isPlaying)
        compose.onNode(hasText("Resumed at", substring = true)).assertDoesNotExist()
        // Nothing has focus that shows: every key acts directly.
        assertEquals(FILM, compose.focusedName())
    }

    // Paused, the band shows on the timeline, not on Play, so Left and Right choose a new place at once.
    @Test
    fun selectPausesAndShowsTheBandOnTheTimelineAndSelectPlaysAgain() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_CENTER)
        assertFalse(player.state.playWhenReady)
        assertEquals("Timeline", compose.focusedName())
        compose.assertRingAroundControl()

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(player.state.playWhenReady)
        assertEquals("Timeline", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Pause", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }

    @Test
    fun leftAndRightSkipTenSecondsAndKeepPlayingWithNothingFocused() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(PLACE_MS + 20_000, player.position)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(PLACE_MS + 10_000, player.position)
        assertTrue(player.state.isPlaying)
        assertEquals(FILM, compose.focusedName())
        compose.onNode(hasText("10")).assertIsDisplayed()
        compose.onNode(hasContentDescription("Timeline")).assertDoesNotExist()
    }

    // Down, Select, Down, Select: four presses, the list opening on Off, the subtitle in use.
    @Test
    fun englishSubtitlesTurnOnInFourPresses() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Off", compose.focusedName())
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("English", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(listOf<SubtitleChoice>(SubtitleChoice.Track("3")), player.subtitleChoices)
        // It applies at once and stays open on the row chosen, with nothing paused.
        assertEquals("English", compose.focusedName())
        assertTrue(player.state.isPlaying)
    }

    // Subtitles and audio rises over the lower half only, so the upper half of the picture stays clear, and the
    // subtitles end above it while it is open; closed, they end above the bar it leaves.
    @Test
    fun subtitlesAndAudioLeavesTheUpperHalfClearWithTheSubtitlesAboveIt() {
        playTheFilm()
        val bare = compose.screen().upperHalf()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        assertTrue("something is drawn over the upper half", bare.contentEquals(compose.screen().upperHalf()))

        val subtitlesEnd = compose.screen().height * (1 - player.subtitlesCovered)
        assertTrue(subtitlesEnd <= compose.screen().height / 2)
        val heading = compose.onNode(hasText("Subtitles and audio")).fetchSemanticsNode().boundsInRoot
        (compose.trackRowBounds() + heading).forEach { bounds -> assertTrue("$bounds", bounds.top >= subtitlesEnd) }

        compose.press(KEYCODE_BACK)
        assertEquals("Subtitles and audio", compose.focusedName())
        val overTheBar = compose.screen().height * (1 - player.subtitlesCovered)
        assertTrue(overTheBar > subtitlesEnd)
        assertTrue(overTheBar <= compose.onNode(hasText(FILM)).fetchSemanticsNode().boundsInRoot.top)
    }

    // Off stays first, then the tracks read in order by name, whatever order the player gives them.
    @Test
    fun subtitleTracksListAlphabeticallyByName() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        listOf("Off", "English", "English (signs and foreign words only)", "French").forEach { name ->
            assertEquals(name, compose.focusedName())
            compose.press(KEYCODE_DPAD_DOWN)
        }
    }

    @Test
    fun rightReachesAudioOnTheTrackInUseAndBackClosesUnchanged() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("English (signs and foreign words only)", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("English", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("French", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Off", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("2"), player.audioChoices)
        assertEquals("French", compose.focusedName())

        compose.press(KEYCODE_BACK)
        assertEquals("Subtitles and audio", compose.focusedName())
        assertEquals(listOf("2"), player.audioChoices)
        assertTrue(player.subtitleChoices.isEmpty())
    }

    // A long name, here the third subtitle's, takes the same room as a short one, so focus moving along and across
    // the lists moves nothing.
    @Test
    fun nothingInSubtitlesAndAudioMovesAsFocusMoves() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 2)
        assertEquals("English (signs and foreign words only)", compose.focusedName())
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_RIGHT, times = 1)
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 1)
        assertEquals("French", compose.focusedName())
    }

    // Each row keeps room for the check, so the check arriving on a long name moves nothing in the lists. At 105% the
    // long name fits one line until the check takes its room, and two lines are taller than a row.
    @Test
    @Config(fontScale = 1.05f)
    fun choosingALongNameMovesNothing() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        val before = compose.trackRowBounds()

        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("English (signs and foreign words only)", compose.focusedName())
        assertEquals(before, compose.trackRowBounds())
    }

    // The name under a focused button is the bar's lowest line, and the tallest text pushes it no lower than the safe area.
    @Test
    @Config(fontScale = 2f)
    fun theNamesUnderTheBarsButtonsStayInsideTheSafeAreaAtLargeText() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)

        listOf("Subtitles and audio", "How it plays").forEach { name ->
            assertEquals(name, compose.focusedName())
            val shown = compose.onNode(hasText(name)).fetchSemanticsNode()
            assertTrue("$name at ${shown.boundsInRoot}", shown.boundsInRoot.bottom <= SAFE_FOOT)
            assertEquals("$name is cut", shown.size.height.toFloat(), shown.boundsInRoot.height)
            compose.press(KEYCODE_DPAD_RIGHT)
        }
    }

    // At large text a long track name is never cut: its row grows to hold it.
    @Test
    @Config(fontScale = 2f)
    fun aLongTrackNameIsWholeAtLargeText() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        assertEquals("English (signs and foreign words only)", compose.focusedName())
        assertFalse(compose.isCut("English (signs and foreign words only)"))
        compose.assertRingAroundControl()
    }

    // On the timeline a press of Left or Right skips at once, and the film plays on.
    @Test
    fun aPressOnTheTimelineSkipsAtOnce() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Timeline", compose.focusedName())
        compose.assertRingAroundControl()
        val held = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 0)
        held.keep(100)
        compose.onNode(hasText("+0:10")).assertDoesNotExist()
        held.release()
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }

        assertEquals(PLACE_MS + 30_000, player.position)
        assertEquals(3, player.seeks)
        assertTrue(player.state.isPlaying)
        compose.onNode(hasText("1:15")).assertIsDisplayed()
    }

    // Held on the timeline, the picture holds its frame while the marker moves on, by 10 s a second on a film this
    // short. The bubble shows where and how far; the times stay at the playing place. Only the release seeks, once, and
    // the film plays on.
    @Test
    fun holdingRightMovesTheMarkerOnAndSeeksOnceOnRelease() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_UP)

        val held = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 50)
        held.keep(1_900)

        assertEquals("Timeline", compose.focusedName())
        assertEquals(PLACE_MS, player.position)
        assertEquals(0, player.seeks)
        assertFalse(player.state.playWhenReady)
        compose.onNode(hasContentDescription("Pause")).assertExists()
        compose.onNode(hasText("1:10")).assertIsDisplayed()
        compose.onNode(hasText("+0:24")).assertIsDisplayed()
        compose.onNode(hasText("0:45")).assertIsDisplayed()
        saveCapture(compose.screen(), "seek-hold.png")

        held.release()

        assertTrue("${player.position}", player.position in 70_000L..71_000L)
        assertEquals(1, player.seeks)
        assertTrue(player.state.isPlaying)
        compose.onNode(hasText("+0:24")).assertDoesNotExist()
    }

    // Paused, the band shows on the timeline. Held Left moves the marker back, never past 0:00; the release seeks there
    // and the film stays paused. Select plays from there; Down reaches the buttons and Up returns.
    @Test
    fun pausedOnTheTimelineAHoldSeeksOnReleaseAndStaysPaused() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Timeline", compose.focusedName())
        saveCapture(compose.screen(), "paused-on-timeline.png")

        val held = compose.holdDown(KEYCODE_DPAD_LEFT, repeats = 0, everyMillis = 50)
        held.keep(5_000)
        compose.onNode(hasText("−0:45")).assertIsDisplayed()
        saveCapture(compose.screen(), "seek-hold-paused.png")
        held.release()

        assertEquals(0L, player.position)
        assertEquals(1, player.seeks)
        assertFalse(player.state.playWhenReady)
        assertEquals("Timeline", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(player.state.isPlaying)
        assertEquals(0L, player.position)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Pause", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Timeline", compose.focusedName())
    }

    // Back before the release cancels: the marker returns, nothing seeks and the film plays on. The next Back hides the
    // band.
    @Test
    fun backWhileHoldingCancelsTheSeek() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_UP)

        val held = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 50)
        held.keep(600)
        compose.press(KEYCODE_BACK)
        held.release()

        assertEquals(PLACE_MS, player.position)
        assertEquals(0, player.seeks)
        assertTrue(player.state.isPlaying)
        assertEquals("Timeline", compose.focusedName())
        compose.onNode(hasText("+", substring = true)).assertDoesNotExist()

        compose.press(KEYCODE_BACK)
        assertEquals(FILM, compose.focusedName())
    }

    // The bar's buttons are icons alone: no words show until a button has focus, and then only its own name. Moving
    // focus along them moves no button.
    @Test
    fun aButtonsNameShowsOnlyWhileItHasFocusAndNothingMoves() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Play", compose.focusedName())
        compose.onNode(hasText("Play")).assertExists()
        compose.onNode(hasText("Subtitles and audio")).assertDoesNotExist()
        val before = compose.buttonBounds()

        compose.press(KEYCODE_DPAD_RIGHT)

        assertEquals("Subtitles and audio", compose.focusedName())
        compose.onNode(hasText("Subtitles and audio")).assertExists()
        compose.onNode(hasText("Play")).assertDoesNotExist()
        assertEquals(before, compose.buttonBounds())
    }

    // The frame draws no seek state. The times keep their place as focus moves from a button to the timeline.
    @Test
    fun theTimesKeepTheirPlaceAsFocusReachesTheTimeline() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        val before = compose.onNode(hasText("0:45")).fetchSemanticsNode().boundsInRoot

        compose.press(KEYCODE_DPAD_UP)

        assertEquals("Timeline", compose.focusedName())
        assertEquals(before, compose.onNode(hasText("0:45")).fetchSemanticsNode().boundsInRoot)
    }

    // How far the player has loaded reaches the timeline as it changes.
    @Test
    fun theTimelineFollowsHowFarTheFilmIsLoaded() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_UP)

        player.buffered = FILM_MS / 2
        compose.mainClock.advanceTimeBy(POSITION_MS)
        assertEquals(0.5f, compose.loadedShare(), 0.01f)

        player.buffered = FILM_MS
        compose.mainClock.advanceTimeBy(POSITION_MS)
        assertEquals(1f, compose.loadedShare(), 0.01f)
    }

    @Test
    fun theBandMovesAlongItsButtonsAndUpToTheTimeline() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("How it plays", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("How it plays", compose.focusedName())
        val leftward = listOf("Subtitles and audio", "Pause", "Pause")
        leftward.forEach { name ->
            compose.press(KEYCODE_DPAD_LEFT)
            assertEquals(name, compose.focusedName())
        }
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Timeline", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Pause", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertFalse(player.state.playWhenReady)
    }

    @Test
    fun theBandHidesAfterFiveQuietSecondsUnlessPaused() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(BAND_MS)
        assertEquals(FILM, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(BAND_MS)
        assertEquals("Timeline", compose.focusedName())
    }

    // Back hides the band, even paused; Select then plays. Back with nothing on screen leaves for the card it was
    // played from, and the player is let go.
    @Test
    fun backHidesTheBandThenLeavesForThePage() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        assertEquals(FILM, compose.focusedName())
        assertFalse(player.state.playWhenReady)
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(player.state.playWhenReady)
        assertEquals(FILM, compose.focusedName())

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Play")
        assertTrue(player.released)
    }

    // The film plays under a showing bar: Back closes Subtitles and audio, the next hides the bar with the film
    // still playing and its player kept, and the next leaves for the page.
    @Test
    fun backClosesTheMenuThenHidesTheBarThenLeavesWhileTheFilmPlays() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Off", compose.focusedName())

        compose.press(KEYCODE_BACK)
        assertEquals("Subtitles and audio", compose.focusedName())
        assertTrue(player.state.isPlaying)

        compose.press(KEYCODE_BACK)
        assertEquals(FILM, compose.focusedName())
        assertTrue(player.state.isPlaying)
        assertFalse(player.released)

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Play")
        assertTrue(player.released)
    }

    @Test
    fun theRemotesPlayPauseKeyPausesAndPlays() {
        playTheFilm()

        compose.press(KEYCODE_MEDIA_PLAY_PAUSE)
        assertFalse(player.state.playWhenReady)
        assertEquals("Timeline", compose.focusedName())
        compose.press(KEYCODE_MEDIA_PLAY_PAUSE)
        assertTrue(player.state.playWhenReady)
    }

    @Test
    fun theRemotesRewindFastForwardAndPreviousKeysMoveTheFilm() {
        playTheFilm()

        compose.press(KEYCODE_MEDIA_FAST_FORWARD)
        assertEquals(PLACE_MS + 10_000, player.position)
        compose.press(KEYCODE_MEDIA_REWIND)
        compose.press(KEYCODE_MEDIA_REWIND)
        assertEquals(PLACE_MS - 10_000, player.position)
        compose.press(KEYCODE_MEDIA_PREVIOUS)
        assertEquals(0L, player.position)
        assertTrue(player.state.isPlaying)
    }

    // Waiting for more of the film is still playing: the screen must not sleep.
    @Test
    fun theScreenStaysOnWhileTheFilmWaitsForMore() {
        playTheFilm()

        compose.runOnUiThread { player.buffer() }
        compose.waitForIdle()

        assertTrue(checkNotNull(player.shownOn).keepScreenOn)
    }

    @Test
    fun theScreenStaysOnOnlyWhilePlaying() {
        playTheFilm()
        val picture = checkNotNull(player.shownOn)

        assertTrue(picture.keepScreenOn)
        compose.press(KEYCODE_DPAD_CENTER)
        assertFalse(picture.keepScreenOn)
    }

    // Leaving the film clears keepScreenOn on its surface and the window flag, however the viewer left.
    @Test
    fun leavingAPlayingFilmReleasesKeepScreenOn() {
        playTheFilm()
        val picture = checkNotNull(player.shownOn)
        assertTrue(picture.keepScreenOn)
        compose.activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        compose.press(KEYCODE_BACK)

        assertFalse(picture.keepScreenOn)
        val flags = compose.activity.window.attributes.flags
        assertEquals(0, flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test
    fun leavingAtTheEndReleasesKeepScreenOn() {
        playTheFilm()
        val picture = checkNotNull(player.shownOn)
        assertTrue(picture.keepScreenOn)

        compose.runOnUiThread { player.end() }
        compose.waitForIdle()

        assertFalse(picture.keepScreenOn)
        val flags = compose.activity.window.attributes.flags
        assertEquals(0, flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test
    fun leavingAfterAnErrorReleasesKeepScreenOn() {
        playTheFilm()
        val picture = checkNotNull(player.shownOn)
        assertTrue(picture.keepScreenOn)

        compose.runOnUiThread { player.fail(dev.octave.player.PlayerFailure.NETWORK) }
        compose.waitForIdle()
        assertFalse(picture.keepScreenOn)
        compose.press(KEYCODE_BACK)

        assertFalse(picture.keepScreenOn)
        val flags = compose.activity.window.attributes.flags
        assertEquals(0, flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // Put away with Home or the screen going off, the player is let go; back in front, a new one opens at the same
    // place, paused, with the band on Play.
    @Test
    fun goingAwayLetsThePlayerGoAndComingBackReturnsPaused() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_RIGHT)
        val first = player

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertTrue(first.released)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()

        assertEquals(2, players.size)
        assertEquals(PLACE_MS + 10_000, player.media?.startPositionMs)
        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
    }

    // Android may rebuild Octave while it is away; the film waits at the same place, paused, on the band's Play.
    @Test
    fun aRebuiltScreenReturnsPausedAtThePlace() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_RIGHT)
        val first = player

        compose.activityRule.scenario.recreate()
        compose.waitForIdle()

        assertEquals(2, players.size)

        assertTrue(first.released)
        assertEquals(PLACE_MS + 10_000, player.media?.startPositionMs)
        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
    }

    // Put away while it couldn't play, then back: the new player opens paused, focus on the band's Play.
    @Test
    fun goingAwayFromAFilmThatCantPlayReturnsWithFocus() {
        playTheFilm()
        compose.runOnUiThread { player.fail() }
        compose.waitForIdle()

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()

        assertEquals(2, players.size)
        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
        compose.onNode(hasText("This device couldn’t play this film")).assertDoesNotExist()
    }

    @Test
    fun backLeavesAFilmThatCantPlay() {
        playTheFilm()
        compose.runOnUiThread { player.fail() }
        compose.waitForIdle()

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Play")
        assertTrue(player.released)
    }

    @Test
    fun aFilmThatCantPlaySaysSoWithTryAgainFocused() {
        playTheFilm()

        compose.runOnUiThread { player.fail() }
        compose.waitForIdle()
        compose.onNode(hasText("This device couldn’t play this film")).assertIsDisplayed()
        assertEquals("Try again", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(2, players.size)
        assertTrue(players.first().released)
        assertTrue(player.state.isPlaying)
        assertEquals(FILM, compose.focusedName())
    }

    // The film couldn't be read out of the app the first time; once it can, Try again plays it.
    @Test
    fun tryAgainPlaysAFilmThatCouldNotBeReadAtFirst() {
        val files = compose.activity.noBackupFilesDir
        // A folder where the film's copy goes stops it being written.
        val blocker = File(files, "test-films/test-film.mkv.part").apply { mkdirs() }
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Try again", compose.focusedName())
        assertTrue(players.isEmpty())

        blocker.delete()
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(1, players.size)
        assertTrue(player.state.isPlaying)
        compose.onNode(hasText("This device couldn’t play this film")).assertDoesNotExist()
    }

    @Test
    fun backToDetailsLeavesAFilmThatCantPlay() {
        playTheFilm()

        compose.runOnUiThread { player.fail() }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Back to details", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Play")
        assertTrue(player.released)
    }

    @Test
    fun theEndReturnsToTheCardItWasPlayedFrom() {
        playTheFilm()

        compose.runOnUiThread { player.end() }
        compose.waitForIdle()

        compose.assertFocused("Play")
        assertTrue(player.released)
    }

    // The band takes the playing title's color, from the poster its page has drawn already, once as the player opens.
    @Test
    fun theBandTakesThePlayingTitlesColor() {
        compose.openNineWintersNorth()
        // The page draws the poster before it plays, so its color is known as the player opens.
        compose.waitUntil(timeoutMillis = 5_000) { KeptColours.kept(APP_PICTURES, NINE_WINTERS_POSTER) != null }
        val poster = checkNotNull(KeptColours.kept(APP_PICTURES, NINE_WINTERS_POSTER))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForIdle()
        saveCapture(compose.screen(), "band-color.png")

        assertEquals(ShownColor(poster, 1f), shownColor())
    }

    // A film with no picture at all takes its name's color on the player, as its page does.
    @Test
    fun aFilmWithNoPictureTakesItsNamesColor() {
        compose.openFilmCalled(NO_PICTURE_FILM)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals(ShownColor(nameColour(NO_PICTURE_FILM), 1f), shownColor())
    }

    // With the device's increase-contrast setting, the player keeps the neutral row for its band, sheets and menus.
    // Before Android 16 the switch is the secure setting this test sets; from Android 16 it is a manager's own.
    @Test
    @Config(sdk = [35])
    fun withMoreContrastTheBandKeepsTheNeutralRow() {
        setHighTextContrast(true)
        compose.openNineWintersNorth()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals(ShownColor(TitleColour.Neutral, 1f), shownColor())
    }
}

// The pixels of the screen's upper half.
private fun Bitmap.upperHalf(): IntArray =
    IntArray(width * (height / 2)).also { getPixels(it, 0, width, 0, 0, width, height / 2) }

// What the band looked like, kept out of the repository for the design review.
private fun saveCapture(screen: Bitmap, name: String) {
    val folder = File("build/outputs/band").apply { mkdirs() }
    FileOutputStream(File(folder, name)).use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

private const val BAND_MS = 5_000L

// The player reads its place and how far it has loaded this often.
private const val POSITION_MS = 300L
