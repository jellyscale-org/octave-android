package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.contract.Action
import dev.octave.tv.home.HOLD_SELECT_MS
import dev.octave.tv.library.Library
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.readyValue
import dev.octave.tv.sample.SampleTitle
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Films and Shows narrowed by Not watched yet and by a genre.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class GridFiltersTest {
    private val app = GenresFixture(atHand = true)

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
    }

    @Test
    fun theLineRunsFromNotWatchedYetThroughGenreToSort() {
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Not watched yet")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Genre: any")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Sort: Title, A to Z")
    }

    @Test
    fun notWatchedYetHidesWatchedTitlesAndKeepsFocus() {
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_UP)
        notWatched().assertIsOff()

        compose.press(KEYCODE_DPAD_CENTER)

        notWatched().assertIsOn()
        compose.assertFocused("Not watched yet")
        assertCount("34 films")
        // The list starts again from its top.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Bumper Cars")
    }

    @Test
    fun aTitleFinishedUnderNotWatchedYetStaysUntilTheListNextLoads() {
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Bumper Cars")

        val select = compose.holdDown(KEYCODE_DPAD_CENTER, repeats = 0, everyMillis = 50)
        select.keep(HOLD_SELECT_MS + 100)
        select.release()
        compose.assertFocused("Mark as watched")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Bumper Cars")
        assertCount("34 films")
        compose.press(KEYCODE_DPAD_UP)
        repeat(2) { compose.press(KEYCODE_DPAD_CENTER) }
        assertCount("33 films")
    }

    @Test
    fun aGenreChosenNarrowsTheListAndItsLetters() {
        chooseComedy()

        compose.assertFocused("Genre: Comedy")
        assertCount("4 films")
        compose.press(KEYCODE_DPAD_DOWN)
        listOf("Copper Sky", "Hum", "Ironwood", "Tape 7").forEachIndexed { index, film ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            compose.assertFocused(film)
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to T")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Jump to I")
    }

    @Test
    fun aTitleMustMatchBothFilters() {
        chooseComedy()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)

        assertCount("2 films")
    }

    @Test
    fun theGenreMenuOpensOnTheOneInUseAndBackChangesNothing() {
        chooseComedy()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Comedy")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Any genre")

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Genre: Comedy")
        assertCount("4 films")
    }

    // Select, Down and Select pressed before the menu is drawn choose its first genre.
    @Test
    fun quickPressesChooseAGenre() {
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)

        compose.assertFocused("Genre: Comedy")
    }

    @Test
    fun whereNothingIsLeftShowAllTurnsBothFiltersOff() {
        chooseWesternsNotWatched()
        compose.onNode(hasText("No Western films left to watch")).assertExists()
        compose.assertFocused("Not watched yet")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Show all films")
        // Up goes back to the filter used last, and Left from the button to the menu.
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Not watched yet")
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Bumper Cars")
        notWatched().assertIsOff()
        compose.onNode(control("Genre: any")).assertExists()
        assertCount("39 films")
    }

    @Test
    fun aScreenReaderSaysEachNewCountOnce() = assertNewCountsAreSaid()

    // Here the line of filters is part of the list, and scrolls.
    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextAScreenReaderSaysEachNewCountOnce() = assertNewCountsAreSaid()

    @Test
    fun theCountIsNotSaidAgainOnTheWayBackFromATitle() {
        chooseComedy()
        compose.press(KEYCODE_DPAD_DOWN)

        val said = compose.saidDuring {
            compose.press(KEYCODE_DPAD_CENTER)
            compose.press(KEYCODE_BACK)
        }

        compose.assertFocused("Copper Sky")
        assertEquals(emptyList<String>(), said.filter { it.endsWith("films") })
    }

    @Test
    fun filmsAndShowsKeepTheirOwnFilters() {
        chooseComedy()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(control("Genre: any")).assertExists()
        assertCount("27 shows")

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(control("Genre: Comedy")).assertExists()
        assertCount("4 films")
    }

    @Test
    fun theFiltersStayThroughATitlesPage() {
        chooseComedy()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Hum")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(control("Genre: Comedy")).assertDoesNotExist()

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Hum")
        compose.onNode(control("Genre: Comedy")).assertExists()
    }

    @Test
    fun openingOctaveAgainClearsTheFilters() {
        chooseComedy()

        compose.openAfterItsProcessEnded(compose.activityRule.scenario)

        compose.onNode(control("Genre: Comedy")).assertDoesNotExist()
        compose.onNode(control("Genre: any")).assertExists()
        assertCount("39 films")
    }

    private fun notWatched() = compose.onNode(control("Not watched yet"))

    private fun chooseComedy() {
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // The only western has been watched.
    private fun chooseWesternsNotWatched() {
        chooseWesterns()
        leaveOutTheWatched()
    }

    private fun chooseWesterns() {
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(GENRES.size) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Genre: Western")
    }

    private fun leaveOutTheWatched() {
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun assertNewCountsAreSaid() {
        assertEquals(listOf("1 film"), compose.saidDuring { chooseWesterns() })
        assertEquals(listOf("0 films"), compose.saidDuring { leaveOutTheWatched() })
    }

    private fun assertCount(words: String) {
        compose.onNode(hasContentDescription(words)).assertExists()
    }
}

// The same, from a server that takes its time over the narrowed list, or refuses it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class GridFiltersLoadingTest {
    private val app = GenresFixture(atHand = false)

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
        compose.waitForFocus("Bumper Cars")
        compose.press(KEYCODE_DPAD_UP)
    }

    @Test
    fun downWhileTheTitlesLoadGoesToTheFirstOnceItComes() {
        val answer = app.holdNarrowed()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Not watched yet")

        answer.countDown()

        compose.waitForFocus("Bumper Cars")
    }

    @Test
    fun aRefusedListOffersTryAgainAndLeavesTheLineInReach() {
        app.refuses = true
        val refused = compose.saidDuring {
            compose.press(KEYCODE_DPAD_CENTER)
            compose.waitForFocus("Try again")
        }
        assertEquals(emptyList<String>(), refused.filter { it.endsWith("films") })
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Not watched yet")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Try again")

        app.refuses = false
        val found = compose.saidDuring {
            compose.press(KEYCODE_DPAD_CENTER)
            compose.waitForFocus("Bumper Cars")
        }

        assertEquals(listOf("34 films"), found)
        compose.onNode(control("Not watched yet")).assertIsOn()
    }
}

