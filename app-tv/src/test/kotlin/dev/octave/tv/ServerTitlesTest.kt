package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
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

// What a viewer sees once Home, Films, Shows and the title pages come from the server, here the pinned contract's
// example answers, read through the Catalog library.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ServerTitlesTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::examplesLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Home opens on the newest film, leading the page with its kind and year, its Play focused with the running time
    // its page reports. Recently added follows with the rest, The Harbour. Nothing to continue is asked for or shown.
    @Test
    fun homeOpensOnTheNewestTitleThenRecentlyAdded() {
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.onNode(hasText("The Quiet Coast") and isHeading()).assertExists()
        compose.onNode(hasText("Film · 1961")).assertExists()
        compose.onNode(hasText("Continue watching")).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Harbour")
        compose.onNode(hasText("Recently added")).assertExists()
    }

    @Test
    fun aFilmOpensOnPlayWithWhatTheServerReports() {
        compose.waitForFocus("Play, ")
        compose.openFilms()
        compose.waitForCard("The Quiet Coast")
        compose.assertFocused("The Quiet Coast")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("Play, 1 hour 35 minutes") == true }
        // The year; Play carries the running time and when it ends.
        compose.onNode(hasText("1961")).assertExists()
        // What the server doesn't report is hidden, never "Unknown".
        compose.onNode(hasText("Unknown", substring = true)).assertDoesNotExist()

        compose.press(KEYCODE_BACK)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("The Quiet Coast") == true }
    }

    // The contract's example answers have no film to send, and a server's film never plays the debug build's test film
    // in its place.
    @Test
    fun playOnAServersFilmStaysOnThePage() {
        compose.waitForLead("The Quiet Coast")
        // The lead's Details opens the film's page.
        compose.openTheLead()
        compose.waitForPagePlay()
        assertTrue(compose.focusedName().startsWith("Play, 1 hour 35 minutes"))

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedNameOrNull().orEmpty().startsWith("Play, 1 hour 35 minutes"))
        compose.onNode(hasText("1961")).assertExists()
    }

    @Test
    fun aShowOpensWithItsEpisodes() {
        compose.waitForFocus("Play, ")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.onAllNodes(hasText("Episode 1")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("The Harbour")).assertExists()
    }
}

// A film whose running time the server doesn't know: Play has no second line, since when it ends can't be known, and
// the meta line gives only the year.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class NoRunningTimeTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::noRunningTimeLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun playHasNoSecondLine() {
        compose.waitForLead("The Quiet Coast")
        assertEquals("Play", compose.focusedName())
        compose.openTheLead()
        compose.waitForPagePlay()
        assertEquals("Play", compose.focusedName())

        compose.onNode(hasText("Ends at", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("1961")).assertExists()
    }
}

// The server refuses at first: the reason's words show in place of the titles, with Try again focused.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ServerRefusalTest {
    private val server = RefusesListsFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { server.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun tryAgainAsksOnceMore() {
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Try again" }
        compose.onNode(hasText("The server couldn’t do that")).assertExists()

        // From now on the server answers, so only asking again can show the titles.
        server.answering = true
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead("The Quiet Coast")
        compose.waitForFocus("Play, ")
    }
}

// A title gone from the server since its list was read: its page says so, with Back focused.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class TitleGoneTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::titleGoneLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun backReturnsToDetails() {
        compose.waitForLead("The Quiet Coast")
        compose.openTheLead()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Back" }
        compose.onNode(hasText("This isn’t available any more")).assertExists()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Details")
    }
}

// A film the server can't play yet opens no player.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class NotReadyFilmTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::notReadyLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun playStaysOnThePage() {
        compose.waitForLead("The Quiet Coast")
        compose.openTheLead()
        compose.waitForPagePlay()
        assertTrue(compose.focusedName().startsWith("Play, 1 hour 35 minutes"))

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedNameOrNull().orEmpty().startsWith("Play, 1 hour 35 minutes"))
    }
}

internal const val TIMEOUT = 5_000L

internal fun AndroidComposeTestRule<*, *>.waitForCard(name: String) =
    waitUntil(TIMEOUT) { onAllNodes(control(name)).fetchSemanticsNodes().isNotEmpty() }

internal fun AndroidComposeTestRule<*, *>.hasWords(words: String) =
    onAllNodes(hasText(words)).fetchSemanticsNodes().isNotEmpty()

// Whether something on the screen is read out as exactly `words`.
internal fun AndroidComposeTestRule<*, *>.reads(words: String) =
    onAllNodes(hasContentDescription(words)).fetchSemanticsNodes().isNotEmpty()

internal fun AndroidComposeTestRule<*, *>.focusedNameOrNull(): String? = runCatching { focusedName() }.getOrNull()

// Focus on what is named so. The place something keeps while it loads has its name too, "Play, Loading…", and counts
// only where `name` asks for a loading place.
internal fun AndroidComposeTestRule<*, *>.waitForFocus(name: String, timeout: Long = TIMEOUT) = waitUntil(timeout) {
    val focused = focusedNameOrNull().orEmpty()
    val isPlace = "Loading" in focused && "Loading" !in name
    focused.startsWith(name) && !isPlace
}

// A title's page ready, its Play focused: not the place Play keeps while the page loads, and not Home's lead's Play,
// which has Details beside it.
internal fun AndroidComposeTestRule<*, *>.waitForPagePlay(timeout: Long = TIMEOUT) = waitUntil(timeout) {
    val play = focusedNameOrNull()?.let { it.startsWith("Play") && !it.startsWith("Play, Loading") } == true
    play && !hasDetails()
}

// Home shown with `title` as its lead, Details beside its Play.
internal fun AndroidComposeTestRule<*, *>.waitForLead(title: String) = waitUntil(TIMEOUT) { hasWords(title) && hasDetails() }

private fun AndroidComposeTestRule<*, *>.hasDetails() =
    onAllNodes(hasContentDescription("Details")).fetchSemanticsNodes().isNotEmpty()

// From the lead's Play: Details opens the lead's page.
internal fun AndroidComposeTestRule<*, MainActivity>.openTheLead() {
    press(KEYCODE_DPAD_RIGHT)
    press(KEYCODE_DPAD_CENTER)
}

// A season the server names is named so on its tab; a missing, empty or whitespace-only name reads by its number,
// and season 0 is Specials.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class NamedSeasonsTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::namedSeasonsLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aSeasonsTabTakesTheNameTheServerGivesIt() {
        compose.waitForLead("The Quiet Coast")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Play episode 1")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Season 1")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Last Winter")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 3")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 4")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Specials")
    }
}
