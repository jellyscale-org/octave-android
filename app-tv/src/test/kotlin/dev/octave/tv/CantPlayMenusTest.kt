package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_TAB
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.ui.theme.BUTTON_LIFT
import org.json.JSONObject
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

private const val PILL = "Can’t play on this TV"
private const val REASON = "Couldn’t convert it into a format this TV plays."
private const val FOOTNOTE = "Octave goes by the formats this TV reports. Another device may play it."
private const val REFUSED_4K = "4K HDR, 2160p · HDR10, Can’t play on this TV. $REASON"
private const val REFUSED_1080P = "1080p, 1080p · SDR, Can’t play on this TV. $REASON"
private const val LARGEST_TEXT = 2f
internal val TWO_MORE_VERSION_IDS = listOf(
    "a1b2c3d4-0001-4a6c-8e0a-2c4e6a8b0d1f",
    "a1b2c3d4-0002-4a6c-8e0a-2c4e6a8b0d1f",
)

// The example film with its 1080p version again under each of `ids`.
internal fun withMoreVersionsReady(body: String, ids: List<String>): String {
    val title = JSONObject(withASecondVersionReady(body))
    if (title.getString("kind") != "film") return body
    val versions = title.getJSONArray("versions")
    val second = versions.getJSONObject(1).toString()
    ids.forEach { versions.put(JSONObject(second).put("id", it)) }
    return title.toString()
}

// Four versions, so the Version list is taller than the screen holds.
private fun withFourVersionsReady(body: String) = withMoreVersionsReady(body, TWO_MORE_VERSION_IDS)

