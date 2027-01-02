package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val CONFIRM_BODY_BIND = "It has to sign in again to play anything. Something already playing there may " +
    "not stop straight away."

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsDevicesBindingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    // Home reads the devices as it opens: what the server is to answer is scripted first.
    private fun openHome() {
        compose.openAsTheAccount()
        compose.setTheEvening()
    }

    @After
    fun stop() {
        restoreTheClock()
        app.server.close()
    }

    private val oldRows = listOf(
        deviceJson(DEVICE_CURRENT_ID, "Old account device", current = true),
        deviceJson(DEVICE_CHROME_ID, "Old other device"),
    )
    private val newRows = listOf(
        deviceJson(DEVICE_LIVING_ROOM_ID, "New account device", current = true),
        deviceJson(DEVICE_SECOND_ACCOUNT_ID, "New other device"),
    )

    @Test
    fun aChangedAccountDropsStaleRowsAndControlsBeforeRefetchingUnderTheNewCredential() {
        val newAsked = CountDownLatch(1)
        val releaseNew = CountDownLatch(1)
        app.jellyscale.deviceListAnswer = { asked ->
            if (asked.authorization == "Bearer credential-1") {
                answer(200, deviceListJson(oldRows))
            } else {
                newAsked.countDown()
                releaseNew.await(TIMEOUT, TimeUnit.MILLISECONDS)
                answer(200, deviceListJson(newRows))
            }
        }
        openHome()
        compose.openSignedInDevices()
        compose.waitForSectionValue("2 devices")
        val oldOther = "Old other device"
        compose.onNode(hasContentDescription(oldOther, substring = true)).assertExists()

        // Open the old account's confirmation, then change the signed-in account underneath it.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.onNode(hasText(CONFIRM_BODY_BIND)).assertExists()

        app.signInToServer()
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            newAsked.count == 0L
        }

        compose.onAllNodes(hasContentDescription(oldOther, substring = true)).assertCountEquals(0)
        compose.onNode(hasText(CONFIRM_BODY_BIND)).assertDoesNotExist()
        assertTrue(app.jellyscale.deviceSignOuts.isEmpty())

        releaseNew.countDown()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Signed-in devices, 2 devices" }
        compose.onNode(hasContentDescription("New account device", substring = true)).assertExists()
        compose.onAllNodes(hasContentDescription(oldOther, substring = true)).assertCountEquals(0)
        assertTrue(app.jellyscale.deviceLists.any { it.authorization == "Bearer credential-2" })
    }

    @Test
    fun aListAnswerForTheOldCredentialIsDiscarded() {
        val oldAsked = CountDownLatch(1)
        val releaseOld = CountDownLatch(1)
        app.jellyscale.deviceListAnswer = { asked ->
            if (asked.authorization == "Bearer credential-1") {
                oldAsked.countDown()
                releaseOld.await(TIMEOUT, TimeUnit.MILLISECONDS)
                answer(200, deviceListJson(oldRows))
            } else {
                answer(200, deviceListJson(newRows))
            }
        }
        openHome()
        compose.openSignedInDevices()
        assertTrue(oldAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))

        app.signInToServer()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Signed-in devices, 2 devices" }
        compose.onNode(hasContentDescription("New account device", substring = true)).assertExists()

        releaseOld.countDown()
        Thread.sleep(300)
        compose.waitForIdle()
        compose.onNode(hasContentDescription("New account device", substring = true)).assertExists()
        compose.onAllNodes(hasContentDescription("Old account device", substring = true)).assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("Old other device", substring = true)).assertCountEquals(0)
    }

    @Test
    fun aSignOutInFlightStaysOnItsCredentialAndIsNotRetriedWithANewerOne() {
        val deleteAsked = CountDownLatch(1)
        val releaseDelete = CountDownLatch(1)
        app.jellyscale.deviceListAnswer = { asked ->
            if (asked.authorization == "Bearer credential-1") {
                answer(200, deviceListJson(oldRows))
            } else {
                answer(200, deviceListJson(newRows))
            }
        }
        app.jellyscale.deviceSignOutAnswer = {
            deleteAsked.countDown()
            releaseDelete.await(TIMEOUT, TimeUnit.MILLISECONDS)
            answer(401, """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}""")
        }
        openHome()
        compose.openSignedInDevices()
        compose.waitForSectionValue("2 devices")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(deleteAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))
        assertEquals(1, app.jellyscale.deviceSignOuts.size)
        assertEquals("Bearer credential-1", app.jellyscale.deviceSignOuts.single().authorization)

        app.signInToServer()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Signed-in devices, 2 devices" }
        compose.onNode(hasContentDescription("New account device", substring = true)).assertExists()
        // Open the new account's confirmation, then let the old sign-out finish stale underneath it.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.contains("New other device") == true }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }

        releaseDelete.countDown()
        Thread.sleep(500)
        compose.waitForIdle()

        assertEquals(1, app.jellyscale.deviceSignOuts.size)
        assertEquals("Bearer credential-1", app.jellyscale.deviceSignOuts.single().authorization)
        assertEquals(2, app.signIns.signedIn.value.size)
        compose.onNode(hasContentDescription("New account device", substring = true)).assertExists()
        assertEquals("Cancel", compose.focusedName())
        compose.onNode(hasText(CONFIRM_BODY_BIND)).assertExists()
    }
}
