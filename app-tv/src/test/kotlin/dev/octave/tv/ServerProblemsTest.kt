package dev.octave.tv

import android.content.Intent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.library.LIBRARY_EXTRA
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.buildLibrary
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// What a viewer sees when the server refuses, or is slow, once titles come from it.

private const val LATE_ANSWER_WAIT = 2_000L

// A refusal only whoever runs the server can help with has OK, not Try again. On a list OK leaves the words to be read.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ListAskOperatorTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::listsAskOperatorLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun okLeavesTheWordsInPlace() {
        compose.waitForFocus("OK")
        compose.onNode(hasText("Ask whoever runs the server.")).assertExists()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("OK", compose.focusedNameOrNull())
        compose.onNode(hasText("Ask whoever runs the server.")).assertExists()
    }
}

// On a title's page OK closes the page.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class PageAskOperatorTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::titleAskOperatorLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun okClosesThePage() {
        compose.waitForLead("The Quiet Coast")
        compose.openTheLead()
        compose.waitForFocus("OK")
        compose.onNode(hasText("Ask whoever runs the server.")).assertExists()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Details")
    }
}

// A page the server refused opens once Try again is answered.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class PageTryAgainTest {
    private val server = RefusesTitlesFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { server.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun tryAgainOpensThePage() {
        compose.waitForLead("The Quiet Coast")
        compose.openTheLead()
        compose.waitForFocus("Try again")

        server.answering = true
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        // The year; Play carries the running time and when it ends.
        compose.onNode(hasText("1961")).assertExists()
    }
}

// Back while a page loads returns to Details, and the answer that comes after is dropped.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class PageLoadingBackTest {
    private val app = SlowTitleFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aLateAnswerOpensNothing() {
        compose.waitForLead("The Quiet Coast")
        app.holds = true
        compose.openTheLead()
        compose.waitUntil(TIMEOUT) { compose.onAllNodes(control("Details")).fetchSemanticsNodes().isEmpty() }
        // Back comes while the server is answering, not before Octave has asked.
        assertTrue("the server was asked", app.titleAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))

        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Details")

        app.answerTitle.countDown()
        assertTrue("the server answered", app.titleAnswered.await(TIMEOUT, TimeUnit.MILLISECONDS))
        // Given time to reach the screen, the answer opens no page.
        val opened = runCatching { compose.waitForPagePlay(LATE_ANSWER_WAIT) }.isSuccess
        assertFalse("the late answer opened the page", opened)
        compose.waitForFocus("Details")
    }
}

// A debug build shows the contract's examples only when opened with the extra; otherwise the sample.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DebugLibraryTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun theExtraOpensTheContractsExamples() {
        val library = buildLibrary(context, Intent().putExtra(LIBRARY_EXTRA, "examples"))
        val films = library.films() as Loaded.Ready
        assertEquals(listOf("The Quiet Coast"), films.value.map { it.title })
    }

    @Test
    fun withoutItTheSample() {
        assertSame(SampleLibrary, buildLibrary(context, Intent()))
        assertSame(SampleLibrary, buildLibrary(context, null))
    }
}
