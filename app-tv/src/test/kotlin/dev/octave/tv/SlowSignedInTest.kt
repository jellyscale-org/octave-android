package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val systemStore = RememberedServer.opening

// A store whose writes wait until the test lets them through, so keeping the address takes as long as it says.
private class HeldStore : DataStore<Preferences> {
    val release = CompletableDeferred<Unit>()
    private val kept = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = kept

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        release.await()
        return transform(kept.value).also { kept.value = it }
    }
}

// When keeping the server's address holds up the move to Home for over a second, the code screen says the TV is
// signed in, in its sentence's place, with nothing to press; Home follows once the address is kept.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignInApp::class)
class SlowSignedInTest {
    private val store = HeldStore()

    // Opened before Octave is, so the sign-in keeps its address in this store.
    @get:Rule(order = 0)
    val heldStore = object : ExternalResource() {
        override fun before() {
            RememberedServer.opening = { RememberedServer(store) }
        }

        override fun after() {
            RememberedServer.opening = systemStore
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val server get() = ApplicationProvider.getApplicationContext<SignInApp>().signIn

    @Test
    fun aSlowMoveToHomeSaysSignedIn() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.typeAddress("media.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting())
        compose.waitForIdle()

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

        store.release.complete(Unit)
        compose.waitForText("Continue watching")
    }
}
