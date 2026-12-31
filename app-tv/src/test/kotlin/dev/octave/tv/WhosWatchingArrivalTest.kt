package dev.octave.tv

import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.SAM
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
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

private const val MAYA_DISC = "Maya, media.example.com · signed in on December 3"
private const val SAM_DISC = "Sam, media.example.com · signed in on December 3"
private const val NAMED_DISC = "Maya, The Reyes"
private const val FIRST_ADDRESS_LABEL = "media.example.com · signed in on December 3"
private const val SECOND_ADDRESS_LABEL = "films.example.net · signed in on December 9"
private const val NAME_LABEL = "The Okafors"
private const val TRY_AGAIN = "Try again, media.example.com · signed in on December 3"
private const val ADD_AN_ACCOUNT = "Add an account"
private const val LOADING = "Loading…"

// Well short of the half second a quick answer has, and well past the second focus waits for another account.
private const val A_MOMENT = 10
private const val PAST_THE_WAIT = 75

private const val OPENING_MILLIS = 30_000L

private enum class ArrivalFrame { Blank, Ringed, Ringless }

// Who's watching? as Octave opens, read frame by frame: nothing of it shows before its discs, with the ring on the one
// that takes focus.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TwoAccountsApp::class)
class WhosWatchingArrivalTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<TwoAccountsApp>()

    private val told = mutableMapOf<SignedInServer, CompletableDeferred<Unit>>()

    @Before
    fun holdTheProfiles() {
        told[app.first] = CompletableDeferred()
        told[app.second] = CompletableDeferred()
        app.profileCalls.list = { account ->
            told.getValue(account).await()
            null
        }
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    // A cold start with the clock stopped, so that no frame the viewer would see goes by unread.
    private fun open() {
        val scenario = compose.activityRule.scenario
        compose.waitUntil(OPENING_MILLIS) { opened(scenario) }
        compose.mainClock.autoAdvance = false
        scenario.onActivity { ViewModelProvider(it)[KeptOpening::class.java].opening = null }
        compose.openAgain(scenario)
        compose.waitUntil(OPENING_MILLIS) {
            compose.mainClock.advanceTimeByFrame()
            opened(scenario)
        }
    }

    private fun answer(vararg accounts: SignedInServer) = accounts.forEach { told.getValue(it).complete(Unit) }

    private fun frames(count: Int, disc: String): List<ArrivalFrame> = List(count) {
        Thread.sleep(5)
        compose.mainClock.advanceTimeByFrame()
        frame(disc)
    }

    private fun frame(disc: String): ArrivalFrame {
        if (compose.screen().isOneColor()) return ArrivalFrame.Blank
        val node = compose.onAllNodes(hasContentDescription(disc)).fetchSemanticsNodes().singleOrNull()
            ?: return ArrivalFrame.Ringless
        return if (compose.drawnRing(node.boundsInRoot) == null) ArrivalFrame.Ringless else ArrivalFrame.Ringed
    }

    private fun Bitmap.isOneColor(): Boolean {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels.all { it == pixels.first() }
    }

    private fun assertArrivesRinged(seen: List<ArrivalFrame>) {
        assertFalse("$seen", ArrivalFrame.Ringless in seen)
        assertEquals("$seen", ArrivalFrame.Ringed, seen.last())
    }

    @Test
    fun theFirstFrameThatShowsTheScreenShowsItsDiscsAndTheRing() {
        open()
        val before = frames(A_MOMENT, MAYA_DISC)
        answer(app.first, app.second)

        val seen = before + frames(A_MOMENT, MAYA_DISC)

        assertEquals("$seen", ArrivalFrame.Blank, seen.first())
        assertArrivesRinged(seen)
    }

    // The ring is drawn in the first frame, so a press made on seeing it must not be lost.
    @Test
    fun selectInTheFirstFrameThatShowsTheRingOpensThatProfile() {
        open()
        answer(app.first, app.second)
        var frames = 0
        while (frames(1, MAYA_DISC).single() != ArrivalFrame.Ringed) assertTrue(++frames < PAST_THE_WAIT)

        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        }
        compose.mainClock.autoAdvance = true

        compose.waitUntil(OPENING_MILLIS) { app.profileCalls.asked.any { it.startsWith("select") } }
    }

    @Test
    fun theProfileUsedLastDoesNotWaitForAnotherAccount() {
        runBlocking { KeptSettings.of(app).rememberLastProfile(fingerprintOf(app.first, SAM)) }
        open()
        answer(app.first)

        assertArrivesRinged(frames(A_MOMENT, SAM_DISC))
    }

    @Test
    fun anAccountThatNeverAnswersKeepsNoOtherBack() {
        open()
        answer(app.first)

        assertArrivesRinged(frames(PAST_THE_WAIT, MAYA_DISC))
    }

    @Test
    fun backLeavesOctaveWhileNothingShows() {
        open()
        assertEquals(listOf(ArrivalFrame.Blank), frames(1, MAYA_DISC))

        compose.pressUndrawn(KEYCODE_BACK)

        assertTrue(compose.activity.isFinishing)
    }

    // A server slow to answer doesn't leave the screen blank for good: it says it is loading, once, with no placeholder
    // discs, and what is around the discs stays where it is as they come.
    @Test
    fun aSlowAnswerShowsTheScreenLoadingAndNothingMovesAsTheDiscsCome() {
        open()
        assertEquals(ArrivalFrame.Ringless, frames(PAST_THE_WAIT, MAYA_DISC).last())
        compose.onAllNodes(hasContentDescription(LOADING)).assertCountEquals(1)
        compose.onAllNodes(hasTestTag(LOADING_PICTURE_TAG)).assertCountEquals(0)
        val heading = bounds(hasText(WHOS_WATCHING))
        val addAnAccount = bounds(hasText(ADD_AN_ACCOUNT))

        answer(app.first, app.second)

        assertEquals(ArrivalFrame.Ringed, frames(PAST_THE_WAIT, MAYA_DISC).last())
        assertEquals(heading, bounds(hasText(WHOS_WATCHING)))
        assertEquals(addAnAccount, bounds(hasText(ADD_AN_ACCOUNT)))
    }

    @Test
    fun profilesThatNeverComeArriveAsTryAgainWithTheRing() {
        app.profileCalls.list = { Answered.Failed }
        open()

        assertArrivesRinged(frames(A_MOMENT, TRY_AGAIN))
    }

    // With nothing to choose, there is no disc for a label to change under.
    @Test
    fun tryAgainDoesNotWaitForTheAccountsName() {
        app.profileCalls.naming = { awaitCancellation() }
        app.profileCalls.list = { Answered.Failed }
        open()

        assertArrivesRinged(frames(A_MOMENT, TRY_AGAIN))
    }

    @Test
    fun anAccountThatCantBeReachedNeverReadsAsItsAddressBeforeItsNameComes() {
        val named = CompletableDeferred<Unit>()
        app.profileCalls.named(app.first, NAME_LABEL)
        app.profileCalls.naming = {
            named.await()
            if (it == app.second) Answered.Failed else null
        }
        app.profileCalls.list = { Answered.Failed }
        open()
        frames(PAST_THE_WAIT, TRY_AGAIN)

        compose.onAllNodes(hasText(FIRST_ADDRESS_LABEL)).assertCountEquals(0)
        compose.onAllNodes(hasText(SECOND_ADDRESS_LABEL)).assertCountEquals(0)

        named.complete(Unit)
        frames(A_MOMENT, TRY_AGAIN)

        compose.onAllNodes(hasText(NAME_LABEL)).assertCountEquals(1)
        compose.onAllNodes(hasText(SECOND_ADDRESS_LABEL)).assertCountEquals(1)
    }

    // An account's name is asked beside its profiles and may answer after them: its label never reads as the address
    // and then changes.
    @Test
    fun anAccountsNameArrivesWithItsDiscs() {
        app.profileCalls.named(app.first, "The Reyes")
        val named = CompletableDeferred<Unit>()
        app.profileCalls.naming = {
            named.await()
            null
        }
        open()
        answer(app.first, app.second)
        val before = frames(A_MOMENT, NAMED_DISC)
        named.complete(Unit)

        assertArrivesRinged(before + frames(A_MOMENT, NAMED_DISC))
    }

    @Test
    fun aNameThatNeverAnswersKeepsTheDiscsNoLongerThanAQuickAnswerHas() {
        app.profileCalls.naming = { awaitCancellation() }
        open()
        answer(app.first, app.second)

        assertArrivesRinged(frames(PAST_THE_WAIT, MAYA_DISC))
    }

    @Test
    fun anAccountStillLoadingNeverReadsAsItsAddressBeforeItsNameComes() {
        val named = CompletableDeferred<Unit>()
        app.profileCalls.named(app.second, NAME_LABEL)
        app.profileCalls.naming = {
            named.await()
            null
        }
        open()
        frames(PAST_THE_WAIT, MAYA_DISC)

        compose.onAllNodes(hasText(FIRST_ADDRESS_LABEL)).assertCountEquals(0)
        compose.onAllNodes(hasText(SECOND_ADDRESS_LABEL)).assertCountEquals(0)

        named.complete(Unit)
        frames(A_MOMENT, MAYA_DISC)

        compose.onAllNodes(hasText(NAME_LABEL)).assertCountEquals(1)
    }

    // A name already known shows with the discs still to come, and no sooner than they stand in.
    @Test
    fun aNameKnownAlreadyShowsAsThePlaceholderDiscsDo() {
        app.profileCalls.named(app.second, NAME_LABEL)
        runBlocking { KeptSettings.of(app).rememberLastProfile(fingerprintOf(app.first, SAM)) }
        open()
        answer(app.first)
        frames(A_MOMENT, SAM_DISC)

        compose.onAllNodes(hasText(NAME_LABEL)).assertCountEquals(0)

        frames(PAST_THE_WAIT, SAM_DISC)

        compose.onAllNodes(hasText(NAME_LABEL)).assertCountEquals(1)
    }

    @Test
    fun aNameThatComesAfterTheDiscsTakesItsPlaceWithoutMovingThem() {
        val named = CompletableDeferred<Unit>()
        app.profileCalls.named(app.first, NAME_LABEL)
        app.profileCalls.naming = {
            named.await()
            null
        }
        open()
        answer(app.first, app.second)
        assertArrivesRinged(frames(PAST_THE_WAIT, MAYA_DISC))
        compose.onAllNodes(hasText(FIRST_ADDRESS_LABEL)).assertCountEquals(0)
        val disc = bounds(hasContentDescription(MAYA_DISC))

        named.complete(Unit)
        val after = frames(A_MOMENT, "Maya, $NAME_LABEL")

        assertArrivesRinged(after)
        assertEquals(disc, bounds(hasContentDescription("Maya, $NAME_LABEL")))
        compose.onAllNodes(hasText(NAME_LABEL)).assertCountEquals(1)
    }

    // No name to give, or none that could be asked for: the address and the day tell the account apart.
    @Test
    fun anAccountWithNoNameReadsAsItsAddress() {
        app.profileCalls.naming = { if (it == app.second) Answered.Failed else null }
        open()
        answer(app.first, app.second)
        frames(A_MOMENT, MAYA_DISC)

        compose.onAllNodes(hasText(FIRST_ADDRESS_LABEL)).assertCountEquals(1)
        compose.onAllNodes(hasText(SECOND_ADDRESS_LABEL)).assertCountEquals(1)
    }

    @Test
    fun addAnAccountReadsAsDisabledUntilThereIsSomethingToChoose() {
        open()
        frames(PAST_THE_WAIT, MAYA_DISC)

        compose.onNode(hasText(ADD_AN_ACCOUNT)).assertIsNotEnabled()

        answer(app.first)
        frames(A_MOMENT, MAYA_DISC)

        compose.onNode(hasText(ADD_AN_ACCOUNT)).assertIsEnabled()
    }

    private fun bounds(node: SemanticsMatcher) = compose.onNode(node).fetchSemanticsNode().boundsInRoot
}

