package dev.octave.tv

import android.content.res.AssetManager
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.TitleData
import dev.octave.tv.pictures.AssetPictures
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleHomeData
import dev.octave.tv.sample.SampleRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LETTERED = "Nine Winters North"
private const val LETTERED_PICTURE = "b-nine-winters.webp"
private const val LETTERED_IN_A_ROW = "East of the Orchard"
private const val LETTERED_ROW_PICTURE = "b-east-orchard.webp"
private const val ORDINARY = "Glasshouse"
private const val DESCRIPTION_START = "A surveyor sent to map"

private const val PAST_ANY_ARRIVAL = 5_000L

private val PICTURE = Fetched.Bytes(solidPicture(Color(0xFF203040), 1920, 1080))

private fun SampleArt.withLettering() = copy(lettered = wide == LETTERED_PICTURE || wide == LETTERED_ROW_PICTURE)

private fun SampleRow.withLettering() = copy(cards = cards.map { it.copy(art = it.art.withLettering()) })

// The sample, where the wide pictures of two titles carry the title's own lettering. `answer` is what the server sends
// for them.
private class LetteredSample(private val answer: () -> Fetched) : Library by SampleLibrary {
    override fun home(): Loaded<List<SampleRow>> =
        Loaded.Ready((SampleLibrary.home() as Loaded.Ready).value.map { it.withLettering() })

    override fun continueWatching(): Loaded<List<SampleCard>> =
        Loaded.Ready(SampleHomeData.continuing.map { it.copy(art = it.art.withLettering()) })

    override fun title(id: String): Loaded<TitleData> {
        val title = SampleLibrary.title(id)
        val film = (title as? Loaded.Ready)?.value as? TitleData.Film ?: return title
        return Loaded.Ready(TitleData.Film(film.page.copy(art = film.page.art.withLettering())))
    }

    override fun pictures(assets: AssetManager): PictureSource = object : PictureSource {
        private val art = AssetPictures(assets)

        override val server = "lettered-sample"

        override suspend fun fetch(name: String): Fetched =
            if (name == LETTERED_PICTURE || name == LETTERED_ROW_PICTURE) answer() else art.fetch(name)
    }
}

// A wide picture that already shows the title: the viewer sees the name once, and a screen reader still says it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class LetteredPictureTest {
    @Volatile
    private var answer: Fetched = PICTURE

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        Pictures.forgetAll()
        TestOctaveApp.configure(library = { LetteredSample { answer } })
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aTitlesPageLeavesTheNameToThePictureUnderAShortDescription() {
        compose.openNineWintersNorth()
        compose.waitForFocus("Resume")

        compose.waitUntil(TIMEOUT) { compose.screen().inkIn(compose.headingBounds(LETTERED)) == 0 }
        assertEquals(1, compose.screen().wordLines(compose.bounds(hasText(DESCRIPTION_START, substring = true))))
        assertTrue("${compose.readingOrder()}", LETTERED in compose.readingOrder())
    }

    @Test
    fun aTitlesPagePrintsTheNameWhereThePictureCannotBeHad() {
        answer = Fetched.Missing
        compose.openNineWintersNorth()
        compose.waitForFocus("Resume")
        compose.mainClock.advanceTimeBy(PAST_ANY_ARRIVAL)

        compose.screen().assertWords(compose.headingBounds(LETTERED))
    }

    @Test
    fun continueWatchingLeavesTheNameToThePictureAndPrintsTheNextOne() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus(LETTERED)
        // Home's picture waits for focus to rest: a wait that draws the screen each frame can run out of time first.
        compose.mainClock.advanceTimeBy(PAST_ANY_ARRIVAL)

        compose.waitUntil(TIMEOUT) { compose.screen().inkIn(compose.headingBounds(LETTERED)) == 0 }
        assertTrue("${compose.readingOrder()}", LETTERED in compose.readingOrder())

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus(ORDINARY)
        compose.screen().assertWords(compose.headingBounds(ORDINARY))
    }

    @Test
    fun aRowOfPostersPrintsTheNameOverThePictureToo() {
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus(LETTERED_IN_A_ROW)

        compose.screen().assertWords(compose.headingBounds(LETTERED_IN_A_ROW))
    }
}

private fun AndroidComposeTestRule<*, *>.headingBounds(title: String): Rect = bounds(hasText(title) and isHeading())

private fun AndroidComposeTestRule<*, *>.bounds(words: SemanticsMatcher): Rect =
    onNode(words).fetchSemanticsNode().boundsInRoot
