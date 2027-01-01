package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.playback.PictureLimit
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.settings.KeptSettings
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import android.view.KeyEvent.KEYCODE_INFO
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val NOT_MET =
    """{"action":"choose-another","playsWithout":["maxPicture"],"reason":"picture-limit-not-met","service":"jellyscale"}"""
private const val NOT_MET_WITH_BITRATE =
    """{"action":"choose-another","playsWithout":["maxPicture","maxBitrate"],"reason":"picture-limit-not-met","service":"jellyscale"}"""
private const val HEADING = "The Quiet Coast can’t play within your limit"
private const val WITHOUT = "Play without the limit"
private const val BACK_TO_FILM = "Back to The Quiet Coast"
private const val ROW_AT_720 = "Picture limit, Up to 720p"
private const val ROW_AT_1080 = "Picture limit, Up to 1080p"
private const val RESTART_FRAMES = 90
private const val AS_IT_IS = "Picture plays as it is."

// A film played under the picture limit this TV keeps.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PictureLimitTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        ServerPlaying.clock = Clock { 1_000_000 }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        runBlocking { KeptSettings.of(app).choosePictureLimit(PictureLimit.UpTo720) }
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    @Test
    fun aFilmTheLimitCannotHoldPlaysWithoutItOnlyWhereTheViewerAsks() {
        jellyscale.play = { if (it.json.has("maxPicture")) answer(422, NOT_MET) else null }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(WITHOUT)
        compose.onNode(hasText(HEADING)).assertIsDisplayed()
        compose.onNode(hasText("Couldn’t convert it to 720p for this TV.")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(BACK_TO_FILM, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        waitForThePicture()

        val first = jellyscale.plays.first().json
        assertEquals(1280, first.getJSONObject("maxPicture").getInt("width"))
        assertEquals(720, first.getJSONObject("maxPicture").getInt("height"))
        assertFalse(first.has("maxBitrate"))
        val second = jellyscale.plays.last().json
        assertFalse(second.has("maxPicture"))
        assertFalse(second.has("maxBitrate"))
        assertEquals(PictureLimit.UpTo720, runBlocking { KeptSettings.of(app).choices.first() }.pictureLimit)
    }

    @Test
    fun playsWithoutWithMoreThanMaxPictureKeepsTheUsualRefusalWords() {
        jellyscale.play = { answer(422, NOT_MET_WITH_BITRATE) }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Try again")
        compose.onNode(hasText(HEADING)).assertDoesNotExist()
        compose.onNode(hasText(WITHOUT)).assertDoesNotExist()
    }

    @Test
    fun backToTheTitleFromTheRefusalReturnsToItsPage() {
        jellyscale.play = { answer(422, NOT_MET) }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(WITHOUT)

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForPagePlay()
    }

    @Test
    fun theVersionPickedByHandIsSentWithMaxPictureAndNeverSwapped() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.play = { answer(422, NOT_MET) }
        openTheFilm()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(WITHOUT)
        compose.onNode(hasText("That picture is larger than your limit.")).assertIsDisplayed()
        val play = jellyscale.plays.single().json
        assertEquals(FIRST_VERSION_ID, play.getString("versionId"))
        assertEquals(1280, play.getJSONObject("maxPicture").getInt("width"))
        assertEquals(720, play.getJSONObject("maxPicture").getInt("height"))
        assertFalse(play.has("maxBitrate"))
    }

    // Play pressed straight after a choice in More waits for it to be kept.
    @Test
    fun aLimitChosenInMoreIsSentWithAPlayPressedAtOnce() {
        openTheFilm()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { jellyscale.plays.isNotEmpty() }
        assertEquals(1080, jellyscale.plays.single().json.getJSONObject("maxPicture").getInt("height"))
    }

    @Test
    fun aFilmUnderALimitSendsMaxPictureAndNoVersionWhenNoneWasPicked() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.pictureSize = 1280 to 720
        openTheFilm()
        val playabilityBefore = jellyscale.playabilityAsks.size
        compose.press(KEYCODE_DPAD_CENTER)
        waitForThePicture()

        val play = jellyscale.plays.single().json
        assertEquals(1280, play.getJSONObject("maxPicture").getInt("width"))
        assertEquals(720, play.getJSONObject("maxPicture").getInt("height"))
        assertFalse(play.has("maxBitrate"))
        assertFalse(play.has("versionId"))
        assertEquals(playabilityBefore, jellyscale.playabilityAsks.size)
    }

    @Test
    fun theTitlePageSaysTheLimitAheadOfPlaysLineAndHomeDoesNot() {
        assertFalse(compose.focusedName().contains("Up to"))

        openTheFilm()

        val play = compose.focusedName()
        assertTrue(play, play.startsWith("Play, Up to 720p, "))
        // Too long for one line, it breaks between its parts.
        compose.onNode(hasText("Up\u00a0to\u00a0720p\u00a0· ", substring = true)).assertIsDisplayed()
    }

    @Test
    fun aLimitChosenDuringAFilmStartsItAgainWhereItWas() {
        playSmallFilm()
        players.last().position = 40_000

        openTheLimitMenu()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        val again = jellyscale.plays.last().json
        assertEquals(1920, again.getJSONObject("maxPicture").getInt("width"))
        assertEquals(1080, again.getJSONObject("maxPicture").getInt("height"))
        assertFalse(again.has("maxBitrate"))
        assertEquals(40_000, again.getLong("startMs"))
        // How it plays stays open on the row, which says the new limit.
        compose.waitForFocus(ROW_AT_1080)
        assertTrue("it goes on playing", players.last().state.playWhenReady)
        assertEquals(PictureLimit.UpTo1080, keptLimit())
    }

    @Test
    fun howItPlaysKeepsFocusInEveryFrameWhileTheFilmStartsAgain() {
        playSmallFilm()
        openTheLimitMenu()
        compose.press(KEYCODE_DPAD_UP)

        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        val frames = compose.watch(RESTART_FRAMES)

        frames.assertSomethingAlwaysHasFocus()
        // The menu's choice gives way to the row, and nothing else takes focus after it.
        val afterTheMenu = frames.mapNotNull { it.focus }.dropWhile { it.startsWith("Up to 1080p") }
        assertEquals(emptyList<String>(), afterTheMenu.filterNot { it == ROW_AT_1080 })
        assertEquals(ROW_AT_1080, frames.last().focus)
        assertTrue("the frames covered the restart", players.size == 2 && players.last().media != null)
    }

    @Test
    fun theMenuClosesOntoTheRingTheNewLimitAndNothingOfTheOldPlayback() {
        playSmallFilm()
        openTheLimitMenu()
        compose.press(KEYCODE_DPAD_UP)

        compose.mainClock.autoAdvance = false
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeByFrame()

        assertEquals(ROW_AT_1080, compose.focusedName())
        assertNotNull(compose.drawnRing())
        assertEquals(0, written(AS_IT_IS))
    }

    // A server can take seconds to answer, and the film itself has not changed meanwhile.
    @Test
    fun whileTheFilmStartsAgainItsFactsStayAndWhatThisTvMakesOfItIsHeldEmpty() {
        playSmallFilm()
        openTheLimitMenu()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(1, written(AS_IT_IS))
        val placeBefore = topOf("Subtitles")
        val answer = CountDownLatch(1)
        jellyscale.playWaitsFor = answer

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }

        assertEquals("the film's own picture stays", 1, written("720p"))
        assertEquals(0, written(AS_IT_IS))
        assertEquals("nothing moves", placeBefore, topOf("Subtitles"))
        answer.countDown()
        compose.waitUntil(TIMEOUT) { written(AS_IT_IS) == 1 }
        assertEquals(2, written("720p"))
    }

    // How often a screen reader is given these words, one node per table row.
    private fun written(words: String) = compose.onAllNodes(hasText(words)).fetchSemanticsNodes()
        .sumOf { node -> node.config[SemanticsProperties.Text].count { it.text == words } }

    private fun topOf(words: String) = compose.onAllNodes(hasText(words)).fetchSemanticsNodes().first().boundsInRoot.top

    // A subtitle in a file of its own is read before the new playback shows, while no player says whether it plays.
    @Test
    fun aPlayingFilmWithASubtitleGoesOnUnderANewLimit() {
        jellyscale.keep(subtitles = "eng")
        jellyscale.namesSubtitles = { "sub.en" }
        playSmallFilm()
        compose.waitUntil(TIMEOUT) { players.last().showsText }
        openTheLimitMenu()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { players.size == 2 && players.last().media != null }
        compose.waitForFocus(ROW_AT_1080)
        compose.waitUntil(TIMEOUT) { players.last().showsText }
        assertTrue(players.last().state.playWhenReady)
        // The text read for the first playback shows on the new one; none is asked for again.
        assertEquals(1, jellyscale.subtitleTexts.size)
    }

    @Test
    fun aPlayingFilmGoesOnAfterASlowAnswerToANewLimit() {
        playSmallFilm()
        openTheLimitMenu()
        compose.press(KEYCODE_DPAD_UP)
        val answer = CountDownLatch(1)
        jellyscale.playWaitsFor = answer
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        // Long enough for the film to say where it is while it waits.
        compose.mainClock.advanceTimeBy(2_100)
        compose.waitForIdle()

        answer.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 2 && players.last().media != null }
        compose.waitForFocus(ROW_AT_1080)

        assertTrue(players.last().state.playWhenReady)
    }

    @Test
    fun aPausedFilmStaysPausedUnderANewLimit() {
        playSmallFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        openTheLimitMenu()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { players.size == 2 && players.last().media != null }
        compose.waitForFocus(ROW_AT_1080)
        assertFalse(players.last().state.playWhenReady)
    }

    @Test
    fun backClosesTheLimitMenuThenHowItPlays() {
        playSmallFilm()
        openTheLimitMenu()

        compose.press(KEYCODE_BACK)
        assertEquals(ROW_AT_720, compose.focusedName())

        compose.press(KEYCODE_BACK)
        assertEquals("How it plays", compose.focusedName())
        assertEquals(1, jellyscale.plays.size)
    }

    // A shorter row is reported as a touch target that reaches past what is drawn, over its neighbors.
    @Test
    fun everyChoiceInTheMenuIsOneLineAndAWholeTarget() {
        playSmallFilm()
        openTheLimitMenu()
        compose.saveDeviceShot("tv-HowItPlays-PictureLimit.png")

        listOf("Best for this TV", "Up to 1080p", "Up to 720p", "Up to 540p", "Up to 360p", "Up to 240p").forEach { label ->
            compose.onAllNodes(hasContentDescription(label))
                .assertCountEquals(1)
                .assertAll(isAtLeast48DpTall())
        }
        compose.onNode(hasText("No limit", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("Mbps", substring = true)).assertDoesNotExist()
    }

    private fun isAtLeast48DpTall() = SemanticsMatcher("at least 48 dp tall") { node ->
        with(compose.density) { node.size.height >= 48.dp.roundToPx() }
    }

    @Test
    fun choosingTheLimitInUseLeavesTheFilmPlaying() {
        playSmallFilm()
        openTheLimitMenu()

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(ROW_AT_720, compose.focusedName())
        assertEquals(1, jellyscale.plays.size)
    }

    @Test
    fun aLimitChosenAfterPlayingWithoutItHoldsTheFilmAgain() {
        jellyscale.play = { if (it.json.has("maxPicture")) answer(422, NOT_MET) else null }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(WITHOUT)
        compose.press(KEYCODE_DPAD_CENTER)
        waitForThePicture()

        openTheLimitMenu()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(WITHOUT)
        compose.onNode(hasText(HEADING)).assertIsDisplayed()
    }

    private fun playSmallFilm() {
        jellyscale.pictureSize = 1280 to 720
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        waitForThePicture()
    }

    // How it plays, which opens on its Picture limit row, and Select: the menu opens on the limit in use.
    private fun openTheLimitMenu() {
        compose.press(KEYCODE_INFO)
        assertEquals(ROW_AT_720, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Up to 720p")
    }

    private fun keptLimit() = runBlocking { KeptSettings.of(app).choices.first() }.pictureLimit

    private fun openTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
    }

    private fun waitForThePicture() = compose.waitUntil(TIMEOUT) { players.lastOrNull()?.media != null }
}
