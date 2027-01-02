package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.TitleData
import dev.octave.tv.player.Players
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleContinue
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch

private const val FILM = "Glasshouse"
private const val START_OVER = "Start over"
private const val EPISODE_TWO_AS_A_TILE = "2, The Shipping Forecast"
private const val EPISODE_TWO_AS_A_STILL = "Episode 2: The Shipping Forecast"

// After a film or an episode plays, Octave asks again where the viewer is, and its page is drawn anew under their focus.
// The answer is held until the page has focus back, then what has focus is read after every frame drawn.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class FocusAfterPlayingTest {
    @Volatile
    private var show: (SampleShowPage) -> SampleShowPage = ::partWayThroughEpisodeOne

    @Volatile
    private var continuing = listOf(partWayThroughTheFilm())

    @Volatile
    private var answerHeld = CountDownLatch(0)

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        TestOctaveApp.configure(library = {
            object : Library by SampleLibrary {
                override fun title(id: String): Loaded<TitleData> {
                    answerHeld.await()
                    val answer = SampleLibrary.title(id)
                    val title = (answer as? Loaded.Ready)?.value as? TitleData.Show ?: return answer
                    return Loaded.Ready(TitleData.Show(show(title.page)))
                }

                override fun continueWatching(): Loaded<List<SampleCard>> {
                    answerHeld.await()
                    return Loaded.Ready(continuing)
                }
            }
        })
        Players.make = { _, _ -> FakePlayer() }
        Players.linkContext = Dispatchers.Main
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun focusGoesToPlayWhenAFilmWatchedToItsEndHasNothingToStartOver() {
        compose.openFilmCalled(FILM)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus(START_OVER)

        continuing = emptyList()
        val watched = focusAfterPlaying(START_OVER)
        assertHandedStraightTo(compose.focusedName(), watched)
        compose.waitForFocus("Play")
    }

    @Test
    fun focusStaysOnAShowsPageAsItsEpisodesChange() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus(START_OVER)

        // Played to its end, the episode has no place to start over from.
        show = { it }
        val watched = focusAfterPlaying(START_OVER)
        assertHandedStraightTo(compose.focusedName(), watched)
        compose.waitForFocus("Play")

        // The season's first stills, and a season more.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        show = { page ->
            val still = page.seasons[1].episodes.firstNotNullOf { it.still }
            val first = page.seasons.first().let { season -> season.copy(episodes = season.episodes.map { it.copy(still = still) }) }
            page.copy(seasons = listOf(first) + page.seasons.drop(1) + SampleSeason(number = 9, episodes = first.episodes))
        }
        val pictured = focusAfterPlaying(EPISODE_TWO_AS_A_TILE)
        assertHandedStraightTo(compose.focusedName(), pictured)
        compose.waitForFocus(EPISODE_TWO_AS_A_STILL)
        compose.assertFocusedInsideTheSafeArea("after its stills came")

        // The server no longer has the episode.
        show = { page ->
            val first = page.seasons.first()
            page.copy(seasons = listOf(first.copy(episodes = first.episodes.take(1))) + page.seasons.drop(1))
        }
        val gone = focusAfterPlaying(EPISODE_TWO_AS_A_STILL)
        assertHandedStraightTo(compose.focusedName(), gone)
        compose.waitForFocus("1, ")
    }

    // Plays `from`, which has focus, and comes Back to it, then answers what has focus after each frame, from there until
    // it is no longer `from` and a few frames past that.
    private fun focusAfterPlaying(from: String): List<String?> {
        compose.press(KEYCODE_DPAD_CENTER)
        answerHeld = CountDownLatch(1)
        compose.press(KEYCODE_BACK)
        compose.waitForFocus(from)

        compose.mainClock.autoAdvance = false
        answerHeld.countDown()
        val focused = mutableListOf<String?>()
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeByFrame()
            focused += compose.focusedNameOrNull()
            focused.last()?.startsWith(from) != true
        }
        repeat(6) {
            compose.mainClock.advanceTimeByFrame()
            focused += compose.focusedNameOrNull()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return focused
    }

    private fun partWayThroughEpisodeOne(page: SampleShowPage): SampleShowPage {
        val season = page.seasons.first()
        val episode = season.episodes.first()
        val named = SampleFirstEpisode(season.number, episode.number, episode.minutes, episode.id, episode.title)
        return page.copy(continueEpisode = SampleContinue(named, SampleProgress(0.4f, 20)))
    }

    private fun partWayThroughTheFilm() =
        SampleCard(FILM, SampleKind.Film(year = 2024), note = null, progress = SampleProgress(0.4f, 60), id = FILM)
}
