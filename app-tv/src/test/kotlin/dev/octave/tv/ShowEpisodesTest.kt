package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Color
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Library
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PICTURE_TIER_MEDIUM
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

private const val EPISODES_ADDRESS = "media.example.com"
private const val EPISODES_SOURCES = "Facts and pictures come from $EPISODES_ADDRESS, which may take them from TMDB."

private const val STILL_1 =
    "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/still/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M"
private const val STILL_2 =
    "/api/stream/v1/pictures/6eb97db7-0e14-4f7e-a883-38f7173f875f/still/M1No5Kj2Gh0fWu6Ey9Rs3AcZp7Tn1kL4xJm2d0bVb8q"
private const val STILL_FAILING =
    "/api/stream/v1/pictures/7eb97db7-0e14-4f7e-a883-38f7173f875f/still/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"

private fun stillPng(color: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(color)
    return ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        out.toByteArray()
    }
}

private fun recordingPictures(
    available: Map<String, ByteArray>,
    asked: MutableList<Pair<String, Int?>>,
): PictureSource = object : PictureSource {
    override val server: String get() = "episode-pictures-test"

    override suspend fun fetch(name: String): Fetched = fetch(name, widthTier = null)

    override suspend fun fetch(name: String, widthTier: Int?): Fetched {
        asked.add(name to widthTier)
        val bytes = available[name] ?: return Fetched.Missing
        return Fetched.Bytes(bytes)
    }
}

private fun episodeLibrary(showJson: String, pictures: PictureSource): Library {
    val homeFilms = """{"films":[],"next":null}"""
    val homeShows = """{"shows":[{"id":"show-1","name":"Harbor Light","poster":null,"widePicture":null,"year":2023}],"next":null}"""
    val continuing = """{"entries":[]}"""
    val client = ServerCall { path, _ ->
        when {
            path.endsWith("/films") -> ServerAnswer.Answer(200, homeFilms)
            path.endsWith("/shows") -> ServerAnswer.Answer(200, homeShows)
            path.endsWith("/continue-watching") -> ServerAnswer.Answer(200, continuing)
            path.endsWith("/titles/show-1") -> ServerAnswer.Answer(200, showJson)
            else -> ServerAnswer.Answer(200, "{}")
        }
    }
    return CatalogLibrary(Catalog(client), address = { EPISODES_ADDRESS }, posters = pictures)
}

private fun showWithEpisodes(episodesJson: String): String = """{
  "id": "show-1",
  "kind": "show",
  "name": "Harbor Light",
  "poster": null,
  "widePicture": null,
  "year": 2023,
  "seasons": [
    {
      "id": "s-1",
      "name": null,
      "number": 1,
      "specials": false,
      "episodes": $episodesJson
    }
  ]
}"""

