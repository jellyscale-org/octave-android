package dev.octave.tv

import android.graphics.Color as AndroidColor
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_INFO
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.playback.PictureLimit
import dev.octave.tv.player.HOW_LOADING_TAG
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.settings.KeptSettings
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LOADING = "Loading…"
// How it plays says the same of its table until the film's tracks come.
private val LOADER = hasContentDescription(LOADING) and !hasTestTag(HOW_LOADING_TAG)
private const val SCREEN_MIDDLE = 540f

// Subtitles and audio takes the lower half, so the clear picture above it is centered a quarter of the way down.
private const val ABOVE_TRACKS = 270f

// At this size the panels stand taller than their least height, so what they say sets their tops.
private const val LARGE_TEXT = 1.5f

// The loader's lights come round to where they were after this long.
private const val TURN_MS = 1_600L

// The pane's words start this far under the panel's top edge.
private const val PANE_UNDER_PANEL_TOP = 36f

// The loader while the film waits with the bar up or a panel open.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PanelLoaderTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private var waitsForFirstFrame = false
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true, firstFrameLater = waitsForFirstFrame).also { players += it } }
        ServerPlaying.clock = Clock { 1_000_000 }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        runBlocking { KeptSettings.of(app).choosePictureLimit(PictureLimit.UpTo720) }
        app.signInToServer()
        compose.openAsTheAccount()
        jellyscale.playability = { answer(200, """{"versions":[$SMALL_VERSION]}""") }
        jellyscale.pictureSize = 1280 to 720
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.lastOrNull()?.media != null }
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    @Test
    fun theLoaderStandsAboveAnOpenPanelAndGoesBackToTheMiddleAsItCloses() {
        compose.press(KEYCODE_INFO)
        players.last().buffer()
        waitForTheLoader()
        assertLoaderAt(panelTop() / 2)

        compose.press(KEYCODE_BACK)
        assertLoaderAt(SCREEN_MIDDLE)

        compose.pressLeftToTracks()
        compose.press(KEYCODE_DPAD_CENTER)
        assertLoaderAt(ABOVE_TRACKS)

        compose.press(KEYCODE_BACK)
        assertLoaderAt(SCREEN_MIDDLE)
    }

    // The bar's shade reaches up over the loader's lower half, the lights at the same place in their turn both times.
    @Test
    fun theLoaderIsAsBrightWithTheBarUp() {
        players.last().buffer()
        waitForTheLoader()
        compose.press(KEYCODE_BACK)
        compose.onNode(hasText("The Quiet Coast")).assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        val lookedAt = compose.mainClock.currentTime
        val alone = brightestInTheLoadersFoot()

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(lookedAt + TURN_MS - compose.mainClock.currentTime)
        compose.onNode(hasText("The Quiet Coast")).assertIsDisplayed()

        assertEquals(alone, brightestInTheLoadersFoot())
    }

    @Test
    @Config(fontScale = LARGE_TEXT)
    fun theLoaderMovesAsTechnicalDetailsOpensAndCloses() {
        compose.press(KEYCODE_INFO)
        players.last().buffer()
        waitForTheLoader()
        val summaryTop = panelTop()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertNotEquals(summaryTop, panelTop("Technical details"))
        assertLoaderAt(panelTop("Technical details") / 2)

        compose.press(KEYCODE_BACK)
        assertLoaderAt(summaryTop / 2)
    }

    @Test
    @Config(fontScale = LARGE_TEXT)
    fun theLoaderKeepsItsPlaceWhereTheNewAnswerMakesThePanelTaller() {
        val answer = CountDownLatch(1)
        compose.press(KEYCODE_INFO)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        jellyscale.playWaitsFor = answer
        // A converted answer says why, a line the held facts did not have.
        jellyscale.why = """["picture-limit"]"""
        jellyscale.delivery = "hls"
        jellyscale.pictureSent = { "converted" }
        waitsForFirstFrame = true
        compose.press(KEYCODE_DPAD_CENTER)
        waitForTheLoader()
        val topBefore = panelTop()
        val placeBefore = loader()

        answer.countDown()
        compose.waitUntil(TIMEOUT) { panelTop() != topBefore }

        assertNotEquals(topBefore, panelTop())
        assertEquals(placeBefore, loader())
    }

    private fun waitForTheLoader() =
        compose.waitUntil(TIMEOUT) { compose.onAllNodes(LOADER).fetchSemanticsNodes().isNotEmpty() }

    private fun loader(): Offset = compose.onNode(LOADER).fetchSemanticsNode().boundsInRoot.center

    private fun brightestInTheLoadersFoot(): Int {
        val bounds = compose.onNode(LOADER).fetchSemanticsNode().boundsInRoot
        val screen = compose.screen()
        return (bounds.center.y.toInt() until bounds.bottom.toInt()).maxOf { row ->
            (bounds.left.toInt() until bounds.right.toInt()).maxOf { column -> AndroidColor.green(screen.getPixel(column, row)) }
        }
    }

    private fun assertLoaderAt(middle: Float) {
        compose.waitForIdle()
        assertEquals(960f, loader().x, 1f)
        assertEquals(middle, loader().y, 1f)
    }

    private fun panelTop(title: String = "How it plays"): Float {
        val pane = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)
        return compose.onNode(pane).fetchSemanticsNode().boundsInRoot.top - PANE_UNDER_PANEL_TOP
    }
}

private const val SMALL_VERSION = """{"id":"$FIRST_VERSION_ID","playableHere":{"playable":true,"renditions":[""" +
    """{"delivery":"file","id":"original","picture":{"codec":"h264","hdr":"sdr","sent":"as-it-is",""" +
    """"shown":"sdr","width":1280,"height":720}}]}}"""
