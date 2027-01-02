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
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.Plays
import dev.octave.tv.library.SearchPage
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

internal class EmptySeasonsShowApp : Application(), LibraryOwner {
    override val library: Library = EmptyShowLibrary(
        "The Harbour",
        seasons = listOf(dev.octave.tv.sample.SampleSeason(number = 1, episodes = emptyList())),
    )
}

private class EmptyShowLibrary(title: String, seasons: List<dev.octave.tv.sample.SampleSeason> = emptyList()) : Library {
    override val atHand = true
    override val plays = Plays.Nothing

    private val show = SampleTitle.Show(title, seasons = seasons.size, episodeMinutes = null, year = 2012)
    private val card = SampleCard(
        title,
        SampleKind.Show(seasons = seasons.size, year = 2012),
        note = NOTE,
        art = SampleArt(),
    )
    private val page = SampleShowPage(
        show = show,
        note = NOTE,
        art = SampleArt(),
        firstYear = 2012,
        lastYear = null,
        seasons = seasons,
        lastYearKnown = false,
    )

    override fun home() = Loaded.Ready(
        listOf(SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(card))),
    )

    override fun films(filters: ListFilters): Loaded<List<SampleTitle>> = Loaded.Ready(emptyList())

    override fun shows(filters: ListFilters): Loaded<List<SampleTitle>> = Loaded.Ready(listOf(show))

    override fun title(id: String): Loaded<TitleData> = Loaded.Ready(TitleData.Show(page))

    override fun search(query: String, from: String?): Loaded<SearchPage> = Loaded.Ready(SearchPage(emptyList(), null))

    override fun pictures(assets: AssetManager): PictureSource = NoPictures
}

// A show with no episodes keeps its stage, its title and its facts, and says there is nothing to play, with no
// action, no choices and no tabs. From the server, whose shows carry no note, the words take focus as one block.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ShowWithoutEpisodesTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::noEpisodesLibrary) }

    @get:Rule(order = 1)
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

        compose.onNode(hasText("2012")).assertExists()
        compose.onNode(hasContentDescription(NO_EPISODES)).assertExists()
        compose.onNode(hasContentDescription("More")).assertDoesNotExist()
        compose.card("Play episode 1").assertDoesNotExist()
        compose.card("Season 1").assertDoesNotExist()

        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(NO_EPISODES, compose.focusedName())

        compose.press(KEYCODE_BACK)
        compose.waitForFocus("The Harbour")
    }
}

// With a note, the page cuts it after two lines and opens on the words that say there are no episodes; Up reaches the
// note's More, which opens it whole, and Down returns.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = EmptyShowWithNoteApp::class)
class EmptyShowWithNoteTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun everyControlOnThePageIsReachedWithTheRemote() {
        compose.waitForLead("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("No episodes yet")

        compose.onNode(hasText("2012")).assertExists()
        compose.card("Play episode 1").assertDoesNotExist()
        compose.card("Season 1").assertDoesNotExist()
        compose.assertRingAroundControl()

        // Up reaches More, Select opens the note over the words, and Down returns; Down again has nowhere to go.
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus(READ_MORE)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(READ_LESS)
        compose.onNode(hasText(NOTE)).assertIsDisplayed()
        repeat(2) {
            compose.press(KEYCODE_DPAD_DOWN)
            compose.waitForFocus("No episodes yet")
        }

        // Back leaves the page.
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("The Harbour")
    }

    // The show leads Home with no episode to play: Play says only "Play", and opens the show's page rather than
    // playing.
    @Test
    fun playOnAShowLeadWithNoEpisodesOpensItsPage() {
        compose.waitForLead("The Harbour")
        assertEquals("Play", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("No episodes yet")
    }

    // The message keeps the note's measure, so its line wraps in two as the approved frame draws it.
    @Test
    fun theMessageKeepsTheNotesMeasure() {
        compose.waitForLead("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("No episodes yet")

        val width = compose.focusedBounds().width
        assertTrue("the message is $width wide", width <= NOTE_MEASURE + 1)
    }
}

// At the largest text the page keeps its words whole, down to the message, and the note's More over it.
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
        compose.waitForLead("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("No episodes yet")

        compose.onNode(hasContentDescription(NO_EPISODES)).assertIsDisplayed()
        compose.assertFocusedInsideTheSafeArea("the message at 200%")
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus(READ_MORE)
        compose.assertFocusedInsideTheSafeArea("More at 200%")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("No episodes yet")
    }
}

// At the largest text a long title and the note leave too little room for the message under them: the page scrolls
// as far as it must for the message to be reached whole inside the safe area. A line scrolled past the safe area is
// not drawn rather than cut.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f, application = EmptyShowLongTitleApp::class)
class EmptyShowLongTitleTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theMessageUnderALongTitleIsReachedWhole() {
        compose.waitForLead(LONG_TITLE)
        compose.openShows()
        compose.waitForCard(LONG_TITLE)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("No episodes yet")

        compose.assertFocusedInsideTheSafeArea("the message under a long title at 200%")
        compose.assertRingAroundControl()
    }
}

// A show whose seasons are listed but all empty shows "No episodes yet" instead of crashing.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = EmptySeasonsShowApp::class)
class EmptySeasonsShowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aShowWhoseSeasonsAreAllEmptySaysNoEpisodesYet() {
        compose.waitForLead("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("No episodes yet")

        compose.onNode(hasContentDescription(NO_EPISODES)).assertExists()
        compose.card("Play episode 1").assertDoesNotExist()
        compose.card("Season 1").assertDoesNotExist()
    }
}