private const val EP_BASE =
    """"lastNumber":null,"seasonName":null,"seasonNumber":1,"seasonSpecials":false,"showName":"Harbor Light""""

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class PartialEpisodeSeasonTest {
    private val asked = CopyOnWriteArrayList<Pair<String, Int?>>()
    private val png = stillPng(Color.rgb(40, 90, 130))

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        Pictures.forgetAll()
        asked.clear()
        TestOctaveApp.configure(
            library = {
                episodeLibrary(
                    showWithEpisodes(
                        """[
                          {"id":"ep-1","name":"Signal","number":1,"ready":true,$EP_BASE,"description":"Line one\n\u202ELine two.","still":"$STILL_1","lengthMs":3180000},
                          {"id":"ep-2","name":"Fog","number":2,"ready":true,$EP_BASE},
                          {"id":"ep-3","name":"Gale","number":3,"ready":true,$EP_BASE,"description":"Storms roll in.","still":"$STILL_FAILING","lengthMs":2700000}
                        ]""",
                    ),
                    recordingPictures(mapOf(STILL_1 to png), asked),
                )
            },
        )
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun partialSeasonShowsSizedStillFallbackAndPlainDescriptionAndFootnote() {
        compose.waitForLead("Harbor Light")
        compose.openTheLead()
        compose.waitForPagePlay()
        assertEquals("Play episode 1, Season 1, episode 1 · 53 min", compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertTrue("asked for still at 600 px tier: $asked", asked.contains(STILL_1 to PICTURE_TIER_MEDIUM))
        compose.onNode(hasText("1 · Signal"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("53 min"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Line one Line two."), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("2 · Fog"), useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Episode 2"), useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Unknown", substring = true), useUnmergedTree = true).assertDoesNotExist()

        // Scroll right to bring the failing-still episode into view and verify runtime fallback.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNode(hasText("Episode 3"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("3 · Gale"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("45 min"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Storms roll in."), useUnmergedTree = true).assertIsDisplayed()

        // Even with zero show-level TMDB facts, episode stills/synopses keep the attribution footnote.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNode(hasText(EPISODES_SOURCES), useUnmergedTree = true).assertIsDisplayed()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class FullEpisodeSeasonTest {
    private val asked = CopyOnWriteArrayList<Pair<String, Int?>>()
    private val png = stillPng(Color.rgb(60, 80, 110))

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        Pictures.forgetAll()
        asked.clear()
        TestOctaveApp.configure(
            library = {
                episodeLibrary(
                    showWithEpisodes(
                        """[
                          {"id":"ep-1","name":"Signal","number":1,"ready":true,$EP_BASE,"description":"The first light.","still":"$STILL_1","lengthMs":3180000},
                          {"id":"ep-2","name":"Fog","number":2,"ready":true,$EP_BASE,"description":"The harbor closes.","still":"$STILL_2","lengthMs":2880000}
                        ]""",
                    ),
                    recordingPictures(mapOf(STILL_1 to png, STILL_2 to png), asked),
                )
            },
        )
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun fullSeasonShowsAllStillsWithoutFallbackTiles() {
        compose.waitForLead("Harbor Light")
        compose.openTheLead()
        compose.waitForPagePlay()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertEquals(true, asked.contains(STILL_1 to PICTURE_TIER_MEDIUM))
        assertEquals(true, asked.contains(STILL_2 to PICTURE_TIER_MEDIUM))
        compose.onNode(hasText("1 · Signal"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("The first light."), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("2 · Fog"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("The harbor closes."), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Episode 1"), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasText("Episode 2"), useUnmergedTree = true).assertDoesNotExist()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ZeroStillEpisodeSeasonTest {
    private val asked = CopyOnWriteArrayList<Pair<String, Int?>>()

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        Pictures.forgetAll()
        asked.clear()
        TestOctaveApp.configure(
            library = {
                episodeLibrary(
                    showWithEpisodes(
                        """[
                          {"id":"ep-1","name":"Signal","number":1,"ready":true,$EP_BASE,"description":"Hidden on text tiles.","lengthMs":2520000},
                          {"id":"ep-2","name":"Fog","number":2,"ready":false,$EP_BASE},
                          {"id":"ep-3","name":"Short","number":3,"ready":true,$EP_BASE,"lengthMs":15000}
                        ]""",
                    ),
                    recordingPictures(emptyMap(), asked),
                )
            },
        )
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun zeroStillSeasonShowsTextTilesWithRunningTimeAndOmitsTinyOrMissingLength() {
        compose.waitForLead("Harbor Light")
        compose.openTheLead()
        compose.waitForPagePlay()
        assertEquals("Play episode 1, Season 1, episode 1 · 42 min", compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertTrue("expected no picture requests for zero-still season: $asked", asked.isEmpty())
        compose.onNode(hasText("1 · Signal"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("42 min"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("2 · Fog"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Not ready yet"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("3 · Short"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("0 min"), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasText("Hidden on text tiles."), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasText("Episode 1"), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasText(EPISODES_SOURCES), useUnmergedTree = true).assertDoesNotExist()
    }
}
