package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.catalog.PictureMark
import dev.octave.contract.DeviceStatement
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.PictureContext
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleRow
import dev.octave.design.R as SharedR
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val cwFilm = SampleCard(
    "Glasshouse",
    SampleKind.Film(2023, minutes = 110),
    note = null,
    progress = SampleProgress(watched = 0.4f, minutesLeft = 40, started = true),
    id = "cw-film",
)
private val cwShow = SampleCard(
    "Harbour",
    SampleKind.Show(seasons = 2, year = 2022),
    note = null,
    progress = SampleProgress(watched = 0.25f, minutesLeft = 38, started = true),
    id = "cw-show",
    firstEpisode = SampleFirstEpisode(season = 2, number = 4, minutes = 50, id = "cw-ep-4", name = "Storm"),
)
private val recentFilm = SampleCard("Meridian", SampleKind.Film(2024, minutes = 95), note = null, id = "recent-film")
private val recentShow = SampleCard("Tidewater", SampleKind.Show(seasons = 1, year = 2023), note = null, id = "recent-show")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class PictureMarksScreenTest {
    private val requests = Collections.synchronizedList(mutableListOf<List<String>>())

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        requests.clear()
        TestOctaveApp.configure(library = {
            object : Library by SampleLibrary {
                override val atHand = true
                override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(listOf(cwFilm, cwShow))
                override fun home(): Loaded<List<SampleRow>> = Loaded.Ready(
                    listOf(SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(recentFilm, recentShow))),
                )
                override suspend fun pictureContext() =
                    PictureContext(DeviceStatement(delivery = listOf("file")), "eng", null)

                override fun unconvertedPictures(titleIds: List<String>, context: PictureContext): Map<String, PictureMark?> {
                    requests.add(titleIds)
                    return mapOf(
                        "cw-film" to PictureMark.FourKDolbyVision,
                        "cw-ep-4" to PictureMark.FourKHdr,
                        "recent-film" to PictureMark.FourK,
                        "recent-show" to PictureMark.FourKDolbyVision,
                    )
                }
            }
        })
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun continueWatchingIsAskedFirstAndMarksShowOnResumeAndPosterRowsOnly() {
        compose.openWithRemote(compose.activityRule.scenario)
        // The second request follows the first answer, which comes back on Android's main queue: only waiting for idle
        // runs that here.
        compose.waitUntil(5_000) {
            compose.waitForIdle()
            requests.size >= 2
        }

        // Continue watching was asked first, using film id and episode id (never the show id).
        assertEquals(listOf("cw-film", "cw-ep-4"), requests[0])
        assertEquals(listOf("recent-film"), requests[1])

        // Moving focus down and back up picks up the Resume button's mark.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Meridian")
        compose.onNode(hasText("Film · 2024 · 4K\u00A0", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("Film · 2024 · 4K", substring = true)).assertIsDisplayed()

        // Shows never display a mark.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Tidewater")
        compose.onNode(hasText("Dolby", substring = true)).assertDoesNotExist()

        // Back up to Continue watching: Resume button ends with 4K Dolby Vision.
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Resume")
        compose.onNode(
            hasContentDescription("Resume", substring = true) and hasContentDescription("4K Dolby Vision", substring = true),
        ).assertIsDisplayed()

        // Recreating the activity keeps cached marks and does not ask for the same titles again.
        compose.activityRule.scenario.recreate()
        compose.waitForFocus("Resume")
        assertEquals(listOf(listOf("cw-film", "cw-ep-4"), listOf("recent-film")), requests.toList())
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class PictureMarksLateAnswerScreenTest {
    private var gate = CountDownLatch(1)
    private var answered = CountDownLatch(1)

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        gate = CountDownLatch(1)
        answered = CountDownLatch(1)
        TestOctaveApp.configure(library = {
            object : Library by SampleLibrary {
                override val atHand = true
                override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(listOf(cwFilm))
                override fun home(): Loaded<List<SampleRow>> = Loaded.Ready(
                    listOf(SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(recentFilm))),
                )
                override suspend fun pictureContext() =
                    PictureContext(DeviceStatement(delivery = listOf("file")), "eng", null)

                override fun unconvertedPictures(titleIds: List<String>, context: PictureContext): Map<String, PictureMark?> {
                    if ("cw-film" in titleIds) {
                        gate.await(5, TimeUnit.SECONDS)
                        answered.countDown()
                    }
                    return mapOf("cw-film" to PictureMark.FourKHdr)
                }
            }
        })
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun lateMarkOnResumeStaysOutUntilFocusLeavesAndReturns() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")
        // Not arrived yet: Resume has no mark.
        compose.onNode(hasContentDescription("4K HDR", substring = true)).assertDoesNotExist()

        gate.countDown()
        assertTrue(answered.await(5, TimeUnit.SECONDS))
        compose.waitForIdle()
        // Still on Resume: late mark stays out so the button never grows or shifts neighbors.
        compose.onNode(
            hasContentDescription("Resume", substring = true) and hasContentDescription("4K HDR", substring = true),
        ).assertDoesNotExist()

        // Leave Continue watching and return: now the mark is shown.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Meridian")
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Resume")
        compose.onNode(
            hasContentDescription("Resume", substring = true) and hasContentDescription("4K HDR", substring = true),
        ).assertIsDisplayed()
    }
}
