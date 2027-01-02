package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_ENTER
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val NOTE = "Signing a device out ends its session at once. It has to sign in again to play anything, " +
    "though something already playing there may not stop straight away."
private const val CONFIRM_BODY = "It has to sign in again to play anything. Something already playing there may not " +
    "stop straight away."
private const val THREE_ROWS = "3 devices"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsDevicesTest {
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

    private fun threeDevices() = listOf(
        deviceJson(
            DEVICE_CHROME_ID, "Chrome on macOS", app = "web",
            signedInAt = "2026-12-01T12:00:00Z", lastUsedAt = "2026-12-02T01:00:00Z",
        ),
        deviceJson(
            DEVICE_LIVING_ROOM_ID, "Living room TV",
            signedInAt = "2026-11-21T12:00:00Z", lastUsedAt = "2026-11-30T12:00:00Z",
        ),
        deviceJson(
            DEVICE_CURRENT_ID, "SHIELD Android TV", current = true,
            signedInAt = "2026-11-21T12:00:00Z", lastUsedAt = "bad",
        ),
    )

    private fun openThreeDevices() {
        app.jellyscale.deviceListAnswer = { answer(200, deviceListJson(threeDevices())) }
        openHome()
        compose.openSignedInDevices()
        compose.waitForSectionValue(THREE_ROWS)
    }

    private fun signOutRowSpoken(name: String, dates: String): String =
        "${isolated(name)}, $dates, Sign out"

    private fun currentSpoken(name: String, dates: String): String =
        "${isolated(name)}, $dates, This device"

    @Test
    fun theDevicesSectionRowDoesNotClaimZeroDevicesWhileTheyAreBeingRead() {
        val release = CountDownLatch(1)
        app.jellyscale.deviceListAnswer = {
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            answer(200, deviceListJson(threeDevices()))
        }
        openHome()
        compose.openSettingsFromHome()

        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("Signed-in devices, Loading…")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasContentDescription("Signed-in devices, 0 devices")).assertDoesNotExist()
        release.countDown()
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("Signed-in devices, 3 devices")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun listShowsCurrentFirstCountDatesNoteAndNoAddressOrLocation() {
        openThreeDevices()

        compose.onNode(hasContentDescription("Signed-in devices, 3 devices")).assertExists()
        val current = currentSpoken(
            "SHIELD Android TV",
            "Signed in November 21 · Last used now",
        )
        val chrome = signOutRowSpoken(
            "Chrome on macOS",
            "Signed in December 1 · Last used today",
        )
        val living = signOutRowSpoken(
            "Living room TV",
            "Signed in November 21 · Last used November 30",
        )
        compose.onNode(hasContentDescription(current)).assertExists()
        compose.onNode(hasContentDescription(chrome)).assertExists()
        compose.onNode(hasContentDescription(living)).assertExists()
        compose.onNode(hasText(NOTE)).assertIsDisplayed()
        assertTrue(
            compose.onNode(hasContentDescription(current)).fetchSemanticsNode().boundsInRoot.top <
                compose.onNode(hasContentDescription(chrome)).fetchSemanticsNode().boundsInRoot.top,
        )
        assertTrue(app.jellyscale.deviceSignOuts.isEmpty())
        compose.saveDeviceShot("tv-Settings-Devices.png")
    }

    @Test
    fun aSingleDeviceShowsTheSingularCountAndTakesNoSignOutControl() {
        app.jellyscale.deviceListAnswer = {
            answer(200, deviceListJson(listOf(deviceJson(DEVICE_CURRENT_ID, "SHIELD Android TV", current = true))))
        }
        openHome()
        compose.openSignedInDevices()
        compose.waitForSectionValue("1 device")

        compose.onNode(hasContentDescription("Signed-in devices, 1 device")).assertExists()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Signed-in devices, 1 device", compose.focusedName())
        val current = currentSpoken("SHIELD Android TV", "Signed in November 21 · Last used now")
        compose.onNode(hasContentDescription(current)).assertExists()
        compose.onAllNodes(hasContentDescription("Sign out", substring = true)).assertCountEquals(0)
    }

    @Test
    fun untrustedNamesAndInvalidDatesAreShownSafely() {
        val hostile = "  Chrome\u202E\u0007 <img src=x>  "
        app.jellyscale.deviceListAnswer = {
            answer(
                200,
                deviceListJson(
                    listOf(
                        deviceJson(
                            DEVICE_CURRENT_ID, hostile, app = "web", current = true,
                            signedInAt = "2026-12-01T12:00:00Z", lastUsedAt = "bad",
                        ),
                        deviceJson(
                            DEVICE_CHROME_ID, null, app = "Firefox on Android",
                            signedInAt = "2026-02-30T12:00:00Z", lastUsedAt = "not-a-date",
                        ),
                    ),
                ),
            )
        }
        openHome()
        compose.openSignedInDevices()
        compose.waitForSectionValue("2 devices")

        val current = currentSpoken("Chrome <img src=x>", "Signed in December 1 · Last used now")
        val fallback = signOutRowSpoken("Firefox on Android", "Signed in Unknown · Last used Unknown")
        compose.onNode(hasContentDescription(current)).assertExists()
        compose.onNode(hasContentDescription(fallback)).assertExists()
        assertFalse(current.contains('\u202E'))
        assertFalse(fallback.contains('\u202E'))

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(fallback, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.onNode(hasText("Sign out ${isolated("Firefox on Android")}?")).assertIsDisplayed()
        compose.onNode(hasText(CONFIRM_BODY)).assertIsDisplayed()
        compose.press(KEYCODE_BACK)
        assertEquals(fallback, compose.focusedName())
    }

    @Test
    fun selectOpensTheConfirmationWithCancelFocusedAndApprovedWording() {
        openThreeDevices()
        val chrome = signOutRowSpoken("Chrome on macOS", "Signed in December 1 · Last used today")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(chrome, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.onNode(hasText("Sign out ${isolated("Chrome on macOS")}?")).assertIsDisplayed()
        compose.onNode(hasText(CONFIRM_BODY)).assertIsDisplayed()
        assertFalse(compose.hasWords("server"))
        compose.saveDeviceShot("tv-Settings-Devices-Confirm.png")

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Sign out", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Sign out", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Cancel", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals(chrome, compose.focusedName())

        // TalkBack's click and a keyboard's Enter open the same question as the remote's Select.
        compose.onNode(hasContentDescription(chrome)).performClick()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_BACK)
        assertEquals(chrome, compose.focusedName())
        compose.press(KEYCODE_ENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(chrome, compose.focusedName())
        assertTrue(app.jellyscale.deviceSignOuts.isEmpty())
    }
}
