package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.home.LETTER_TAG
import dev.octave.tv.home.NAME_TAG
import dev.octave.tv.player.Players
import org.json.JSONArray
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val HARBOUR_ID = "0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11"
private const val HARBOUR_EPISODE_ID = "9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12"
private const val HARBOUR_POSTER = "/api/stream/v1/pictures/$HARBOUR_ID/Vn3Kp8sQ1xD7cF0bH4mJ2wL9tR6yA5eG1uZ3iO8kN0E"
private const val READY_EPISODE_ID = "4c2e0a8b-6d4f-4b2a-8c0e-6a4c2e0b8d1f"
private const val SPECIAL_ID = "6e4c2a0b-8f6d-4d4b-a2c0-8e6c4a2b0f13"
private const val COAST_RESUME = "Resume, 1 hour 2 minutes left, ends at "
private const val COAST_PLAY = "Play, 1 hour 35 minutes, ends at "
private const val HARBOUR_RESUME = "Resume episode 4, Season 2, episode 4 · 40 minutes left, ends at "
private const val NOT_LOADED = "Couldn’t load Continue watching."
private const val ACCOUNT_LIMIT = """{"action":"retry","reason":"account-stream-limit","service":"jellyscale"}"""
private const val UNAVAILABLE_ANSWER = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""

// The Quiet Coast part-way through, as the contract's example has it.
private const val COAST_ENTRY = """{"film":{"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","label":null,""" +
    """"name":"The Quiet Coast","poster":null,"widePicture":null,"year":1961},"lengthMs":6840000,"positionMs":3120000}"""

// An episode of The Harbour 10 of its 50 minutes in, numbered in its season or among the specials.
private fun harbourEntry(id: String, number: Int, specials: Boolean, poster: String? = null, name: String? = null) =
    """{"episode":{"id":"$id","lastNumber":null,"name":${quoted(name)},"number":$number,"ready":true,""" +
        """"seasonName":null,""" +
        """"seasonNumber":${if (specials) 0 else 2},"seasonSpecials":$specials,"showName":"The Harbour"},""" +
        """"lengthMs":3000000,"positionMs":600000,"show":{"id":"$HARBOUR_ID","name":"The Harbour",""" +
        """"poster":${quoted(poster)},"widePicture":null,"year":2012}}"""

private fun quoted(words: String?) = words?.let { "\"$it\"" } ?: "null"

private fun entries(vararg entries: String) = """{"entries":[${entries.joinToString(",")}],"next":null}"""

private val HARBOUR = entries(harbourEntry(HARBOUR_EPISODE_ID, 4, specials = false))
private val HARBOUR_AND_COAST = entries(harbourEntry(HARBOUR_EPISODE_ID, 4, specials = false), COAST_ENTRY)

// The Harbour's page with an episode ready to play before the one Continue watching holds, which isn't ready, and no
// server continueEpisode overriding it.
private fun harbourWithResumedNotReady(body: String): String {
    val title = JSONObject(body)
    if (title.getString("kind") != "show") return body
    val episodes = title.getJSONArray("seasons").getJSONObject(0).getJSONArray("episodes")
    val resumed = episodes.getJSONObject(0).put("ready", false)
    val ready = JSONObject(resumed.toString()).put("id", READY_EPISODE_ID).put("ready", true)
    title.getJSONArray("seasons").getJSONObject(0).put("episodes", JSONArray().put(ready).put(resumed))
    title.put("continueEpisode", JSONObject.NULL)
    return title.toString()
}

