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

// A server's film with the facts its server reports: TMDB's rating and genres beside the fact line, its description
// over Play, and Down to its cast, its director and studio, and where they came from, on one screen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = FactsApp::class)
class ServerFactsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aFilmShowsTheFactsItsServerReports() {
        compose.openTheQuietCoast()

        // The genres and the year over the description; the rating waits under the buttons.
        listOf("Drama, Mystery · 1961", "A keeper returns to a coast lashed by storms.")
            .forEach { compose.onNode(hasText(it)).assertExists() }
        listOf("Cast & Crew", "TMDB").forEach { compose.onNode(hasText(it, substring = true)).assertDoesNotExist() }

        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast & Crew"))
        listOf(
            "Cast & Crew", "Performer A", "Performer B", "DIRECTED BY", "STUDIO", "Studio One", "TMDB RATING", "7.8 / 10", SOURCES,
        ).forEach { compose.onNode(hasText(it), useUnmergedTree = true).assertIsDisplayed() }
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName().startsWith("Play, 1 hour 35 minutes"))
    }
}

// A fact the server sends with a control or direction character shows without it, and one that is blank shows not at
// all: here the studio, and the director, so the cast is headed Cast alone.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = MarkedFactsApp::class)
class MarkedFactsTest {
    @get:Rule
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
        listOf("Cast & Crew", "DIRECTED BY").forEach { compose.onNode(hasText(it)).assertDoesNotExist() }
    }
}

// A film whose server reports only its genres and rating has the rating and the address they come from under its
// buttons: one Down shows both, and Up returns to Play.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = RatedOnlyApp::class)
class RatedOnlyFactsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun downShowsTheRatingAndTheAddressTheFactsComeFrom() {
        compose.openTheQuietCoast()
        compose.onNode(hasText("TMDB", substring = true)).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals("TMDB RATING, 7.8 / 10", compose.focusedName())
        compose.assertNoRing()
        compose.onNode(hasText(SOURCES)).assertIsDisplayed()
        compose.onNode(hasText("Cast & Crew")).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("TMDB RATING, 7.8 / 10", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName().startsWith("Play, 1 hour 35 minutes"))
    }
}

// The same film from a library that names no address shows none of the server's facts, since nothing can say where
// they came from.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ExamplesApp::class)
class UnnamedSourceFactsTest {
    @get:Rule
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
