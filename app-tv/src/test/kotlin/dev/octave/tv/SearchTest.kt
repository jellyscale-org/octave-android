package dev.octave.tv

import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.contract.Action
import dev.octave.tv.library.Loaded
import dev.octave.tv.sample.SampleTitle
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val harbour = SampleTitle.Film("Harbour Lights", 2026, minutes = null, id = "harbour-lights")
private val lowTide = SampleTitle.Show("Low Tide at Marrow Bay", seasons = null, episodeMinutes = null, year = 2021)
private val signal = SampleTitle.Film("Signal Fires", 2015, minutes = null, id = "signal-fires", label = "Director's Cut")
private val hum = SampleTitle.Film("Hum", 2019, minutes = null, id = "hum")

// Search with a remote and a keyboard: it searches once the keys settle, the latest query wins, results come in the
// server's order with their kind, more load near the end, and each state says what happened.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SearchTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // The keys type into the field, and the search goes once they have settled for 300 ms: one search, not one a key.
    @Test
    fun theKeysTypeAndTheSearchWaitsForThemToSettle() {
        val library = SearchingLibrary { _, _ -> found(harbour, lowTide, signal) }
        compose.openSearch(library)
        compose.assertFocused("a")
        assertTrue(compose.hasWords("Search by title, director or cast."))

        compose.mainClock.autoAdvance = false
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(SETTLING_MS - 100)
        assertTrue(compose.hasWords("ab"))
        assertEquals("nothing is asked while the keys settle", emptyList<Any>(), library.asked)

        compose.mainClock.advanceTimeBy(200)
        compose.mainClock.autoAdvance = true
        compose.waitUntil(TIMEOUT) { compose.hasWords("Signal Fires") }
        assertEquals(listOf("ab" to null), library.asked)
    }

    // Results mix films and shows, so each says its kind and year, and a film's label after them.
    @Test
    fun eachResultSaysItsKindYearAndLabel() {
        compose.openSearch(SearchingLibrary { _, _ -> found(harbour, lowTide, signal) })
        compose.type("har")

        compose.waitForCard("Signal Fires")
        compose.card("Harbour Lights").assertContentDescriptionContains("Film, 2026", substring = true)
        compose.card("Low Tide at Marrow Bay").assertContentDescriptionContains("Show, 2021", substring = true)
        compose.card("Signal Fires").assertContentDescriptionContains("Film, 2015, Director's Cut", substring = true)
        compose.onNode(hasText("Results for har")).assertDoesNotExist()
        assertTrue(compose.announced("Results for har"))
    }

    // A slow answer to an older query never takes the place of a newer one's.
    @Test
    fun aSlowOlderAnswerNeverReplacesANewerOne() {
        val library = SearchingLibrary { query, _ -> if (query == "h") found(hum) else found(harbour) }
        library.hold("h")
        compose.openSearch(library)
        compose.type("h")
        compose.waitUntil(TIMEOUT) { library.asked.isNotEmpty() }

        compose.type("a")
        compose.waitUntil(TIMEOUT) { compose.hasWords("Harbour Lights") }
        library.letGo("h")
        compose.waitUntil(TIMEOUT) { library.asked.size == 2 }
        Thread.sleep(ANSWER_MS)
        compose.waitForIdle()

        assertTrue(compose.hasWords("Harbour Lights"))
        assertFalse("the older answer showed", compose.hasWords("Hum"))
    }

    // More results load, 60 at a time, as the last row comes into view; the list changing under the cursor searches
    // again from the start without a word.
    @Test
    fun moreLoadNearTheEndAndAChangedListSearchesAgainSilently() {
        val first = List(6) { film("First $it") }
        val second = List(3) { film("Second $it") }
        var changed = false
        val library = SearchingLibrary { _, from ->
            when {
                from == null -> found(*first.toTypedArray(), next = "page-2")
                !changed -> Loaded.Problem("list-changed", Action.RELOAD).also { changed = true }
                else -> found(*second.toTypedArray())
            }
        }
        compose.openSearch(library)
        compose.type("film")
        compose.waitForCard("First 0")

        compose.focusResults()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitUntil(TIMEOUT) { library.asked.size == 4 }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Second 0")

        assertEquals(listOf("film" to null, "film" to "page-2", "film" to null, "film" to "page-2"), library.asked)
        assertFalse(compose.hasWords("Couldn’t search right now."))
    }

    // A search that fails says so, with Try again focused. Try again keeps focus while it asks, and pressing it again
    // meanwhile asks nothing more; a second failure leaves focus there, and results take it to the first.
    @Test
    fun tryAgainKeepsFocusUntilResultsCome() {
        var failing = true
        val library = SearchingLibrary { _, _ -> if (failing) Loaded.Problem("failed", Action.RETRY) else found(hum) }
        compose.openSearch(library)
        compose.type("hum")
        compose.waitForFocus("Try again")
        assertTrue(compose.hasWords("Couldn’t search right now."))

        compose.press(KEYCODE_BACK)
        compose.assertFocused("a")
        compose.focusResults()
        compose.assertFocused("Try again")

        compose.typeKey(KeyEvent.KEYCODE_ENTER, alphabeticKeyboard())
        compose.waitUntil(TIMEOUT) { library.asked.size == 2 }
        Thread.sleep(ANSWER_MS)
        compose.waitForIdle()
        compose.assertFocused("Try again")

        failing = false
        library.hold("hum")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { library.asked.size == 3 }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Try again")
        assertTrue("the failure gave way while asking", compose.hasWords("Couldn’t search right now."))
        assertFalse(compose.hasWords("No matches for “hum”"))
        assertFalse(compose.announced("No matches for hum"))
        library.letGo("hum")
        compose.waitForFocus("Hum")
        assertEquals("a press while asking asked again", 3, library.asked.size)
    }

    // A silent search again from the start that finds fewer titles than before takes focus from a result that has
    // gone back to the keys.
    @Test
    fun aResultGoneInASilentSearchAgainReturnsFocusToTheKeys() {
        var firstPages = 0
        val pageTwo = CountDownLatch(1)
        val library = SearchingLibrary { _, from ->
            when {
                from == null && firstPages++ == 0 -> found(*List(6) { film("First $it") }.toTypedArray(), next = "page-2")
                from == null -> found(film("First 0"))
                else -> Loaded.Problem("list-changed", Action.RELOAD).also { pageTwo.await(HOLD_SECONDS, SECONDS) }
            }
        }
        compose.openSearch(library)
        compose.type("film")
        compose.waitForCard("First 5")
        compose.focusResults()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("First 3")

        // The next page finds the list changed, and the search again from the start finds one title.
        pageTwo.countDown()
        compose.waitUntil(TIMEOUT) { library.asked.size == 3 }
        compose.waitForFocus("f")
        assertFalse(compose.hasWords("First 3"))
    }

    // Back to the keys while Try again asks leaves focus there when the results come.
    @Test
    fun resultsAfterTryAgainLeaveFocusOnTheKeysTheViewerWentBackTo() {
        var failing = true
        val library = SearchingLibrary { _, _ -> if (failing) Loaded.Problem("failed", Action.RETRY) else found(hum) }
        compose.openSearch(library)
        compose.type("hum")
        compose.waitForFocus("Try again")

        failing = false
        library.hold("hum")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { library.asked.size == 2 }
        compose.press(KEYCODE_BACK)
        compose.assertFocused("a")
        library.letGo("hum")
        compose.waitForCard("Hum")
        compose.assertFocused("a")
    }

    // A result of the last search, focused while the next one loads, gives focus to the keys when the next finds
    // nothing.
    @Test
    fun anEarlierResultFocusedWhileTheNextSearchLoadsGivesFocusBack() {
        val library = SearchingLibrary { query, _ -> if (query == "har") found(harbour, lowTide, signal) else found() }
        compose.openSearch(library)
        compose.type("har")
        compose.waitForCard("Signal Fires")
        library.hold("harx")
        compose.type("x")
        compose.waitUntil(TIMEOUT) { library.asked.size == 2 }
        compose.focusResults()
        compose.assertFocused("Harbour Lights")

        library.letGo("harx")
        compose.waitUntil(TIMEOUT) { compose.hasWords("No matches for “harx”") }
        compose.assertFocused("f")
    }

    // Keys typed from a result and then Enter on a keyboard search at once, rather than open the result.
    @Test
    fun enterAfterTypingFromAResultSearches() {
        val library = SearchingLibrary { query, _ -> if (query == "har") found(harbour) else found(hum) }
        compose.openSearch(library)
        compose.type("har")
        compose.waitForCard("Harbour Lights")
        compose.focusResults()

        compose.mainClock.autoAdvance = false
        compose.type("x")
        compose.typeKey(KeyEvent.KEYCODE_ENTER, alphabeticKeyboard())
        compose.mainClock.autoAdvance = true
        compose.waitForCard("Hum")
        assertEquals(listOf("har" to null, "harx" to null), library.asked)
    }

    // Typing on a keyboard while a result has focus searches again, and focus goes back to the keys rather than being
    // lost with the result it was on.
    @Test
    fun typingFromTheResultsReturnsFocusToTheKeys() {
        compose.openSearch(SearchingLibrary { query, _ -> if (query == "har") found(harbour) else found() })
        compose.type("har")
        compose.waitForCard("Harbour Lights")
        compose.focusResults()
        compose.assertFocused("Harbour Lights")

        compose.type("x")
        compose.waitUntil(TIMEOUT) { compose.hasWords("No matches for “harx”") }
        compose.assertFocused("f")
    }

    // Nothing found says so and what to try; a query with no letter or digit finds nothing without asking; an emptied
    // field shows the hint again at once.
    @Test
    fun nothingFoundSaysWhatToTry() {
        val library = SearchingLibrary { _, _ -> found() }
        compose.openSearch(library)
        compose.type("zzqx")
        compose.waitUntil(TIMEOUT) { compose.hasWords("No matches for “zzqx”") }
        assertTrue(compose.hasWords("Try part of a title, or a director’s or actor’s name."))
        assertTrue(compose.announced("No matches for zzqx"))

        repeat(4) { compose.typeKey(KeyEvent.KEYCODE_DEL) }
        compose.type("!?")
        compose.waitUntil(TIMEOUT) { compose.hasWords("No matches for “!?”") }
        assertEquals(listOf("zzqx" to null), library.asked)

        repeat(2) { compose.typeKey(KeyEvent.KEYCODE_DEL) }
        assertTrue(compose.hasWords("Search by title, director or cast."))
    }

    // Enter on a connected keyboard searches at once, without the wait; a remote's Select sent as Enter still presses
    // the focused key.
    @Test
    fun enterOnAKeyboardSearchesAtOnce() {
        val library = SearchingLibrary { _, _ -> found(hum) }
        compose.openSearch(library)
        compose.mainClock.autoAdvance = false
        compose.type("hum")
        compose.typeKey(KeyEvent.KEYCODE_ENTER, alphabeticKeyboard())
        compose.mainClock.advanceTimeByFrame()
        compose.waitUntil(TIMEOUT) { library.asked.isNotEmpty() }
        assertEquals(listOf("hum" to null), library.asked)

        compose.typeKey(KeyEvent.KEYCODE_ENTER)
        compose.mainClock.autoAdvance = true
        compose.waitUntil(TIMEOUT) { library.asked.size == 2 }
        assertEquals("huma" to null, library.asked.last())
    }

    // A search the server answers with sign-in ends the TV's sign-in, as any other list does.
    @Test
    fun aSearchThatAsksToSignInEndsTheSignIn() {
        var ended = false
        compose.openSearch(SearchingLibrary { _, _ -> Loaded.Problem("not-signed-in", Action.SIGN_IN) }) { ended = true }
        compose.type("hum")

        compose.waitUntil(TIMEOUT) { ended }
    }

    // A failure the server asks its operator about names the signed-in server by its address.
    @Test
    fun aFailureForTheOperatorNamesTheServer() {
        val library = SearchingLibrary { _, _ -> Loaded.Problem("unavailable", Action.ASK_OPERATOR) }
        compose.openSearch(library, server = "media.example.com")
        compose.type("hum")

        compose.waitUntil(TIMEOUT) { compose.hasWords("Ask whoever runs media.example.com.") }
        assertTrue(compose.hasWords("Couldn’t search right now."))
        compose.onNode(control("Try again")).assertDoesNotExist()
    }

    // The server signing the TV out while more results load ends the TV's sign-in too.
    @Test
    fun signInEndedOnALaterPageEndsTheSignIn() {
        var ended = false
        val library = SearchingLibrary { _, from ->
            if (from == null) found(hum, next = "page-2") else Loaded.Problem("not-signed-in", Action.SIGN_IN)
        }
        compose.openSearch(library) { ended = true }
        compose.type("hum")

        compose.waitUntil(TIMEOUT) { ended }
    }

    // A dead key on a keyboard, an accent waiting for its letter, types nothing by itself.
    @Test
    fun aDeadKeyTypesNothingByItself() {
        compose.openSearch(SearchingLibrary())
        compose.type("e")
        compose.runOnUiThread { compose.activity.dispatchKeyEvent(DeadKey()) }
        compose.waitForIdle()

        assertTrue(compose.hasWords("e"))
        compose.assertFocused("a")
    }

    // The field takes at most 100 characters.
    @Test
    fun theFieldTakesAHundredCharacters() {
        val library = SearchingLibrary { _, _ -> found() }
        compose.openSearch(library)
        compose.type("a".repeat(105))
        compose.waitUntil(TIMEOUT) { library.asked.isNotEmpty() }

        assertEquals(listOf("a".repeat(100) to null), library.asked)
    }
}

private const val SETTLING_MS = 300L

// A keyboard's dead key for an acute accent, as Android reports it before the letter it goes on.
private class DeadKey : KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_APOSTROPHE) {
    override fun getUnicodeChar(): Int = KeyCharacterMap.COMBINING_ACCENT or ACUTE_ACCENT
}

private const val ACUTE_ACCENT = 0x0301

private fun film(name: String) = SampleTitle.Film(name, 2020, minutes = null, id = name)
