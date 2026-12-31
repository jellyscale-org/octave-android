package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SOURCES = "Facts and pictures come from $FACTS_ADDRESS, which may take them from TMDB."

// A server's film with the facts its server reports: its genres beside the fact line, its description over Play, and
// Down to its cast, its director and studio, and where they came from, on one screen, with no TMDB score.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ServerFactsTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::factsLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aFilmShowsTheFactsItsServerReports() {
        compose.openTheQuietCoast()

        // The genres and the year over the description; the rest waits under the buttons.
        listOf("Drama, Mystery · 1961", "A keeper returns to a coast lashed by storms.")
            .forEach { compose.onNode(hasText(it)).assertExists() }
        listOf("Cast & Crew", "TMDB").forEach { compose.onNode(hasText(it, substring = true)).assertDoesNotExist() }

        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast & Crew"))
        listOf(
            "Cast & Crew", "Performer A", "Performer B", "Directed by", "Studio", "Studio One", SOURCES,
        ).forEach { compose.onNode(hasText(it), useUnmergedTree = true).assertIsDisplayed() }
        listOf("TMDB rating", "/ 10")
            .forEach { compose.onNode(hasText(it, substring = true), useUnmergedTree = true).assertDoesNotExist() }
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName().startsWith("Play, 1 hour 35 minutes"))
    }
}

// A fact the server sends with a control or direction character shows without it, and one that is blank shows not at
// all: here the studio, and the director, so the cast is headed Cast alone.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class MarkedFactsTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::markedFactsLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun marksAreStrippedAndBlankFactsLeftOut() {
        compose.openTheQuietCoast()

        compose.press(KEYCODE_DPAD_DOWN)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast, "))
        compose.onNode(hasText("Studio One")).assertExists()
        compose.onNode(hasText("Cast")).assertExists()
        listOf("Cast & Crew", "Directed by").forEach { compose.onNode(hasText(it)).assertDoesNotExist() }
    }
}

// A film whose server reports only its genres and rating has only the address they come from under its buttons,
// with no TMDB score or empty Details strip: one Down shows it, and Up returns to Play.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class RatedOnlyFactsTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::ratedOnlyLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun downShowsOnlyTheSourceNoteWithNoScoreOrEmptyDetails() {
        compose.openTheQuietCoast()
        compose.onNode(hasText("TMDB", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("/ 10", substring = true)).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals(SOURCES, compose.focusedName())
        compose.assertNoRing()
        compose.onNode(hasText(SOURCES)).assertIsDisplayed()
        listOf("Cast & Crew", "Directed by", "Studio", "TMDB rating", "/ 10")
            .forEach { compose.onNode(hasText(it, substring = true), useUnmergedTree = true).assertDoesNotExist() }
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SOURCES, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName().startsWith("Play, 1 hour 35 minutes"))
    }
}

// The same film from a library that names no address shows none of the server's facts, since nothing can say where
// they came from.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class UnnamedSourceFactsTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::examplesLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun noFactsShowAndDownStaysOnPlay() {
        compose.openTheQuietCoast()

        compose.onNode(hasText("TMDB", substring = true)).assertDoesNotExist()
        listOf("Drama", "A keeper returns to a coast lashed by storms.")
            .forEach { compose.onNode(hasText(it)).assertDoesNotExist() }
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName().startsWith("Play, 1 hour 35 minutes"))
    }
}

private fun AndroidComposeTestRule<*, MainActivity>.openTheQuietCoast() {
    waitForLead("The Quiet Coast")
    openTheLead()
    waitForPagePlay()
}
