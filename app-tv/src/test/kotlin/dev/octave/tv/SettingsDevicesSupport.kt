package dev.octave.tv

import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import java.io.File
import java.io.FileOutputStream
import org.json.JSONObject

internal const val DEVICE_CURRENT_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
internal const val DEVICE_CHROME_ID = "9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12"
internal const val DEVICE_LIVING_ROOM_ID = "3b0f6a7e-2d44-4a55-8c0a-1a5f0e9b7c21"
internal const val DEVICE_SECOND_ACCOUNT_ID = "c4e6a8b0-2d4f-4a6c-8e0a-2c4e6a8b0d1f"
internal const val DEVICE_BEDROOM_ID = "7e57d0a2-1b2c-4a22-8b33-444444444444"
internal const val DEVICE_KITCHEN_ID = "8f68e1b3-2c3d-4b33-9c44-555555555555"

internal fun isolated(name: String): String = "\u2068$name\u2069"

internal fun deviceJson(
    id: String,
    name: String?,
    app: String = "android-tv",
    current: Boolean = false,
    signedInAt: String = "2026-11-21T12:00:00Z",
    lastUsedAt: String = "2026-11-30T12:00:00Z",
): String = JSONObject()
    .put("id", id)
    .put("name", name ?: JSONObject.NULL)
    .put("app", app)
    .put("current", current)
    .put("signedInAt", signedInAt)
    .put("lastUsedAt", lastUsedAt)
    .toString()

internal fun deviceListJson(rows: List<String>): String =
    """{"devices":[${rows.joinToString(",")}]}"""

internal fun AndroidComposeTestRule<*, MainActivity>.openSettingsFromHome() {
    press(KEYCODE_DPAD_LEFT)
    repeat(3) { press(KEYCODE_DPAD_DOWN) }
    press(KEYCODE_DPAD_CENTER)
    press(KEYCODE_DPAD_CENTER)
}

internal fun AndroidComposeTestRule<*, MainActivity>.openSignedInDevices() {
    openSettingsFromHome()
    press(KEYCODE_DPAD_DOWN)
    press(KEYCODE_DPAD_DOWN)
}

internal fun AndroidComposeTestRule<*, MainActivity>.waitForSectionValue(value: String, timeout: Long = TIMEOUT) {
    waitUntil(timeout) { focusedNameOrNull() == "Signed-in devices, $value" }
}

internal fun AndroidComposeTestRule<*, MainActivity>.saveDeviceShot(name: String) {
    waitForIdle()
    val screen = screen()
    val folder = File("build/outputs/devices").apply { mkdirs() }
    FileOutputStream(File(folder, name)).use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
