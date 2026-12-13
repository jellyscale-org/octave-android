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
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.player.SubtitleChoice
import dev.octave.tv.pictures.KeptColours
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
import kotlin.math.abs

private const val FILM = "Nine Winters North"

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

// Where a button's name is drawn. It takes no room in the row, so its laid-out bounds are read unclipped.
private fun AndroidComposeTestRule<*, *>.nameBounds(name: String): Rect {
    val node = onNode(hasText(name)).fetchSemanticsNode()
    return Rect(node.positionInRoot, node.size.toSize())
}

// Whether the words shown end cut, with an ellipsis or lines that don't fit.
private fun AndroidComposeTestRule<*, *>.isCut(words: String): Boolean {
    val node = onNode(hasText(words), useUnmergedTree = true).fetchSemanticsNode()
    val layouts = mutableListOf<TextLayoutResult>()
    node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    val layout = layouts.single()
    return layout.hasVisualOverflow || layout.isLineEllipsized(layout.lineCount - 1)
}

// Nine Winters North's place, 51% of the way, in the test film.
private const val PLACE_MS = 45_900L

// The player with the remote. Resume on Nine Winters North plays the debug build's test film;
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

    private fun playTheFilm() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
    }

    @Test
    fun resumeStartsAtThePlaceAndSaysSo() {
        playTheFilm()

        assertEquals(PLACE_MS, player.media?.startPositionMs)
        assertTrue(player.state.isPlaying)
        compose.onNode(hasText("Resumed at 0:45")).assertIsDisplayed()
        // Nothing has focus that shows: every key acts directly.
        assertEquals(FILM, compose.focusedName())
    }

    @Test
    fun selectPausesAndShowsTheBandOnPlayAndSelectPlaysAgain() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_CENTER)
        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(player.state.playWhenReady)
        assertEquals("Pause", compose.focusedName())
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
        compose.onNode(hasText("0:55")).assertIsDisplayed()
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
        // It closes with focus on the button that opened it, and nothing paused.
        assertEquals("Subtitles and audio", compose.focusedName())
        assertTrue(player.state.isPlaying)
    }

    // Off stays first, then the tracks read in order by name, whatever order the player gives them.
    @Test
    fun subtitleTracksListAlphabeticallyByName() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        listOf("Off", "English", "English, signs and foreign words only", "French").forEach { name ->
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
        assertEquals("English, signs and foreign words only", compose.focusedName())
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

        compose.press(KEYCODE_DPAD_CENTER)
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
        assertEquals("English, signs and foreign words only", compose.focusedName())
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_RIGHT, times = 1)
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 1)
        assertEquals("French", compose.focusedName())
    }

    // Each row keeps room for the check, so the check arriving on a long name moves nothing in the lists. At 105% the
    // long name fits one line until the check takes its room, and two lines are taller than a row.
    @Test
    @Config(fontScale = 1.05f)
    fun choosingALongNameMovesNothingWhenTheListOpensAgain() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        val before = compose.trackRowBounds()

        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("English, signs and foreign words only", compose.focusedName())
        assertEquals(before, compose.trackRowBounds())
    }

    // At large text a long track name is never cut: its row grows to hold it.
    @Test
    @Config(fontScale = 2f)
    fun aLongTrackNameIsWholeAtLargeText() {
        compose.openNineWintersNorth(large = true)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        assertEquals("English, signs and foreign words only", compose.focusedName())
        assertFalse(compose.isCut("English, signs and foreign words only"))
        compose.assertRingAroundControl()
    }

    // On the timeline Left and Right choose a place without moving the film; Select plays from it.
    @Test
    fun theTimelineSeeksOnlyOnSelect() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Timeline", compose.focusedName())
        compose.assertRingAroundControl()
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertEquals(PLACE_MS, player.position)
        compose.onNode(hasText("1:15")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(PLACE_MS + 30_000, player.position)
        assertTrue(player.state.isPlaying)
    }

    @Test
    fun backDropsASeekNotYetChosen() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_BACK)

        assertEquals(PLACE_MS, player.position)
        assertEquals(FILM, compose.focusedName())
    }

    // The bar's buttons are icons alone: Subtitles and audio is named, but no words show until it has focus, and then
    // only its own name shows, under it. Moving on shows the next button's name instead.
    @Test
    fun aButtonsNameShowsUnderItOnlyWhileItHasFocus() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Play")).assertExists()
        compose.onNode(hasText("Subtitles and audio")).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles and audio", compose.focusedName())
        val button = compose.focusedBounds()
        val name = compose.nameBounds("Subtitles and audio")
        saveCapture(compose.screen(), "band-focused-name.png")

        assertTrue("the name starts under the button", name.top >= button.bottom)
        assertEquals("the name is centered under the button", button.center.x, name.center.x, 1f)
        compose.onNode(hasText("Play")).assertDoesNotExist()
        compose.onNode(hasText("Forward 10 seconds")).assertDoesNotExist()
    }

    // Centered, the first button's name would start left of the safe area: it moves inward only as far as it must,
    // to start on the safe edge.
    @Test
    fun theFirstButtonsNameMovesInsideTheSafeAreaOnlyAsFarAsItMust() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_LEFT)

        assertEquals("Back 10 seconds", compose.focusedName())
        val button = compose.focusedBounds()
        val name = compose.nameBounds("Back 10 seconds")
        assertTrue("centered, the name would start at ${button.center.x - name.width / 2}", button.center.x - name.width / 2 < SAFE_SIDE)
        assertEquals("the name starts on the safe edge", SAFE_SIDE, name.left, 1f)
    }

    // The text setting grows the names under the buttons, never the buttons, which stay a control wide and tall.
    @Test
    @Config(fontScale = 2f)
    fun atLargeTextTheButtonsKeepTheirSizeAndTheirNamesGrow() {
        compose.openNineWintersNorth(large = true)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Play", compose.focusedName())
        val button = compose.focusedBounds()
        assertEquals("the button is ${button.width} wide", CONTROL_PX, button.width, 1f)
        assertEquals("the button is ${button.height} tall", CONTROL_PX, button.height, 1f)
        val name = compose.nameBounds("Play")
        assertTrue("the name is ${name.height} tall", name.height >= 2 * NAME_TEXT_PX)
        assertTrue("the name starts under the button", name.top >= button.bottom)
    }

    // The frame draws no seek state. The ring round the timeline's room ends above the times' ink, and the times
    // don't move as focus arrives: the capture shows the ring a row above their ink.
    @Test
    fun theTimelinesRingEndsAboveItsTimes() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        val timesBefore = compose.onNode(hasText("0:45")).fetchSemanticsNode().boundsInRoot
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("the times stay where they were as focus arrives", timesBefore, compose.onNode(hasText("0:45")).fetchSemanticsNode().boundsInRoot)
        val timeline = compose.focusedBounds()
        val screen = compose.screen()
        saveCapture(screen, "band-timeline-focused.png")
        val ring = (timeline.bottom.toInt() until timeline.bottom.toInt() + 16)
            .filter { screen.hasRingAt(it, timeline.left.toInt() until timeline.right.toInt()) }
        val inkTop = (timeline.bottom.toInt() until timeline.bottom.toInt() + 80)
            .first { row -> screen.inkIn(Rect(96f, row.toFloat(), 300f, row + 1f)) > 0 }

        assertTrue("the timeline draws no ring below its room", ring.isNotEmpty())
        assertTrue("the ring ends at ${ring.last()}, the times' ink starts at $inkTop", ring.last() < inkTop)
    }

    @Test
    fun theBandMovesAlongItsButtonsAndUpToTheTimeline() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles and audio", compose.focusedName())
        val leftward = listOf("Forward 10 seconds", "Pause", "Back 10 seconds", "Back 10 seconds")
        leftward.forEach { name ->
            compose.press(KEYCODE_DPAD_LEFT)
            assertEquals(name, compose.focusedName())
        }
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Timeline", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Pause", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(PLACE_MS - 10_000, player.position)
    }

    @Test
    fun theBandHidesAfterFiveQuietSecondsUnlessPaused() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(BAND_MS)
        assertEquals(FILM, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(BAND_MS)
        assertEquals("Play", compose.focusedName())
    }

    // Back hides the band, even paused; Select then plays. Back with nothing on screen leaves for the film's page,
    // on Resume, and the player is let go.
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
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Resume, "))
        assertTrue(player.released)
    }

    @Test
    fun theRemotesPlayPauseKeyPausesAndPlays() {
        playTheFilm()

        compose.press(KEYCODE_MEDIA_PLAY_PAUSE)
        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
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

    // "Buffering…" shows only once a wait has lasted `duration.patience`, half a second: not 400 ms in, and by 800.
    @Test
    fun bufferingShowsOnlyAfterHalfASecond() {
        playTheFilm()

        compose.runOnUiThread { player.buffer() }
        compose.mainClock.advanceTimeBy(PATIENCE_MS - 100)
        compose.onNode(hasText("Buffering…")).assertDoesNotExist()
        // The test clock moves a frame at a time, so the wait ends a frame or two after it is due.
        compose.mainClock.advanceTimeBy(400)
        compose.onNode(hasText("Buffering…")).assertIsDisplayed()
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
        compose.onNode(hasText("This device couldn’t play this film.")).assertDoesNotExist()
    }

    @Test
    fun backLeavesAFilmThatCantPlay() {
        playTheFilm()
        compose.runOnUiThread { player.fail() }
        compose.waitForIdle()

        compose.press(KEYCODE_BACK)

        assertTrue(compose.focusedName().startsWith("Resume, "))
        assertTrue(player.released)
    }

    @Test
    fun aFilmThatCantPlaySaysSoWithTryAgainFocused() {
        playTheFilm()

        compose.runOnUiThread { player.fail() }
        compose.waitForIdle()
        compose.onNode(hasText("This device couldn’t play this film.")).assertIsDisplayed()
        assertEquals("Try again", compose.focusedName())
        compose.assertRingAroundControl()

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
        compose.onNode(hasText("This device couldn’t play this film.")).assertDoesNotExist()
    }

    @Test
    fun backToDetailsLeavesAFilmThatCantPlay() {
        playTheFilm()

        compose.runOnUiThread { player.fail() }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Back to details", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        assertTrue(compose.focusedName().startsWith("Resume, "))
        assertTrue(player.released)
    }

    @Test
    fun theEndReturnsToThePage() {
        playTheFilm()

        compose.runOnUiThread { player.end() }
        compose.waitForIdle()

        assertTrue(compose.focusedName().startsWith("Resume, "))
        assertTrue(player.released)
    }

    @Test
    fun startOverPlaysFromTheStart() {
        compose.openNineWintersNorth()
        // More, beside Resume after the watched button, then Start over in its sheet: 4 presses.
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("Start over, "))
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(0L, player.media?.startPositionMs)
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

// The pixels of a row, where the rose ring is drawn; anti-aliasing puts the row's edge a shade off.
private fun Bitmap.hasRingAt(row: Int, columns: IntRange): Boolean {
    val pink = StandardColors.focusRing.toArgb()
    return columns.any { x ->
        val pixel = getPixel(x, row)
        listOf(16, 8, 0).all { shift -> abs((pixel shr shift and 0xFF) - (pink shr shift and 0xFF)) <= 4 }
    }
}

// What the band looked like, kept out of the repository for the design review.
private fun saveCapture(screen: Bitmap, name: String) {
    val folder = File("build/outputs/band").apply { mkdirs() }
    FileOutputStream(File(folder, name)).use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

private const val BAND_MS = 5_000L

// The safe area's left edge, a control's size and the size of a button's name at the default text size, in the
// canvas's pixels.
private const val SAFE_SIDE = 96f
private const val CONTROL_PX = 72f
private const val NAME_TEXT_PX = 24f
private const val PATIENCE_MS = 500L
