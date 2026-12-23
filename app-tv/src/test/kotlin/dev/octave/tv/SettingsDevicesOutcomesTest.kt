package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import mockwebserver3.MockResponse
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

private const val LOAD_FAILED = "Couldn't load your devices."
private const val SIGN_OUT_FAILED = "Couldn't sign this device out. Try again."
private const val ADD_AN_ACCOUNT = "Add an account"
private const val NOT_SIGNED_IN = """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}"""
private const val UNAVAILABLE = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""
private const val FAILED = """{"action":"retry","reason":"failed","service":"jellyscale"}"""
private const val DEVICE_NOT_FOUND = """{"action":"reload","reason":"device-not-found","service":"jellyscale"}"""

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsDevicesOutcomesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    @Before
    fun open() {
        compose.openAsTheAccount()
        compose.setTheEvening()
    }

    @After
    fun stop() {
        restoreTheClock()
        app.server.close()
    }

    private fun currentAndTwo() = listOf(
        deviceJson(DEVICE_CURRENT_ID, "SHIELD Android TV", current = true),
        deviceJson(DEVICE_CHROME_ID, "Chrome on macOS", app = "web"),
        deviceJson(DEVICE_LIVING_ROOM_ID, "Living room TV"),
    )

    private fun rowSpoken(name: String, dates: String) =
        "${isolated(name)}, $dates, Sign out"

    private fun openWith(rows: List<String>, count: String) {
        app.jellyscale.deviceListAnswer = { answer(200, deviceListJson(rows)) }
        compose.openSignedInDevices()
        compose.waitForSectionValue(count)
    }

    private fun confirmSignOut() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Sign out", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
    }

    @Test
    fun a204RemovesTheRowRefetchesAndMovesFocusToTheNextDevice() {
        val rows = AtomicReference(currentAndTwo())
        app.jellyscale.deviceListAnswer = { answer(200, deviceListJson(rows.get())) }
        app.jellyscale.deviceSignOutAnswer = { asked ->
            rows.updateAndGet { list -> list.filterNot { asked.path.endsWith(DEVICE_CHROME_ID) && it.contains(DEVICE_CHROME_ID) } }
            empty(204)
        }
        compose.openSignedInDevices()
        compose.waitForSectionValue("3 devices")
        val chrome = rowSpoken("Chrome on macOS", "Signed in November 21 · Last used November 30")
        val living = rowSpoken("Living room TV", "Signed in November 21 · Last used November 30")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(chrome, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == living }
        compose.onNode(hasContentDescription(living)).assertExists()
        compose.onNode(hasContentDescription(chrome)).assertDoesNotExist()
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceLists.size >= 2 }
        assertEquals(1, app.jellyscale.deviceSignOuts.size)
        assertEquals("/api/v1/devices/$DEVICE_CHROME_ID", app.jellyscale.deviceSignOuts.single().path)
        assertEquals("Bearer credential-1", app.jellyscale.deviceSignOuts.single().authorization)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("Signed-in devices, 2 devices")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun deviceNotFoundRefetchesWithoutAnErrorClaim() {
        val rows = AtomicReference(
            currentAndTwo() + deviceJson(DEVICE_BEDROOM_ID, "Bedroom TV"),
        )
        app.jellyscale.deviceListAnswer = { answer(200, deviceListJson(rows.get())) }
        app.jellyscale.deviceSignOutAnswer = { asked ->
            rows.updateAndGet { list -> list.filterNot { asked.path.endsWith(DEVICE_CHROME_ID) && it.contains(DEVICE_CHROME_ID) } }
            answer(404, DEVICE_NOT_FOUND)
        }
        compose.openSignedInDevices()
        compose.waitForSectionValue("4 devices")
        val chrome = rowSpoken("Chrome on macOS", "Signed in November 21 · Last used November 30")
        val living = rowSpoken("Living room TV", "Signed in November 21 · Last used November 30")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(chrome, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == living }
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceLists.size >= 2 }
        compose.waitUntil(TIMEOUT) { compose.onAllNodes(hasContentDescription(chrome)).fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("Signed-in devices, 3 devices")).fetchSemanticsNodes().isNotEmpty()
        }
        // The refetch landing must not skip past the next row to the one after it.
        assertEquals(living, compose.focusedName())
        compose.waitUntil(TIMEOUT) { !compose.hasWords(SIGN_OUT_FAILED) }
        compose.onNode(hasText(LOAD_FAILED)).assertDoesNotExist()
    }

    @Test
    fun aRefetchThatRemovesTheConfirmedDeviceLeavesTheKeysWorking() {
        val rows = AtomicReference(
            currentAndTwo() +
                deviceJson(DEVICE_BEDROOM_ID, "Bedroom TV") +
                deviceJson(DEVICE_KITCHEN_ID, "Kitchen TV"),
        )
        val lists = AtomicInteger()
        val refetchAsked = CountDownLatch(1)
        val releaseRefetch = CountDownLatch(1)
        app.jellyscale.deviceListAnswer = {
            if (lists.incrementAndGet() == 1) {
                answer(200, deviceListJson(rows.get()))
            } else {
                refetchAsked.countDown()
                releaseRefetch.await(TIMEOUT, TimeUnit.MILLISECONDS)
                answer(200, deviceListJson(rows.get()))
            }
        }
        app.jellyscale.deviceSignOutAnswer = { asked ->
            rows.updateAndGet { list -> list.filterNot { asked.path.endsWith(DEVICE_CHROME_ID) && it.contains(DEVICE_CHROME_ID) } }
            empty(204)
        }
        compose.openSignedInDevices()
        compose.waitForSectionValue("5 devices")
        val chrome = rowSpoken("Chrome on macOS", "Signed in November 21 · Last used November 30")
        val living = rowSpoken("Living room TV", "Signed in November 21 · Last used November 30")
        val bedroom = rowSpoken("Bedroom TV", "Signed in November 21 · Last used November 30")
        val kitchen = rowSpoken("Kitchen TV", "Signed in November 21 · Last used November 30")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(chrome, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        // Chrome is removed and the refetch is held; open the question on the next device meanwhile.
        compose.waitUntil(TIMEOUT) { refetchAsked.count == 0L }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == living }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }

        // The held refetch answers without Living room TV, as if it was signed out elsewhere.
        rows.updateAndGet { list -> list.filterNot { it.contains(DEVICE_LIVING_ROOM_ID) } }
        releaseRefetch.countDown()
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("Signed-in devices, 3 devices")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasContentDescription(bedroom)).assertExists()
        compose.onNode(hasContentDescription(living)).assertDoesNotExist()

        // The question is gone and the remote moves through the rows again.
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(kitchen, compose.focusedName())
    }

    @Test
    fun notSignedInOnTheListEndsTheSignIn() {
        app.jellyscale.deviceListAnswer = { answer(401, NOT_SIGNED_IN) }
        compose.openSignedInDevices()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertTrue(app.signIns.signedIn.value.isEmpty())
        compose.onNode(hasText(LOAD_FAILED)).assertDoesNotExist()
    }

    @Test
    fun notSignedInOnSignOutEndsTheSignIn() {
        app.jellyscale.deviceListAnswer = { answer(200, deviceListJson(currentAndTwo())) }
        app.jellyscale.deviceSignOutAnswer = { answer(401, NOT_SIGNED_IN) }
        compose.openSignedInDevices()
        compose.waitForSectionValue("3 devices")
        confirmSignOut()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertTrue(app.signIns.signedIn.value.isEmpty())
    }

    @Test
    fun failedSignOutsKeepTheRowShowTheLineAndRetryWithoutOptimisticRemoval() {
        val deletes = AtomicInteger()
        val rows = AtomicReference(currentAndTwo())
        app.jellyscale.deviceListAnswer = { answer(200, deviceListJson(rows.get())) }
        app.jellyscale.deviceSignOutAnswer = { asked ->
            when (deletes.incrementAndGet()) {
                1 -> answer(503, UNAVAILABLE)
                2 -> answer(500, FAILED)
                else -> {
                    rows.updateAndGet { list -> list.filterNot { it.contains(DEVICE_CHROME_ID) } }
                    empty(204)
                }
            }
        }
        compose.openSignedInDevices()
        compose.waitForSectionValue("3 devices")
        val chrome = rowSpoken("Chrome on macOS", "Signed in November 21 · Last used November 30")
        val failedRow = "${isolated("Chrome on macOS")}, $SIGN_OUT_FAILED, Sign out"
        val listsBefore = app.jellyscale.deviceLists.size

        confirmSignOut()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == failedRow }
        compose.onNode(hasText(SIGN_OUT_FAILED)).assertIsDisplayed()
        compose.onNode(hasContentDescription(failedRow)).assertExists()
        assertEquals(listsBefore, app.jellyscale.deviceLists.size)
        compose.saveDeviceShot("tv-Settings-Devices-SignOutFailed.png")

        // Select opens the question again, Cancel focused; the second attempt fails too, keeping the row.
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == failedRow }
        assertEquals(listsBefore, app.jellyscale.deviceLists.size)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Cancel" }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() != failedRow && !compose.hasWords(SIGN_OUT_FAILED) }
        compose.onNode(hasContentDescription(failedRow)).assertDoesNotExist()
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceLists.size >= listsBefore + 1 }
    }

    @Test
    fun oneSignOutRequestAtATimePerRow() {
        val asked = CountDownLatch(1)
        val release = CountDownLatch(1)
        app.jellyscale.deviceListAnswer = { answer(200, deviceListJson(currentAndTwo())) }
        app.jellyscale.deviceSignOutAnswer = {
            asked.countDown()
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            empty(204)
        }
        compose.openSignedInDevices()
        compose.waitForSectionValue("3 devices")
        confirmSignOut()
        assertTrue(asked.await(TIMEOUT, TimeUnit.MILLISECONDS))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        assertEquals(1, app.jellyscale.deviceSignOuts.size)
        release.countDown()
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceSignOuts.size == 1 }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == null || compose.focusedName().startsWith(isolated("Living room TV")) }
    }

    @Test
    fun malformedWrongShapeAndForeignListsShowTheLoadErrorAndRetryKeepsOnlyUuidRows() {
        val validA = deviceJson(DEVICE_CHROME_ID, "SHIELD Android TV", app = "web")
        val validB = deviceJson(DEVICE_CURRENT_ID, "Chrome on macOS", current = true)
        val badId = deviceJson("not-a-uuid", "Bad id device", current = true)
        val missingId = """{"app":"web","name":"Missing id","current":false,""" +
            """"signedInAt":"2026-11-21T12:00:00Z","lastUsedAt":"2026-11-30T12:00:00Z"}"""
        val duplicate = deviceJson(DEVICE_CHROME_ID.uppercase(), "Duplicate by case")
        val modes = ArrayDeque(listOf("malformed", "wrong", "foreign", "valid"))
        app.jellyscale.deviceListAnswer = {
            when (modes.removeFirstOrNull()) {
                "malformed" -> answer(200, "{not json")
                "wrong" -> answer(200, """{"devices":"no"}""")
                "foreign" -> MockResponse.Builder().code(403).addHeader("Content-Type", "text/html").body("<html>login</html>").build()
                else -> answer(200, deviceListJson(listOf(badId, missingId, validA, duplicate, validB)))
            }
        }
        compose.openSignedInDevices()

        compose.waitForFocus("Try again")
        compose.onNode(hasText(LOAD_FAILED)).assertIsDisplayed()
        compose.onNode(hasContentDescription("Signed-in devices, Couldn’t load")).assertIsDisplayed()
        compose.onAllNodes(hasContentDescription("Sign out", substring = true)).assertCountEquals(0)
        compose.saveDeviceShot("tv-Settings-Devices-LoadError.png")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceLists.size >= 2 }
        Thread.sleep(150)
        compose.waitForIdle()
        compose.waitForFocus("Try again")
        compose.onNode(hasText(LOAD_FAILED)).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceLists.size >= 3 }
        Thread.sleep(150)
        compose.waitForIdle()
        compose.waitForFocus("Try again")
        compose.onNode(hasText(LOAD_FAILED)).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceLists.size >= 4 }
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("Signed-in devices, 2 devices")).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onAllNodes(hasContentDescription("Unknown", substring = true)).assertCountEquals(0)
        assertFalse(compose.hasWords("Bad id device"))
        assertFalse(compose.hasWords("Missing id"))
        assertFalse(compose.hasWords("Duplicate by case"))
        val sh = rowSpoken("SHIELD Android TV", "Signed in November 21 · Last used November 30")
        compose.onNode(hasContentDescription(sh)).assertExists()
        compose.onNode(hasContentDescription("Sign out ${isolated("SHIELD Android TV")}", substring = true)).assertDoesNotExist()
    }
}
