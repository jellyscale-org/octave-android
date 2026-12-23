package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val PILL = "Can’t play on this TV"
private const val REASON = "Couldn’t convert it into a format this TV plays."
private const val FOOTNOTE = "Octave goes by the formats this TV reports. Another device may play it."
private const val REFUSED_4K = "4K HDR, 2160p · HDR10, Can’t play on this TV. $REASON"
private const val REFUSED_1080P = "1080p, 1080p · SDR, Can’t play on this TV. $REASON"
private const val PLAIN_PLAY = "Play, 1 hour 35 minutes"
private const val PAST_THE_SHORT_WAIT_MS = 9_000L
private val TWO_MORE_VERSION_IDS = listOf(
    "a1b2c3d4-0001-4a6c-8e0a-2c4e6a8b0d1f",
    "a1b2c3d4-0002-4a6c-8e0a-2c4e6a8b0d1f",
)

// The example film with its 1080p version three times over, so its Version list is taller than the screen holds.
private fun withFourVersionsReady(body: String): String {
    val title = JSONObject(withASecondVersionReady(body))
    if (title.getString("kind") != "film") return body
    val versions = title.getJSONArray("versions")
    val second = versions.getJSONObject(1).toString()
    TWO_MORE_VERSION_IDS.forEach { versions.put(JSONObject(second).put("id", it)) }
    return title.toString()
}

// A film's page where the server says which versions play on this TV, signed in through Session's real client to a
// jellyscale on this computer.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ServerPlayabilityTest {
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
        jellyscale.advertisesPlayability = true
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    @Test
    fun aServerThatDoesNotAdvertiseTheQuestionIsNotAsked() {
        jellyscale.advertisesPlayability = false
        jellyscale.servesIdentity = true
        openTheFilm()

        assertTrue(jellyscale.playabilityAsks.isEmpty())
        assertPlayLeavesTheChoiceToTheServer()
    }

    @Test
    fun theServerIsAskedOnceForTheTitleWithTheStatementPlaySends() {
        jellyscale.titles = ::withASecondVersionReady
        openTheFilm()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        play()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.waitForPagePlay()

        val ask = jellyscale.playabilityAsks.single()
        assertEquals("/api/v1/titles/$FILM_ID/playability", ask.path)
        assertEquals("Bearer credential-1", ask.authorization)
        val played = jellyscale.plays.single().json.getJSONObject("device")
        assertEquals(played.toString(), ask.json.getJSONObject("device").toString())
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
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 1080p", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("1080p, 1080p · SDR", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(REFUSED_4K, compose.focusedName())
        compose.onNode(isFocused()).assertIsNotEnabled()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(REFUSED_4K, compose.focusedName())

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        play()
        assertEquals(SECOND_VERSION_ID, jellyscale.plays.single().json.getString("versionId"))
    }

    // A version the answer says nothing about may or may not play, so it is not taken for the one that does.
    @Test
    fun aVersionTheAnswerLeavesOutIsNeitherRefusedNorChosenForPlay() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheFilm()

        assertPlayLeavesTheChoiceToTheServer()
    }

    @Test
    fun whenNoVersionPlaysAPillTakesPlaysPlaceAndOpensTheReason() {
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheUnplayableFilm()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText(REASON)).assertIsDisplayed()
        compose.onNode(hasText(FOOTNOTE)).assertIsDisplayed()
        val menu = compose.focusedName()
        for (key in listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)) {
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
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(REFUSED_4K, compose.focusedName())
        compose.onNode(isFocused()).assertIsNotEnabled()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(REFUSED_1080P, compose.focusedName())
        compose.onNode(isFocused()).assertIsNotEnabled()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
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
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("1080p, 1080p · SDR", compose.focusedName())
        assertHeadingAndFocusAreInside()
    }

    @Test
    fun aFilmContinuedFromElsewhereThatCannotPlayOffersNoResume() {
        jellyscale.continueWatching = null
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }

        openTheUnplayableFilm()
    }

    // Played from Home with no version asked for, the player can only guess which was in use: a guess that can't
    // play here is not taken up again.
    @Test
    fun choosingAnotherVersionNeverTakesUpOneThatCannotPlay() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false, SECOND_VERSION_ID to true) }
        jellyscale.play = {
            answer(422, """{"action":"choose-another","reason":"machines-too-slow","service":"jellyscale"}""")
        }
        compose.openAsTheAccount()
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Choose another version")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("1080p, 1080p · SDR")

        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Version, 1080p")
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("More")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Play, 1080p, 1 hour 35 minutes")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        assertEquals(SECOND_VERSION_ID, jellyscale.plays.last().json.getString("versionId"))
    }

    @Test
    fun aServerThatDoesNotOfferTheAnswerLeavesThePageAsItWas() {
        jellyscale.playability = { answer(404, """{"action":"check-address","reason":"not-offered","service":"jellyscale"}""") }
        openTheFilm()

        assertPlayLeavesTheChoiceToTheServer()
    }

    @Test
    fun aFailingServerLeavesThePageAsItWas() {
        jellyscale.playability = { answer(500, """{"action":"retry","reason":"failed","service":"jellyscale"}""") }
        openTheFilm()

        assertPlayLeavesTheChoiceToTheServer()
    }

    @Test
    fun anAnswerThatCannotBeReadNeverFailsThePage() {
        jellyscale.playability = { answer(200, "not an answer") }
        openTheFilm()

        assertPlayLeavesTheChoiceToTheServer()
    }

    // A refusal without its published reason is not an answer the app knows.
    @Test
    fun aRefusalNotAsPublishedLeavesThePageAsItWas() {
        jellyscale.playability = {
            answer(200, """{"versions":[{"id":"$FIRST_VERSION_ID","playableHere":{"playable":false}}]}""")
        }
        openTheFilm()

        assertPlayLeavesTheChoiceToTheServer()
    }

    @Test
    fun aServerSlowToAnswerDoesNotHoldThePage() {
        jellyscale.playability = { slow() }
        openTheLead()

        compose.waitForPagePlay(PAST_THE_SHORT_WAIT_MS)
        assertPlayLeavesTheChoiceToTheServer()
    }

    // The answer only marks versions: what Play says stands, whatever the answer said.
    @Test
    fun aPlayRefusedAfterAPlayableAnswerShowsWhyAsItAlwaysHas() {
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to true) }
        jellyscale.play = {
            answer(422, """{"action":"choose-another","reason":"device-cannot-play","service":"jellyscale"}""")
        }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Back")
        compose.onNode(hasText("The server couldn’t do that")).assertIsDisplayed()
    }

    @Test
    fun aShowIsNotAskedAbout() {
        compose.openAsTheAccount()
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Play episode 1")

        assertTrue(jellyscale.playabilityAsks.isEmpty())
    }

    // Home, then the page of its lead, The Quiet Coast.
    private fun openTheLead() {
        compose.openAsTheAccount()
        compose.openTheLead()
    }

    private fun openTheFilm() {
        openTheLead()
        compose.waitForPagePlay()
    }

    private fun openTheUnplayableFilm() {
        openTheLead()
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

    // The page as it is with no answer: Play names no version, and asks for none.
    private fun assertPlayLeavesTheChoiceToTheServer() {
        assertTrue(compose.focusedName(), compose.focusedName().startsWith(PLAIN_PLAY))
        play()
        assertFalse(jellyscale.plays.single().json.has("versionId"))
    }
}
