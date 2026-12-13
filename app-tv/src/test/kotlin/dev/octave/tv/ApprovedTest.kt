package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.session.SignInState
import dev.octave.tv.signin.RememberedServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A store whose writes wait until the test lets them through, so keeping the address takes as long as it says.
private class HeldStore : DataStore<Preferences> {
    val release = CompletableDeferred<Unit>()

    // Set once a write has begun, and waits on `release`.
    @Volatile var writing = false

    // What a write throws once released, where set.
    @Volatile var failure: Exception? = null
    private val kept = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = kept

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        writing = true
        release.await()
        failure?.let { throw it }
        return transform(kept.value).also { kept.value = it }
    }
}

// An approved code opens Home straight away; only a move held up for over a second says so on the code screen, in its
// sentence's place, with nothing to press. Keeping the server's address is what the tests hold up.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignInApp::class)
class ApprovedTest {
    private val store = HeldStore()

    // Opened before Octave is, so the sign-in keeps its address in this store.
    @get:Rule(order = 0)
    val heldStore = object : ExternalResource() {
        private var opening = RememberedServer.opening

        override fun before() {
            opening = RememberedServer.opening
            RememberedServer.opening = { RememberedServer(store) }
        }

        override fun after() {
            RememberedServer.opening = opening
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val server get() = ApplicationProvider.getApplicationContext<SignInApp>().signIn

    // Home arriving is the confirmation: no screen says the TV is signed in on the way.
    @Test
    fun approvedOpensHomeStraightAway() {
        store.release.complete(Unit)
        showCode()

        compose.mainClock.autoAdvance = false
        server.send(SignInState.SignedIn)
        var saidSignedIn = false
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            val said = compose.onAllNodes(hasText("signed in", substring = true, ignoreCase = true)).fetchSemanticsNodes()
            saidSignedIn = saidSignedIn || said.isNotEmpty()
            compose.onAllNodes(hasText(HOME)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.mainClock.autoAdvance = true

        assertFalse("a screen said the TV is signed in", saidSignedIn)
        compose.onNode(hasText(HOME)).assertIsDisplayed()
    }

    // A store that can't keep the address, whatever it throws, still lets the approved TV open Home: the sign-in is kept
    // already, and only the next start forgets the server.
    @Test
    fun aStoreThatFailsStillOpensHome() {
        store.failure = IllegalStateException("the store broke")
        store.release.complete(Unit)
        showCode()

        server.send(SignInState.SignedIn)

        compose.waitForText(HOME)
        assertTrue(compose.focusedName().startsWith("Resume"))
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFalse(compose.focusedName().startsWith("Resume"))
    }

    // Presses while it says so go nowhere: Back stays, and Select doesn't reach Home once it opens.
    @Test
    fun aSlowMoveToHomeSaysSignedIn() {
        showCode()

        server.send(SignInState.SignedIn)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()

        compose.onNode(hasText("Signed in")).assertIsDisplayed()
        compose.onNode(hasContentDescription("Code B D F G H J K L")).assertIsDisplayed()
        listOf("Scan the code", "New code", "Use another server").forEach { gone ->
            assertEquals(gone, 0, compose.onAllNodes(hasText(gone, substring = true)).fetchSemanticsNodes().size)
        }
        compose.press(KEYCODE_BACK)
        assertFalse(compose.activity.isFinishing)
        compose.onNode(hasText("Signed in")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)

        store.release.complete(Unit)
        compose.waitForText(HOME)
        compose.waitForIdle()
        compose.onNode(hasText(HOME)).assertIsDisplayed()
        val opening = compose.focusedName()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertNotEquals(opening, compose.focusedName())
    }

    // From the moment the server approves the code, the remote can't cancel or restart the sign-in: Back, Select and
    // Right go nowhere before "Signed in" shows and after it, and Home opens on its own first control.
    @Test
    fun keysDuringTheMoveToHomeGoNowhere() {
        showCode()

        compose.mainClock.autoAdvance = false
        server.send(SignInState.SignedIn)
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            store.writing
        }
        pressEach()
        assertEquals(1, server.starts.get())
        assertFalse(compose.activity.isFinishing)
        assertEquals(0, compose.onAllNodes(hasText("Signed in")).fetchSemanticsNodes().size)

        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        compose.onNode(hasText("Signed in")).assertIsDisplayed()
        pressEach()
        assertEquals(1, server.starts.get())
        compose.mainClock.autoAdvance = true

        store.release.complete(Unit)
        compose.waitForText(HOME)
        compose.waitForIdle()
        assertTrue(compose.focusedName().startsWith("Resume"))
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFalse(compose.focusedName().startsWith("Resume"))
    }

    private fun pressEach() {
        listOf(KEYCODE_BACK, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_BACK).forEach { key ->
            compose.press(key)
        }
    }

    private fun showCode() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.typeAddress("media.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting())
        compose.waitForIdle()
    }
}

private const val HOME = "Continue watching"
