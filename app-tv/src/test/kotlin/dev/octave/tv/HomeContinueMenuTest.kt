package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val MENU_UNAVAILABLE = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""

// The Quiet Coast part-way through, then The Harbour's fourth episode of season two, as the contract's example has it.
private const val TWO_TO_CONTINUE = """{"entries":[{"film":{"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f",""" +
    """"label":null,"name":"The Quiet Coast","poster":null,"widePicture":null,"year":1961},"lengthMs":6840000,""" +
    """"positionMs":3120000},{"episode":{"id":"9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12","lastNumber":null,""" +
    """"name":null,"number":4,"ready":true,"seasonName":null,"seasonNumber":2,"seasonSpecials":false,""" +
    """"showName":"The Harbour"},"lengthMs":null,"positionMs":0,"show":{"id":"0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11",""" +
    """"name":"The Harbour","poster":null,"widePicture":null,"year":2012}}],"next":null}"""

// Continue watching that comes while Who's watching? lies over Home leaves focus there, and Home has it underneath.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class HomeContinueMenuTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    @After
    fun stop() = app.server.close()

    @Test
    fun anAnswerLeavesFocusOnWhosWatching() {
        app.jellyscale.continueWatching = { answer(503, MENU_UNAVAILABLE) }
        compose.openAsTheAccount()
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")
        val answers = CountDownLatch(1)
        val sent = CountDownLatch(1)
        app.jellyscale.continueWatching = {
            answers.await(TIMEOUT, TimeUnit.MILLISECONDS)
            answer(200, TWO_TO_CONTINUE).also { sent.countDown() }
        }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { app.jellyscale.continueWatchingAsks.size == 2 }

        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Maya", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForWhosWatching()
        answers.countDown()
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForWhosWatching()

        compose.press(KEYCODE_BACK)
        compose.waitUntil(TIMEOUT) { compose.hasWords("Continue watching") }
        compose.waitForIdle()
        assertEquals("Maya", compose.focusedName())
    }
}
