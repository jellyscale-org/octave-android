package dev.octave.tv

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.tv.library.ContractExamples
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
import java.io.File

private const val NEWEST_FILM = "The Quiet Coast"
private const val TWO_LINES = "Nine Winters North"
private const val THREE_LINES =
    "The Extraordinary Lighthouse Keepers of the Northern Coast and Their Long Watch Through Winter"

// Longer than three lines hold at any size, so it ends with an ellipsis.
private const val LONGEST = "$THREE_LINES, $THREE_LINES, $THREE_LINES"

// The top of the TV's safe area, in canvas pixels.
private const val SAFE_TOP = 54f

// Past the half second the other placeholders wait, and past the answer's landing.
private const val WHILE = 45

// How much less room a wide card's lifted ring needs above it than a poster's, whose placeholders stand in its row.
private const val WIDE_CARDS_RISE = 4f

// Whatever title Home leads with, its words stand on Play and grow upward, so the ring and the row below stay where
// the placeholders had them.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = AnswersWhenToldApp::class)
class LeadArrivalTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<AnswersWhenToldApp>()

    @Before
    fun openLoading() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.recreate()
        compose.watch(WHILE)
    }

    @After
    fun answer() = app.answer()

    @Test
    fun aRecentlyAddedTitleArrivesOverPlay() = assertArrivesOverPlay(NEWEST_FILM, examples)

    // It has no line of facts under its title.
    @Test
    fun aTitleToResumeArrivesOverPlay() =
        assertArrivesOverPlay(NEWEST_FILM, ContractExamples(File("../spec/contract/contract.json").readText()))

    @Test
    fun aTitleOnTwoLinesArrivesOverPlay() = assertArrivesOverPlay(TWO_LINES, newestFilmNamed(TWO_LINES))

    @Test
    fun aTitleOnThreeLinesArrivesOverPlay() = assertArrivesOverPlay(THREE_LINES, newestFilmNamed(THREE_LINES))

    @Test
    fun theLongestTitleArrivesOverPlay() = assertArrivesOverPlay(LONGEST, newestFilmNamed(LONGEST))

    // At this size the buttons give way to the title.
    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextTheLongestTitleStaysInsideTheSafeArea() {
        app.answer(with = newestFilmNamed(LONGEST))
        compose.watch(WHILE)

        assertInsideSafeAreaOverPlay(LONGEST)
    }

    private fun assertArrivesOverPlay(title: String, server: ServerCall) {
        val placeholder = compose.drawnRing()!!
        val posters = topOfRow(LOADING_PICTURE_TAG, placeholder)

        app.answer(with = server)
        compose.watch(WHILE)

        val ring = compose.drawnRing()!!
        assertEquals("the ring's top", placeholder.top, ring.top, 1f)
        assertEquals("the ring's foot", placeholder.bottom, ring.bottom, 1f)
        assertEquals("the row's pictures", posters, topOfRow("card-picture", ring), WIDE_CARDS_RISE)
        assertInsideSafeAreaOverPlay(title)
    }

    private fun assertInsideSafeAreaOverPlay(title: String) {
        val words = compose.onNode(hasText(title)).fetchSemanticsNode().boundsInRoot
        val ring = compose.drawnRing()!!
        assertTrue("the title, at $words, is past the safe area's top", words.top >= SAFE_TOP)
        assertTrue("the title, at $words, runs into Play", words.bottom < ring.top)
    }

    // The top of the pictures under Play's ring.
    private fun topOfRow(tag: String, ring: Rect): Float =
        compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.boundsInRoot.top }.filter { it > ring.bottom }.min()
}

// The contract's examples with nothing to continue, whose newest film has another name.
private fun newestFilmNamed(name: String) = ServerCall { path, query ->
    val answer = examples.get(path, query)
    if (answer !is ServerAnswer.Answer) return@ServerCall answer
    ServerAnswer.Answer(answer.status, answer.body.replace(NEWEST_FILM, name))
}