private val GENRES = mapOf(
    "Comedy" to setOf("Copper Sky", "Hum", "Ironwood", "Tape 7", "Crumb", "Fieldwork"),
    "Drama" to setOf("Bumper Cars", "Hum", "The Long Quiet", "Atlas of Small Things"),
    "Western" to setOf("Ironwood"),
)

// The sample's titles with genres, narrowed as the server does it.
internal class GenresFixture(private val atHand: Boolean) {
    @Volatile var refuses = false
    @Volatile private var narrowed: CountDownLatch? = null
    private val finished = ConcurrentHashMap.newKeySet<String>()

    private val library: Library = object : Library by SampleLibrary {
        override val atHand = this@GenresFixture.atHand

        override fun films(filters: ListFilters) = narrow(filters, SampleLibrary.films(filters))

        override fun shows(filters: ListFilters) = narrow(filters, SampleLibrary.shows(filters))

        override fun filmGenres() = GENRES.keys.toList()

        override fun showGenres() = GENRES.keys.toList()

        override fun setTitleWatched(titleId: String, watched: Boolean): Loaded<Unit> {
            finished += titleId
            return Loaded.Ready(Unit)
        }
    }

    fun install() = TestOctaveApp.configure(library = { library })

    // The narrowed lists wait until the test lets them through.
    fun holdNarrowed() = CountDownLatch(1).also { narrowed = it }

    private fun narrow(filters: ListFilters, titles: Loaded<List<SampleTitle>>): Loaded<List<SampleTitle>> {
        if (!filters.any) return titles
        narrowed?.await(TIMEOUT, TimeUnit.MILLISECONDS)
        if (refuses) return Loaded.Problem("unavailable", Action.RETRY)
        val left = titles.readyValue().orEmpty().filterNot { filters.notWatched && it.id in finished }
        val genre = filters.genre ?: return Loaded.Ready(left)
        return Loaded.Ready(left.filter { it.title in GENRES.getValue(genre) })
    }
}
