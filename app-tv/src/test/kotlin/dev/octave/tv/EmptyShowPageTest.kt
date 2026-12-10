package dev.octave.tv

import android.app.Application
import android.content.res.AssetManager
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.Plays
import dev.octave.tv.library.TitleData
import dev.octave.tv.pictures.NoPictures
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import dev.octave.design.R as SharedR

private const val NO_EPISODES = "No episodes yet. Episodes appear here as soon as they are added to your server."

// The note's measure on the 1080p canvas, where the message's line wraps.
private const val NOTE_MEASURE = 768f

private const val NOTE =
    "A keeper's log from a harbour that has outlived its fleet. The last boats went years ago, and the lights " +
        "still turn through long storms and quiet seasons, for the few who listen on a radio in the dark."

// A show with no episodes, and a note long enough that its More shows. The server serves no notes yet.
internal class EmptyShowWithNoteApp : Application(), LibraryOwner {
    override val library: Library = EmptyShowWithNote
}

// A title that wraps at the largest text into more lines than the stage's words have room for when they end at
// their foot.
private const val LONG_TITLE =
    "The Extraordinary Lighthouse Keepers of the Northern Coast and Their Long Watch Through Winter"

internal class EmptyShowLongTitleApp : Application(), LibraryOwner {
    override val library: Library = EmptyShowLongTitle
}

private object EmptyShowWithNote : Library by EmptyShowLibrary("The Harbour")

private object EmptyShowLongTitle : Library by EmptyShowLibrary(LONG_TITLE)

private class EmptyShowLibrary(title: String) : Library {
    override val atHand = true
    override val plays = Plays.Nothing
    override val accountInitial: String? = null

    private val show = SampleTitle.Show(title, seasons = 0, episodeMinutes = null, year = 2012)
    private val card = SampleCard(
        title,
        SampleKind.Show(seasons = 0, year = 2012),
        note = NOTE,
        art = SampleArt(),
    )
    private val page = SampleShowPage(
        show = show,
        note = NOTE,
        art = SampleArt(),
        firstYear = 2012,
        lastYear = null,
        seasons = emptyList(),
        lastYearKnown = false,
    )

    override fun home() = Loaded.Ready(
        listOf(SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(card))),
    )

    override fun films(): Loaded<List<SampleTitle>> = Loaded.Ready(emptyList())

    override fun shows(): Loaded<List<SampleTitle>> = Loaded.Ready(listOf(show))

    override fun title(id: String): Loaded<TitleData> = Loaded.Ready(TitleData.Show(page))

    override fun pictures(assets: AssetManager): PictureSource = NoPictures
}

// A show with no episodes keeps its stage, its title and its facts, and says there is nothing to play, with no
// action, no choices and no tabs. From the server, whose shows carry no note, the words take focus as one block.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = NoEpisodesApp::class)
class ShowWithoutEpisodesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theStageSaysNoEpisodesYet() {
        compose.waitForCard("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("No episodes yet")

        compose.onNode(hasText("Show · 2012")).assertExists()
        compose.onNode(hasContentDescription(NO_EPISODES)).assertExists()
        compose.onNode(hasContentDescription("More")).assertDoesNotExist()
        compose.card("Play episode 1").assertDoesNotExist()
        compose.card("Season 1").assertDoesNotExist()

        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(NO_EPISODES, compose.focusedName())

        compose.press(KEYCODE_BACK)
        compose.waitForFocus("The Harbour")
    }
}

// With a note, the stage opens on its More; Select reads the whole note, Back returns to More, Down reaches the words
// that say there are no episodes, and Up returns. Back from either leaves the page.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = EmptyShowWithNoteApp::class)
class EmptyShowWithNoteTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun everyControlOnTheStageIsReachedWithTheRemote() {
        compose.waitForCard("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")

        compose.onNode(hasText("Show · 2012")).assertExists()
        compose.card("Play episode 1").assertDoesNotExist()
        compose.card("Season 1").assertDoesNotExist()

        // Select on the note's More reads the whole note; Back returns to More.
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(NOTE)
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("More")

        // Down reaches the words that say there are no episodes; they are read as one block, and Up returns.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("No episodes yet")
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(NO_EPISODES, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("More")

        // Back from More leaves the page.
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("The Harbour")
    }

    // The message keeps the note's measure, so its line wraps in two as the approved frame draws it.
    @Test
    fun theMessageKeepsTheNotesMeasure() {
        compose.waitForCard("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("No episodes yet")

        val width = compose.focusedBounds().width
        assertTrue("the message is $width wide", width <= NOTE_MEASURE + 1)
    }
}

// At the largest text the stage keeps its words whole, down to the message and the note's More above it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f, application = EmptyShowWithNoteApp::class)
class EmptyShowLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theMessageIsWholeAndReached() {
        compose.waitForCard("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("No episodes yet")
        compose.onNode(hasContentDescription(NO_EPISODES)).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("More")
    }
}

// At the largest text a title that wraps beyond the words' foot starts at the top safe edge instead, so no line of it
// leaves the screen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f, application = EmptyShowLongTitleApp::class)
class EmptyShowLongTitleTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theWholeTitleStaysOnScreen() {
        compose.waitForCard(LONG_TITLE)
        compose.openShows()
        compose.waitForCard(LONG_TITLE)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")

        val title = compose.onNode(hasText(LONG_TITLE)).fetchSemanticsNode().boundsInRoot
        assertTrue("the title starts at ${title.top}", title.top >= SAFE_TOP)
        assertTrue("the title ends at ${title.bottom}", title.bottom <= SCREEN_HEIGHT)
        val message = compose.onNode(hasContentDescription(NO_EPISODES)).fetchSemanticsNode().boundsInRoot
        assertTrue("the message ends at ${message.bottom}", message.bottom <= SCREEN_HEIGHT)
    }

    private companion object {
        // The TV's safe area on the 1080p canvas.
        const val SAFE_TOP = 54f
        const val SCREEN_HEIGHT = 1080f
    }
}