// The only account's row holds its empty room with no placeholder discs until the real discs arrive.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestSignInOctaveApp::class)
class WhosWatchingOneAccountArrivalTest {
    private val app = AnswersWhenToldSignedInFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun theRowHoldsItsRoomWithoutPlaceholderDiscs() {
        val told = CompletableDeferred<Unit>()
        app.profileCalls.list = {
            told.await()
            null
        }
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitUntil(OPENING_MILLIS) {
            compose.onAllNodes(hasText(ADD_AN_ACCOUNT)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasTestTag(LOADING_PICTURE_TAG)).assertCountEquals(0)
        val heading = compose.onNode(hasText(WHOS_WATCHING)).fetchSemanticsNode().boundsInRoot
        val addAnAccount = compose.onNode(hasText(ADD_AN_ACCOUNT)).fetchSemanticsNode().boundsInRoot

        told.complete(Unit)
        compose.waitForFocus("Maya")

        assertEquals(heading, compose.onNode(hasText(WHOS_WATCHING)).fetchSemanticsNode().boundsInRoot)
        assertEquals(addAnAccount, compose.onNode(hasText(ADD_AN_ACCOUNT)).fetchSemanticsNode().boundsInRoot)
    }
}

private fun SemanticsNodeInteraction.top(): Float = fetchSemanticsNode().boundsInRoot.top
