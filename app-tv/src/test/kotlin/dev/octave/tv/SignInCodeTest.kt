package dev.octave.tv

import android.os.Bundle
import android.util.SparseArray
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.tv.signin.HostLookup
import dev.octave.tv.signin.RememberedServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import kotlinx.coroutines.runBlocking

private const val NO_CAMERA_START = "No camera?"
private const val PAGE_REFUSED =
    "This server’s approval page doesn’t use a secure connection, so Octave won’t show it. Ask whoever runs the " +
        "server to fix it."

// What the code screen shows of the server's approval page, what it keeps, and how it opens after a restart.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignInApp::class)
class SignInCodeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val server get() = ApplicationProvider.getApplicationContext<SignInApp>().signIn

    @After
    fun restore() {
        HostLookup.lookup = systemLookup
    }

    // An https page, or plain http whose name leads only to the home network, gets the QR code and the no-camera line.
    @Test
    fun aPlainPageAtHomeIsLinked() {
        namesResolveTo("192.168.1.30")
        openAndShowCode("http://watch.home.arpa/tv")
        compose.waitForText("No camera? On any phone or computer, open http://watch.home.arpa/tv and type the code.")

        compose.onNode(hasContentDescription("QR code: opens http://watch.home.arpa/tv with the code B D F G H J K L"))
            .assertIsDisplayed()
        compose.onNode(hasText("No camera? On any phone or computer, open http://watch.home.arpa/tv and type the code."))
            .assertIsDisplayed()
    }

    // Any other page is never shown or linked: the code, and why there is nothing to scan.
    @Test
    fun aPageNeitherSecureNorAtHomeIsNeitherShownNorLinked() {
        listOf("http://watch.example.com/tv", "octave://approve", "not an address").forEachIndexed { index, page ->
            if (index == 0) openAndShowCode(page) else server.send(waiting(page = page))
            compose.waitForIdle()

            compose.onNode(hasContentDescription("Code B D F G H J K L")).assertIsDisplayed()
            compose.onNode(hasText(PAGE_REFUSED)).assertIsDisplayed()
            assertEquals(0, compose.onAllNodes(hasContentDescription("QR code", substring = true)).fetchSemanticsNodes().size)
            assertEquals(0, compose.onAllNodes(hasText(NO_CAMERA_START, substring = true)).fetchSemanticsNodes().size)
            assertEquals("New code", compose.focusedName())
        }
    }

    // A home name that leads anywhere else is judged as the server's address is: not shown, not linked.
    @Test
    fun aPlainPageWhoseNameLeadsAwayIsNotLinked() {
        namesResolveTo("192.168.1.30", "203.0.113.7")
        openAndShowCode("http://watch.home.arpa/tv")
        compose.waitForText(PAGE_REFUSED)

        assertEquals(0, compose.onAllNodes(hasContentDescription("QR code", substring = true)).fetchSemanticsNodes().size)
        compose.onNode(hasContentDescription("Code B D F G H J K L")).assertIsDisplayed()
    }

    // Neither the code nor its link is ever saved with the screen's state, or written to the log.
    @Test
    fun theCodeIsNeitherSavedNorLogged() {
        openAndShowCode(APPROVAL_PAGE)

        val saved = Bundle()
        compose.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(compose.activity, saved)
        }

        val everything = saved.deepText()
        assertTrue("nothing was saved to search", everything.isNotEmpty())
        assertFalse("the code was saved", everything.contains("BDFG"))
        assertFalse("the link was saved", everything.contains("#code"))
        val logged = ShadowLog.getLogs().joinToString("\n") { it.msg.orEmpty() }
        assertFalse("the code was logged", logged.contains("BDFG"))
        assertFalse("the address was logged", logged.contains("media.example.com"))
    }

    // After a restart in a build that can't keep a sign-in: Who's watching? with nobody, the note above Add a person
    // (the TV's sign-in, SI5). Add a person opens a new code for the server kept, asking nothing first.
    @Test
    fun afterARestartWhosWatchingSaysSoAndAddAPersonOpensACode() {
        keepServer()
        compose.openWithRemote(compose.activityRule.scenario)

        compose.waitForFocus("Add a person")
        compose.onNode(hasText("Approve this TV again")).assertIsDisplayed()
        compose.onNode(hasText("media.example.com")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting())
        compose.waitForFocus("New code")
        assertEquals(0, server.checks.get())
    }

    // Who's watching? is the first screen: Back leaves Octave (screen 09, N9).
    @Test
    fun backOnWhosWatchingLeavesOctave() {
        keepServer()
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Add a person")

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    // Back from the code screen returns to Who's watching?, Add a person focused, with no note (N4, N6).
    @Test
    fun backFromTheCodeReturnsToAddAPerson() {
        keepServer()
        compose.openWithRemote(compose.activityRule.scenario)
        compose.addAPerson()
        server.send(waiting())
        compose.waitForFocus("New code")

        compose.press(KEYCODE_BACK)

        compose.waitForFocus("Add a person")
        assertEquals(0, compose.onAllNodes(hasText("Approve this TV again")).fetchSemanticsNodes().size)
    }

    private fun keepServer() = runBlocking {
        val address = (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address
        RememberedServer.of(ApplicationProvider.getApplicationContext()).keep(address)
    }

    private fun openAndShowCode(page: String) {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.typeAddress("media.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting(page = page))
        compose.waitForIdle()
    }
}

// Every value a bundle holds, nested bundles and lists included, as text.
private fun Bundle.deepText(): String = keySet().joinToString("\n") { key -> "$key=${deepText(get(key))}" }

private fun deepText(value: Any?): String = when (value) {
    is Bundle -> value.deepText()
    is Iterable<*> -> value.joinToString(",") { deepText(it) }
    is Array<*> -> value.joinToString(",") { deepText(it) }
    is SparseArray<*> -> (0 until value.size()).joinToString(",") { deepText(value.valueAt(it)) }
    is Map<*, *> -> value.entries.joinToString(",") { "${it.key}=${deepText(it.value)}" }
    else -> value.toString()
}
