package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.octave.tv.title.LoadingPage
import dev.octave.tv.title.LoadingTitle
import dev.octave.tv.ui.theme.OctaveTheme
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A show's page opened from its card waits for the server with Play's place where the show puts Play, above its season
// tabs, so nothing rises as the page fills in.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ShowLoadingTest {
    private val app = SlowTitleFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @After
    fun answer() = app.answerTitle.countDown()

    @Test
    fun playsPlaceStandsWherePlayWillOnAShow() {
        compose.waitForLead("The Quiet Coast")
        compose.openShows()
        compose.waitForCard("The Harbour")
        app.holds = true
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue("the server was asked", app.titleAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))
        compose.waitForFocus(PLAY_LOADING)
        val place = compose.focusedBounds()
        val title = compose.titleTop("The Harbour")

        app.answerTitle.countDown()
        compose.waitForFocus("Resume episode 1")

        assertEquals("Play moved up or down as the page filled in", place.top, compose.focusedBounds().top, 1f)
        assertEquals("the title moved up or down as the page filled in", title, compose.titleTop("The Harbour"), 1f)
    }

    private companion object {
        const val PLAY_LOADING = "Play, Loading"
    }
}

// A film's page opened from Home's lead waits for the server with its title where the film puts it, room kept for
// the description TMDB gives, so the title doesn't rise as the page fills in.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class FilmLoadingTest {
    private val app = slowFactsFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @After
    fun answer() = app.answerTitle.countDown()

    @Test
    fun theTitleStandsWhereTheFilmPutsIt() {
        compose.waitForLead("The Quiet Coast")
        app.holds = true
        compose.openTheLead()
        assertTrue("the server was asked", app.titleAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))
        compose.waitForFocus("Play, Loading")
        val place = compose.focusedBounds()
        val title = compose.titleTop("The Quiet Coast")

        app.answerTitle.countDown()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("Play, 1 hour") == true }

        assertTrue(
            "the page has no description to fill in",
            compose.onAllNodes(hasText("A lighthouse keeper returns", substring = true)).fetchSemanticsNodes().isNotEmpty(),
        )
        assertEquals("Play moved up or down as the page filled in", place.top, compose.focusedBounds().top, 1f)
        assertEquals("the title moved up or down as the page filled in", title, compose.titleTop("The Quiet Coast"), 1f)
    }
}

// Keys pressed while a film's page waits for its description and facts go nowhere, and the page opens on Play as ever.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class KeysWhileLoadingTest {
    private val app = slowFactsFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @After
    fun answer() = app.answerTitle.countDown()

    @Test
    fun upAndDownWaitWithThePage() {
        compose.waitForLead("The Quiet Coast")
        app.holds = true
        compose.openTheLead()
        compose.waitForFocus("Play, Loading")
        listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN).forEach { key ->
            compose.press(key)
            assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, Loading"))
        }

        app.answerTitle.countDown()

        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("Play, 1 hour") == true }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertNoRing()
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1 hour"))
    }
}

// The top of the title's heading on the page.
internal fun AndroidComposeTestRule<*, *>.titleTop(title: String): Float =
    onNode(hasText(title) and isHeading()).fetchSemanticsNode().boundsInRoot.top

// Where nothing said whether the title is a film or a show, the page shows no words while it waits, so they appear in
// place once it answers rather than slide there; Play's place still holds focus.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class UnknownKindLoadingTest {
    @get:Rule
    val compose = createComposeRule()

    private val page = LoadingPage("harbour", "The Harbour", kind = null)

    @Test
    fun noWordsShowAndPlaysPlaceHoldsFocus() {
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) { LoadingTitle(page) }
        }
        compose.runOnIdle { page.focusOpening() }

        compose.onNode(hasContentDescription("Play, Loading", substring = true)).assertIsFocused()
        assertTrue(
            "the title shows before the page knows where it goes",
            compose.onAllNodes(hasText("The Harbour")).fetchSemanticsNodes().isEmpty(),
        )
    }
}