// What Home does with each answer Continue watching gives: what it holds, where focus is as it comes, and the order
// the answers come in.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class HomeContinueAnswersTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make

    // Whether Try again's held answer has been let go and sent.
    @Volatile private var served = false

    @Before
    fun signIn() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        app.server.close()
    }

    // A show part-way through an episode and a special keeps both: the special stays in the row under the lead.
    @Test
    fun aShowsSecondPlaceStaysInTheRowUnderItsFirst() {
        val both = entries(
            harbourEntry(HARBOUR_EPISODE_ID, 4, specials = false),
            harbourEntry(SPECIAL_ID, 3, specials = true),
        )
        jellyscale.continueWatching = { answer(200, both) }
        openHome()
        compose.waitForFocus(HARBOUR_RESUME)

        compose.onNodeWithText("Continue watching").assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Harbour, no picture, ")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Harbour, no picture, ")
    }

    // A Continue watching card with a poster and no wide picture is a type card, never a poster in a wide slot.
    @Test
    fun aWideCardWithOnlyAPosterIsATypeCard() {
        val posterOnly = entries(COAST_ENTRY, harbourEntry(HARBOUR_EPISODE_ID, 4, false, HARBOUR_POSTER))
        jellyscale.continueWatching = { answer(200, posterOnly) }
        openHome()
        compose.waitForFocus(COAST_RESUME)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Quiet Coast, no picture, 1961")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Harbour, no picture, ")
        val typeWords = (hasTestTag(LETTER_TAG) or hasTestTag(NAME_TAG)) and hasAnyAncestor(isFocused())
        assertTrue(compose.onAllNodes(typeWords, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    // The show's page never offers to resume an episode that isn't ready: Play plays the first one that is.
    @Test
    fun anEpisodeNotReadyIsNeverResumedOnItsPage() {
        jellyscale.continueWatching = { answer(200, HARBOUR) }
        jellyscale.titles = ::harbourWithResumedNotReady
        openHome()
        compose.waitForFocus(HARBOUR_RESUME)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        assertEquals(READY_EPISODE_ID, jellyscale.plays.single().json.getString("titleId"))
    }

    // A show's episode played from Home is named as its page names it: a refusal heads with the episode's own name and
    // goes back to the show.
    @Test
    fun anEpisodePlayedFromHomeIsNamedByItsOwnName() {
        val named = harbourEntry(HARBOUR_EPISODE_ID, 4, specials = false, name = "The Night Ferry")
        jellyscale.continueWatching = { answer(200, entries(named)) }
        jellyscale.play = { answer(409, ACCOUNT_LIMIT) }
        openHome()
        compose.waitForFocus("Resume “The Night Ferry”")

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { compose.hasWords("The Night Ferry can’t play right now") }
        assertTrue(shows("Back to The Harbour"))
    }

    // Continue watching that says the account is no longer signed in ends it: Who's watching? comes back, and
    // nothing of the library stays on the screen.
    @Test
    fun continueWatchingThatSaysSignedOutEndsTheSignIn() {
        jellyscale.continueWatching = { answer(401, NOT_SIGNED_IN_REFUSAL) }
        openHome()

        compose.waitForFocus("Add an account")
        assertFalse(compose.hasWords("Recently added"))
    }

    // Home's own list that failed says so while Continue watching is still asking, and its answer moves nothing.
    @Test
    fun aFailedHomeDoesNotWaitForContinueWatching() {
        jellyscale.films = "unreadable"
        val answers = holdContinueWatching(HARBOUR)
        openHome()

        compose.waitForFocus("Try again")
        assertFalse(served)
        answers.countDown()

        assertFalse(focusLeaves("Try again"))
    }

    // An empty Home has no titles for Continue watching to hold, so it says so without waiting for that answer.
    @Test
    fun anEmptyHomeDoesNotWaitForContinueWatching() {
        jellyscale.films = """{"films":[],"next":null}"""
        jellyscale.shows = """{"next":null,"shows":[]}"""
        val answers = holdContinueWatching(entries())
        openHome()

        compose.waitUntil(TIMEOUT) { compose.hasWords("Nothing here yet") }
        compose.waitForFocus("Home")
        assertFalse(served)
        answers.countDown()

        assertFalse(focusLeaves("Home"))
    }

    // A play that changes Continue watching brings its new lead, and focus, still on Home, moves to its Resume.
    @Test
    fun aChangedAnswerAfterAPlayFocusesTheNewLead() {
        val asks = AtomicInteger()
        jellyscale.continueWatching = {
            val first = asks.incrementAndGet() == 1
            answer(200, if (first) entries(COAST_ENTRY, harbourEntry(HARBOUR_EPISODE_ID, 4, false)) else HARBOUR_AND_COAST)
        }
        openHome()
        compose.waitForFocus(COAST_RESUME)

        playTheLeadAndLeave()

        compose.waitForFocus(HARBOUR_RESUME)
    }

    // A play that changes Continue watching while the viewer has gone to the rail leaves focus on the rail.
    @Test
    fun aChangedAnswerAfterAPlayLeavesFocusOnTheRail() {
        val asks = AtomicInteger()
        val answers = CountDownLatch(1)
        jellyscale.continueWatching = {
            if (asks.incrementAndGet() == 1) {
                answer(200, entries(COAST_ENTRY, harbourEntry(HARBOUR_EPISODE_ID, 4, false)))
            } else {
                answers.await(TIMEOUT, TimeUnit.MILLISECONDS)
                answer(200, HARBOUR_AND_COAST)
            }
        }
        openHome()
        compose.waitForFocus(COAST_RESUME)
        playTheLeadAndLeave()
        compose.waitForFocus(COAST_RESUME)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Home")

        answers.countDown()
        compose.waitUntil(TIMEOUT) { shows(HARBOUR_RESUME) }
        compose.waitForIdle()

        compose.assertFocused("Home")
    }

    // A play that empties Continue watching while the viewer is in Settings leaves focus there, while Home chooses its
    // lead again underneath.
    @Test
    fun anEmptiedAnswerWhileInSettingsLeavesFocusThere() {
        val asks = AtomicInteger()
        val answers = CountDownLatch(1)
        jellyscale.continueWatching = {
            if (asks.incrementAndGet() == 1) {
                answer(200, entries(COAST_ENTRY))
            } else {
                answers.await(TIMEOUT, TimeUnit.MILLISECONDS)
                served = true
                answer(200, entries())
            }
        }
        openHome()
        compose.waitForFocus(COAST_RESUME)
        playTheLeadAndLeave()
        compose.waitForFocus(COAST_RESUME)
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("Settings")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLanguages(NOTHING_SET)
        val inSettings = compose.focusedName()

        answers.countDown()
        compose.waitUntil(TIMEOUT) { served }

        assertFalse(focusLeaves(inSettings))
        repeat(2) { compose.press(KEYCODE_BACK) }
        compose.waitUntil(TIMEOUT) { shows(COAST_PLAY) }
    }

    // Continue watching brought by Try again while the viewer has gone to the rail leaves focus on the rail.
    @Test
    fun anAnswerLeavesFocusOnTheRail() {
        val answers = waitForTryAgain()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Home")

        answers.countDown()
        compose.waitUntil(TIMEOUT) { hasHeading() }
        compose.waitForIdle()

        compose.assertFocused("Home")
    }

    // Continue watching brought by Try again while Settings is open leaves focus in Settings.
    @Test
    fun anAnswerLeavesFocusInSettings() {
        val answers = waitForTryAgain()
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("Settings")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLanguages(NOTHING_SET)
        val inSettings = compose.focusedName()

        answers.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.continueWatchingAsks.size == 2 && served }

        assertFalse(focusLeaves(inSettings))
        repeat(2) { compose.press(KEYCODE_BACK) }
        compose.waitUntil(TIMEOUT) { hasHeading() }
    }

    // An answer to an older ask that comes after a newer one's never replaces it: Try again still asking when a play
    // ends, whose own ask answers first, leaves Home with what the newer ask brought.
    @Test
    fun theNewestAskWins() {
        val firstRetry = CountDownLatch(1)
        val older = CountDownLatch(1)
        val asks = AtomicInteger()
        jellyscale.continueWatching = {
            when (asks.incrementAndGet()) {
                1 -> answer(503, UNAVAILABLE_ANSWER)
                2 -> {
                    firstRetry.countDown()
                    older.await(TIMEOUT, TimeUnit.MILLISECONDS)
                    answer(200, entries(COAST_ENTRY))
                }
                else -> answer(200, HARBOUR)
            }
        }
        openHome()
        compose.waitForFocus(COAST_PLAY)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_CENTER)
        firstRetry.await(TIMEOUT, TimeUnit.MILLISECONDS)
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus(COAST_PLAY)

        playTheLeadAndLeave()
        compose.waitUntil(TIMEOUT) { shows(HARBOUR_RESUME) }
        older.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.continueWatchingAsks.size == 3 }

        assertFalse(runCatching { compose.waitUntil(1_000) { shows(COAST_RESUME) } }.isSuccess)
        assertTrue(shows(HARBOUR_RESUME))
    }

    private fun openHome() {
        compose.openWithRemote(compose.activityRule.scenario)
    }

    // Home whose Continue watching didn't load, with Try again pressed and its answer held until the latch is let go.
    private fun waitForTryAgain(): CountDownLatch {
        jellyscale.continueWatching = { answer(503, UNAVAILABLE_ANSWER) }
        openHome()
        compose.waitForFocus(COAST_PLAY)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")
        val answers = CountDownLatch(1)
        jellyscale.continueWatching = {
            answers.await(TIMEOUT, TimeUnit.MILLISECONDS)
            served = true
            answer(200, HARBOUR_AND_COAST)
        }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.continueWatchingAsks.size == 2 }
        return answers
    }

    // Continue watching that answers `body` once the latch is let go. It waits longer than a test waits for the screen,
    // so that a screen that waits for it fails.
    private fun holdContinueWatching(body: String): CountDownLatch {
        val answers = CountDownLatch(1)
        jellyscale.continueWatching = {
            answers.await(2 * TIMEOUT, TimeUnit.MILLISECONDS)
            served = true
            answer(200, body)
        }
        return answers
    }

    private fun playTheLeadAndLeave() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && players.last().media != null }
        compose.waitForIdle()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
    }

    private fun hasHeading() = compose.hasWords("Continue watching") && !compose.hasWords(NOT_LOADED)

    // Whether focus moves off `name` within a second.
    private fun focusLeaves(name: String) =
        runCatching { compose.waitUntil(1_000) { compose.focusedNameOrNull() != name } }.isSuccess

    // Whether a control on the screen is named `name`, or begins so.
    private fun shows(name: String) = compose.onAllNodes(
        hasContentDescription(name, substring = true) or hasText(name, substring = true),
    ).fetchSemanticsNodes().isNotEmpty()
}