// What a viewer reads and reaches where a version can't play on this TV: the pill and its reason, and Version.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class CantPlayMenusTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val deviceBefore = ServerPlaying.device

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // The version that can't play keeps its row, with the reason, to be read but not chosen; Play takes the other and
    // says which.
    @Test
    fun aVersionThatCannotPlayStaysInVersionAndPlayTakesTheNextOne() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false, SECOND_VERSION_ID to true) }
        openTheFilm()

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1080p, 1 hour 35 minutes"))
        compose.onNode(hasText("1080p · 1 h 35 min", substring = true)).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 1080p", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("1080p, 1080p · SDR", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(REFUSED_4K, compose.focusedName())
        compose.onNode(isFocused()).assertIsNotEnabled()
        // Read, and nothing more: it offers no press, and says nothing about being chosen.
        compose.onNode(isFocused()).assertHasNoClickAction()
        compose.onNode(isFocused()).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(REFUSED_4K, compose.focusedName())

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        play()
        assertEquals(SECOND_VERSION_ID, jellyscale.plays.single().json.getString("versionId"))
    }

    @Test
    fun aRefusedVersionIsNeverShownAsTheOneInUse() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheFilm()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 1080p", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("1080p, 1080p · SDR", compose.focusedName())
    }

    @Test
    fun whenNoVersionPlaysAPillTakesPlaysPlaceAndOpensTheReason() {
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheUnplayableFilm()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText(REASON)).assertIsDisplayed()
        compose.onNode(hasText(FOOTNOTE)).assertIsDisplayed()
        val menu = compose.focusedName()
        for (key in listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_TAB)) {
            compose.press(key)
            assertEquals(menu, compose.focusedName())
        }

        compose.press(KEYCODE_BACK)
        assertEquals(PILL, compose.focusedName())
        compose.onAllNodes(hasText(REASON)).assertCountEquals(0)
        assertTrue(jellyscale.plays.isEmpty())
        compose.press(KEYCODE_BACK)
        compose.waitForLead("The Quiet Coast")
    }

    @Test
    fun withNoVersionThatPlaysMoreStillListsEveryVersionWithItsReason() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false, SECOND_VERSION_ID to false) }
        openTheUnplayableFilm()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        // None can play here, so none is named as the one in use.
        assertEquals("Version", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(REFUSED_4K, compose.focusedName())
        compose.onNode(isFocused()).assertIsNotEnabled()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(REFUSED_1080P, compose.focusedName())
        compose.onNode(isFocused()).assertIsNotEnabled()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(PILL, compose.focusedName())
    }

    // Rows that say why are tall: where four don't fit, the list scrolls under its heading, and focus stays whole.
    @Test
    fun aVersionListTooTallForTheScreenScrollsUnderItsHeading() {
        jellyscale.titles = ::withFourVersionsReady
        val refused = listOf(FIRST_VERSION_ID, SECOND_VERSION_ID) + TWO_MORE_VERSION_IDS
        jellyscale.playability = { playabilityOf(*refused.map { it to false }.toTypedArray()) }
        openTheUnplayableFilm()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(REFUSED_4K, compose.focusedName())
        assertHeadingAndFocusAreInside()

        repeat(3) {
            compose.press(KEYCODE_DPAD_DOWN)
            assertHeadingAndFocusAreInside()
        }
        compose.onAllNodes(hasContentDescription(REFUSED_1080P))[2].assertIsFocused()

        repeat(3) {
            compose.press(KEYCODE_DPAD_UP)
            assertHeadingAndFocusAreInside()
        }
        assertEquals(REFUSED_4K, compose.focusedName())
    }

    // The list opens at the version Play takes, even where that row starts below the fold.
    @Test
    fun aTallVersionListOpensScrolledToTheVersionPlayTakes() {
        jellyscale.titles = ::withFourVersionsReady
        val refused = listOf(FIRST_VERSION_ID, SECOND_VERSION_ID, TWO_MORE_VERSION_IDS[0])
        jellyscale.playability = {
            playabilityOf(*(refused.map { it to false } + (TWO_MORE_VERSION_IDS[1] to true)).toTypedArray())
        }
        openTheFilm()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("1080p, 1080p · SDR", compose.focusedName())
        assertHeadingAndFocusAreInside()
    }

    @Test
    @Config(fontScale = LARGEST_TEXT)
    fun atLargeTextTheReasonIsDrawnFirstWhereItStays() {
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheUnplayableFilm()

        compose.mainClock.autoAdvance = false
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeByFrame()
        val first = reasonBounds()
        compose.mainClock.advanceTimeBy(1_000)

        assertEquals(first, reasonBounds())
    }

    @Test
    @Config(fontScale = LARGEST_TEXT)
    fun atLargeTextTheReasonStaysOnTheScreenAndScrollsToItsEnd() {
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheUnplayableFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocusedInsideTheSafeArea("the reason")
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        val footnote = compose.onNode(hasText(FOOTNOTE), useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("the footnote shows whole", footnote.size.height.toFloat(), footnote.boundsInRoot.height, 1f)
    }

    @Test
    @Config(fontScale = LARGEST_TEXT)
    fun atLargeTextTheReasonsWordsWrapWhole() {
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheUnplayableFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        assertBreaksOnlyBetweenWords(compose.onNode(hasText(FOOTNOTE), useUnmergedTree = true).textLayout())
    }

    @Test
    @Config(fontScale = LARGEST_TEXT)
    fun atLargeTextTheLiftedPillStaysInsideTheSafeArea() {
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheUnplayableFilm()

        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }

    private fun reasonBounds(): Rect =
        compose.onNode(hasText(FOOTNOTE), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun openTheFilm() {
        compose.openAsTheAccount()
        compose.openTheLead()
        compose.waitForPagePlay()
    }

    private fun openTheUnplayableFilm() {
        compose.openAsTheAccount()
        compose.openTheLead()
        compose.waitForFocus(PILL)
    }

    private fun assertHeadingAndFocusAreInside() {
        val heading = compose.onNode(hasText("Version") and isHeading()).fetchSemanticsNode().boundsInRoot
        assertTrue("heading: $heading", heading.top >= PAGE_SAFE_TOP)
        compose.assertFocusedInsideTheSafeArea(compose.focusedName())
        compose.assertRingAroundControl()
    }

    private fun play() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && players.last().media != null }
        compose.waitForIdle()
    }
}
