package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val PILL = "Can’t play on this TV"
private const val PLAIN_PLAY = "Play, 1 hour 35 minutes"
private const val PAST_THE_SHORT_WAIT_MS = 3_000L
private const val TITLE_HELD_S = 10L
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
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // Asked whatever identity lists: where it isn't offered, the answer says so.
    @Test
    fun theServerIsAskedWithoutReadingWhatItListsFirst() {
        jellyscale.servesIdentity = true
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false, SECOND_VERSION_ID to true) }
        openTheFilm()

        assertEquals(1, jellyscale.playabilityAsks.size)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1080p, "))
    }

    @Test
    fun theTitleAndItsAnswerAreAskedForTogether() {
        val held = CountDownLatch(1)
        compose.openAsTheAccount()
        // Home has read the title for its lead by now: only the page's own ask is held.
        jellyscale.titleAnswer = { held.await(TITLE_HELD_S, TimeUnit.SECONDS).let { null } }
        compose.openTheLead()

        try {
            compose.waitUntil(TIMEOUT) { jellyscale.playabilityAsks.size == 1 }
        } finally {
            held.countDown()
        }
        compose.waitForPagePlay()
    }

    // Resume takes a version as Play does, and says which.
    @Test
    fun resumeNamesTheVersionItTakes() {
        jellyscale.continueWatching = null
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false, SECOND_VERSION_ID to true) }
        openTheLead()

        compose.waitForFocus("Resume, 1080p, ")
        compose.onNode(hasText("1080p · ", substring = true)).assertIsDisplayed()
        play()
        assertEquals(SECOND_VERSION_ID, jellyscale.plays.single().json.getString("versionId"))
    }

    @Test
    fun theServerIsAskedOnceForTheTitleWithTheStatementPlaySends() {
        jellyscale.titles = ::withASecondVersionReady
        openTheFilm()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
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

    // A version the answer says nothing about is not refused. Where it is the only one left, the server could pick
    // no other, so it is asked for and named.
    @Test
    fun playTakesAndNamesTheOnlyVersionNotRefused() {
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheFilm()

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1080p, "))
        play()
        assertEquals(SECOND_VERSION_ID, jellyscale.plays.single().json.getString("versionId"))
    }

    @Test
    fun resumeTakesAndNamesTheOnlyVersionNotRefused() {
        jellyscale.continueWatching = null
        jellyscale.titles = ::withASecondVersionReady
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheLead()

        compose.waitForFocus("Resume, 1080p, ")
        play()
        assertEquals(SECOND_VERSION_ID, jellyscale.plays.single().json.getString("versionId"))
    }

    // Two or more left unanswered are for the server to rank, so none is asked for or named.
    @Test
    fun twoVersionsLeftUnansweredLeaveTheChoiceToTheServer() {
        jellyscale.titles = { withMoreVersionsReady(it, TWO_MORE_VERSION_IDS.take(1)) }
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to false) }
        openTheFilm()

        assertPlayLeavesTheChoiceToTheServer()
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

    @Test
    fun anAnswerThatNamesAVersionTwiceLeavesThePageAsItWas() {
        jellyscale.playability = { playabilityOf(FIRST_VERSION_ID to true, FIRST_VERSION_ID to false) }
        openTheFilm()

        assertPlayLeavesTheChoiceToTheServer()
    }

    @Test
    fun leavingAFilmStillWaitingForItsAnswerChangesNothing() {
        jellyscale.playability = { slow() }
        openTheLead()
        compose.waitUntil(TIMEOUT) { jellyscale.playabilityAsks.size == 1 }

        compose.press(KEYCODE_BACK)
        compose.waitForLead("The Quiet Coast")
        Thread.sleep(PAST_THE_SHORT_WAIT_MS)
        compose.waitForIdle()

        compose.waitForLead("The Quiet Coast")
        assertTrue(jellyscale.plays.isEmpty())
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

        compose.waitForFocus("Back to The Quiet Coast")
        compose.onNode(hasText("The Quiet Coast can’t play on this TV")).assertIsDisplayed()
    }

    @Test
    fun aShowIsNotAskedAbout() {
        compose.openAsTheAccount()
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Resume episode 1")

        assertTrue(jellyscale.playabilityAsks.isEmpty())
    }

    // Home, then the page of its lead, The Quiet Coast. Moves past Start over when Resume shows it.
    private fun openTheLead() {
        compose.openAsTheAccount()
        compose.press(KEYCODE_DPAD_RIGHT)
        if (compose.focusedNameOrNull() == "Start over") compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun openTheFilm() {
        openTheLead()
        compose.waitForPagePlay()
    }

    private fun openTheUnplayableFilm() {
        openTheLead()
        compose.waitForFocus(PILL)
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
