package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.contract.Episode
import dev.octave.contract.Season
import dev.octave.contract.ShowDetails
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Library
import dev.octave.tv.library.showFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOW_ADDRESS = "media.example.com"
private const val SHOW_SOURCES = "Facts and pictures come from $SHOW_ADDRESS, which may take them from TMDB."

private fun showLibrary(showJson: String): Library {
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
    return CatalogLibrary(Catalog(client), address = { SHOW_ADDRESS })
}

private const val FULL_SHOW_JSON = """{
  "id": "show-1",
  "kind": "show",
  "name": "Harbor Light",
  "poster": null,
  "widePicture": null,
  "year": 2023,
  "description": "A lighthouse keeper tracks radio signals across an empty strait.",
  "genres": ["Drama", "Mystery"],
  "creator": "Elena Vance, Tomas Lind",
  "cast": ["Performer A", "Performer B"],
  "studio": "Harbor Films",
  "rating": 8.4,
  "seasons": [
    {
      "id": "s-1",
      "name": null,
      "number": 1,
      "specials": false,
      "episodes": [
        {
          "id": "ep-1",
          "lastNumber": null,
          "name": "Signal",
          "number": 1,
          "ready": true,
          "seasonName": null,
          "seasonNumber": 1,
          "seasonSpecials": false,
          "showName": "Harbor Light"
        }
      ]
    }
  ]
}"""

private const val PARTIAL_SHOW_JSON = """{
  "id": "show-1",
  "kind": "show",
  "name": "Harbor Light",
  "poster": null,
  "widePicture": null,
  "year": 2023,
  "genres": ["Drama", "Mystery"],
  "cast": ["Performer A", "Performer B"],
  "seasons": [
    {
      "id": "s-1",
      "name": null,
      "number": 1,
      "specials": false,
      "episodes": [
        {
          "id": "ep-1",
          "lastNumber": null,
          "name": "Signal",
          "number": 1,
          "ready": true,
          "seasonName": null,
          "seasonNumber": 1,
          "seasonSpecials": false,
          "showName": "Harbor Light"
        }
      ]
    }
  ]
}"""

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ShowFullFactsTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = { showLibrary(FULL_SHOW_JSON) }) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun showFactsDropsTmdbRatingAndMapsCreator() {
        val details = ShowDetails(
            id = "show-1",
            kind = "show",
            name = "Harbor Light",
            poster = null,
            widePicture = null,
            year = 2023,
            seasons = listOf(
                Season(
                    id = "s-1",
                    name = null,
                    number = 1,
                    specials = false,
                    episodes = listOf(
                        Episode(
                            id = "ep-1",
                            lastNumber = null,
                            name = "Signal",
                            number = 1,
                            ready = true,
                            seasonName = null,
                            seasonNumber = 1,
                            seasonSpecials = false,
                            showName = "Harbor Light",
                        ),
                    ),
                ),
            ),
            description = "A lighthouse keeper tracks radio signals across an empty strait.",
            genres = listOf("Drama", "Mystery"),
            creator = "Elena Vance, Tomas Lind",
            cast = listOf("Performer A", "Performer B"),
            studio = "Harbor Films",
            rating = 8.4,
        )
        val facts = checkNotNull(showFacts(details, SHOW_ADDRESS))
        assertEquals(listOf("Drama", "Mystery"), facts.genres)
        assertEquals("Elena Vance, Tomas Lind", facts.creator)
        assertNull(facts.director)
        assertNull("show pages must never display a TMDB rating", facts.rating)
        assertEquals("Harbor Films", facts.studio)
        assertEquals(true, facts.people.first().creates)
        assertEquals("Elena Vance, Tomas Lind", facts.people.first().name)
    }

    @Test
    fun showPageShowsFullFactsWithCreatorAndNoRatingOrNetwork() {
        compose.waitForLead("Harbor Light")
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.onNode(hasText("Drama, Mystery · 2023 · 1 season")).assertExists()
        compose.onNode(hasText("A lighthouse keeper tracks radio signals across an empty strait.")).assertExists()
        compose.onNode(hasText("Creator", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("Network", substring = true)).assertDoesNotExist()

        // Down from Play -> episodes -> Cast & Crew and Details.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast & Crew"))
        listOf(
            "Cast & Crew",
            "Creator",
            "Performer A",
            "Performer B",
            "Created by",
            "Studio",
            "Harbor Films",
            SHOW_SOURCES,
        ).forEach { compose.onNode(hasText(it), useUnmergedTree = true).assertIsDisplayed() }
        val creators = compose.onAllNodes(hasText("Elena Vance, Tomas Lind"), useUnmergedTree = true)
        creators.assertCountEquals(2)
        creators[0].assertIsDisplayed()
        creators[1].assertIsDisplayed()
        listOf("TMDB rating", "8.4", "Network").forEach {
            compose.onNode(hasText(it, substring = true), useUnmergedTree = true).assertDoesNotExist()
        }
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName().startsWith("Play"))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ShowPartialFactsTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = { showLibrary(PARTIAL_SHOW_JSON) }) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun showPageWithPartialFactsUsesCastHeadingAndOmitsMissingFields() {
        compose.waitForLead("Harbor Light")
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.onNode(hasText("Drama, Mystery · 2023 · 1 season")).assertExists()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast, "))
        compose.onNode(hasText("Cast"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Performer A"), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText(SHOW_SOURCES), useUnmergedTree = true).assertIsDisplayed()
        listOf("Cast & Crew", "Created by", "Studio", "Unknown", "TMDB rating").forEach {
            compose.onNode(hasText(it, substring = true), useUnmergedTree = true).assertDoesNotExist()
        }
    }
}
