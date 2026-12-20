package dev.octave.tv

import android.app.Activity
import android.content.Intent
import android.content.pm.ResolveInfo
import android.speech.RecognizerIntent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_ENTER
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.sample.SampleGridData
import dev.octave.tv.sample.SampleTitle
import dev.octave.contract.Action
import dev.octave.tv.library.Loaded
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The sample's own films, whose pages open.
private val films = SampleGridData.films.filterIsInstance<SampleTitle.Film>().take(4)

// Search with the remote alone: every key reached, Right into the results and Left back, Back a step at a time to
// Home, and a result's page closing back onto that result with the query as it was.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SearchNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Every key is reached with the D-pad, the wide keys on the last row, and Left from the first column reaches the
    // menu's Search row. With no speech recognizer on the TV there is no Voice.
    @Test
    fun everyKeyIsReachedWithTheRemote() {
        compose.openSearch(SearchingLibrary())
        compose.assertFocused("a")
        val rows = listOf("a", "g", "m", "s", "y", "4", "Space")
        rows.drop(1).forEach { key ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocused(key)
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Delete")
        compose.onNode(control("Voice")).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Search")
    }

    // Right from the last column enters the results; Left from their first column returns to that row's end. Back
    // goes from the results to the key last used, from the keys to the menu's Search row, and from there to Home,
    // whose row keeps focus as Home is drawn.
    @Test
    fun backStepsFromResultsToKeysToTheRailToHome() {
        compose.openSearch(SearchingLibrary { _, _ -> found(*films.toTypedArray()) })
        compose.press(KEYCODE_DPAD_DOWN)
        compose.type("i")
        compose.waitForCard(films.first().title)
        compose.focusResults()
        compose.assertFocused(films.first().title)

        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("l")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused(films[1].title)

        compose.press(KEYCODE_BACK)
        compose.assertFocused("l")
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Search")
        compose.card("Search").assertIsSelected()
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Home")
        compose.onNode(control("a")).assertDoesNotExist()
        compose.card("Home").assertIsSelected()
    }

    // A result opens its title's page; Back closes the page onto that result, with the query and results intact.
    @Test
    fun aResultsPageClosesBackOntoThatResult() {
        compose.openSearch(SearchingLibrary { _, _ -> found(*films.toTypedArray()) })
        compose.type("the")
        compose.waitForCard(films[1].title)
        compose.focusResults()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused(films[1].title)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.press(KEYCODE_BACK)

        compose.waitForFocus(films[1].title)
        assertTrue(compose.hasWords("the"))
    }

    // Enter on a connected keyboard opens the focused result's page, as Select does.
    @Test
    fun enterOnAKeyboardOpensTheFocusedResult() {
        val library = SearchingLibrary { _, _ -> found(*films.toTypedArray()) }
        compose.openSearch(library)
        compose.type("the")
        compose.waitForCard(films.first().title)
        compose.focusResults()

        compose.typeKey(KEYCODE_ENTER, alphabeticKeyboard())
        compose.waitForPagePlay()
        assertEquals(listOf("the" to null), library.asked)
    }

    // Keys typed just before a result is opened settle under its page: the page stays, and Back closes it onto
    // Search with focus on a control.
    @Test
    fun aSearchSettlingUnderAnOpenPageKeepsThePage() {
        val library = SearchingLibrary { _, _ -> found(*films.toTypedArray()) }
        compose.openSearch(library)
        compose.type("the")
        compose.waitForCard(films.first().title)
        compose.focusResults()

        compose.mainClock.autoAdvance = false
        compose.type("x")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = true
        compose.waitForPagePlay()
        compose.waitUntil(TIMEOUT) { library.asked.size == 2 }
        compose.waitForIdle()
        // The settling search leaves focus on the page's Play.
        compose.waitForPagePlay()

        compose.press(KEYCODE_BACK)
        compose.waitUntil(TIMEOUT) { compose.hasWords("thex") }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() != null }
    }

    // A result gone while its page was open, the list having changed under the search, leaves Back on the keys.
    @Test
    fun aResultGoneUnderItsPageLeavesBackOnTheKeys() {
        var firstPages = 0
        val pageTwo = CountDownLatch(1)
        val library = SearchingLibrary { _, from ->
            when {
                from == null && firstPages++ == 0 -> found(*films.toTypedArray(), next = "page-2")
                from == null -> found(films.first())
                else -> Loaded.Problem("list-changed", Action.RELOAD).also { pageTwo.await(HOLD_SECONDS, SECONDS) }
            }
        }
        compose.openSearch(library)
        compose.type("the")
        compose.waitForCard(films[3].title)
        compose.focusResults()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(films[3].title)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()

        pageTwo.countDown()
        compose.waitUntil(TIMEOUT) { library.asked.size == 3 }
        Thread.sleep(ANSWER_MS)
        compose.press(KEYCODE_BACK)

        compose.waitForFocus("f")
        assertFalse(compose.hasWords(films[3].title))
    }

    // Search chosen again, over itself or over Settings, takes focus and the remote at once.
    @Test
    fun searchOpenedAgainTakesTheRemote() {
        compose.openSearch(SearchingLibrary())
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("b")

        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords("Settings") }
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(4) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("a")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("g")
    }

    // Without Voice, Delete ends the last row: Right from it goes to the results, and with none stays put.
    @Test
    fun rightFromDeleteGoesToTheResults() {
        compose.openSearch(SearchingLibrary { _, _ -> found(*films.toTypedArray()) })
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Delete")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Delete")

        compose.type("the")
        compose.waitForCard(films.first().title)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused(films.first().title)
    }

    // Right from the menu returns to what had focus in Search.
    @Test
    fun rightFromTheMenuReturnsToSearch() {
        compose.openSearch(SearchingLibrary())
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Search")

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("b")
    }

    // The results move a row at a time with the focused row at the top: quick presses never skip a row, and the
    // focused card's words stay whole inside the safe area, on the last row too, while more are coming.
    @Test
    fun quickDownsMoveOneRowEachAndTheFocusedCardStaysWhole() {
        val many = SampleGridData.films.take(12)
        val library = SearchingLibrary { _, from ->
            if (from == null) found(*many.toTypedArray(), next = "more") else found()
        }
        compose.openSearch(library)
        compose.type("o")
        compose.waitForCard(many.first().title)
        library.hold("o")
        compose.focusResults()

        compose.pressTogether(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)
        compose.assertFocused(many[6].title)
        compose.assertFocusedCaption()
        assertTrue(compose.focusedBounds().bottom <= SAFE_FOOT)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(many[9].title)
        compose.assertFocusedCaption()
        assertTrue(compose.focusedBounds().bottom <= SAFE_FOOT)
        library.letGo("o")
    }

    // Where the TV recognizes speech, Voice is a key: what is heard fills the field and is searched for at once.
    @Test
    fun voiceFillsTheFieldWithWhatWasHeard() {
        val listen = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        shadowOf(compose.activity.packageManager).addResolveInfoForIntent(listen, ResolveInfo())
        val library = SearchingLibrary { _, _ -> found(films.first()) }
        compose.openSearch(library)
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Voice")

        compose.press(KEYCODE_DPAD_CENTER)
        val cancelled = shadowOf(compose.activity).nextStartedActivityForResult
        val partly = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("iro"))
        compose.runOnUiThread {
            shadowOf(compose.activity).receiveResult(cancelled.intent, Activity.RESULT_CANCELED, partly)
        }
        compose.waitForIdle()
        assertFalse("a cancelled listen filled the field", compose.hasWords("iro"))

        compose.press(KEYCODE_DPAD_CENTER)
        val asked = shadowOf(compose.activity).nextStartedActivityForResult
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, asked.intent.action)
        val heard = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("iron wood"))
        compose.runOnUiThread { shadowOf(compose.activity).receiveResult(asked.intent, Activity.RESULT_OK, heard) }

        compose.waitUntil(TIMEOUT) { library.asked.isNotEmpty() }
        assertEquals(listOf("iron wood" to null), library.asked)
        assertTrue(compose.hasWords("iron wood"))
        assertFalse(compose.hasWords("Search by title, director or cast."))
    }
}
