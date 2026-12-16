package dev.octave.tv

import dev.octave.contract.SignedInDevice
import dev.octave.tv.settings.LastUsed
import dev.octave.tv.settings.deviceDayText
import dev.octave.tv.settings.deviceName
import dev.octave.tv.settings.lastUsedOf
import dev.octave.tv.settings.orderedDevices
import dev.octave.tv.settings.untrustedDeviceText
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceWordsTest {
    private val zoneBefore = TimeZone.getDefault()
    private val first = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
    private val second = "9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12"

    @Before
    fun useUtc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restoreZone() = TimeZone.setDefault(zoneBefore)

    private fun device(
        id: String = first,
        name: String? = "Chrome on macOS",
        app: String = "web",
        current: Boolean = false,
        signedInAt: String = "2026-12-09T12:00:00Z",
        lastUsedAt: String = "2026-12-16T12:00:00Z",
    ) = SignedInDevice(app, current, id, lastUsedAt, name, signedInAt)

    @Test
    fun untrustedNamesAreCleanedAndIsolatedAndFallBackToTheApp() {
        assertEquals("\u2068Chrome <img src=x>\u2069", untrustedDeviceText("  Chrome\u202E\u0007 <img src=x>  "))
        assertEquals("\u2068Firefox on Android\u2069", deviceName(device(name = null, app = "Firefox on Android")))
        assertEquals("\u2068Firefox on Android\u2069", deviceName(device(name = "\u0007", app = "Firefox on Android")))
        assertNull(untrustedDeviceText("\u202E\u0007 "))
        assertNull(deviceName(device(name = " ", app = "\u202E")))
    }

    @Test
    fun onlyValidRfc3339DatesAreFormattedLocally() {
        assertEquals("December 9", deviceDayText("2026-12-09T12:00:00Z", Locale.US))
        assertEquals("December 9", deviceDayText("2026-12-09T12:00:00.5+00:00", Locale.US))
        assertNull(deviceDayText("2026-02-30T12:00:00Z", Locale.US))
        assertNull(deviceDayText("2026-12-09", Locale.US))
        assertNull(deviceDayText("not a date", Locale.US))
    }

    @Test
    fun lastUsedSaysNowForThisDeviceTodayForAnotherUsedTodayAndItsDayOtherwise() {
        val now = instant("2026-12-16T20:00:00Z")
        assertEquals(LastUsed.Now, lastUsedOf(device(current = true, lastUsedAt = "bad"), now, Locale.US))
        assertEquals(LastUsed.Today, lastUsedOf(device(lastUsedAt = "2026-12-16T01:00:00Z"), now, Locale.US))
        assertEquals(LastUsed.Day("November 30"), lastUsedOf(device(lastUsedAt = "2026-11-30T12:00:00Z"), now, Locale.US))
        assertEquals(LastUsed.Unknown, lastUsedOf(device(lastUsedAt = "2026-02-30T12:00:00Z"), now, Locale.US))
    }

    @Test
    fun theCurrentDeviceComesFirstAndTheRestKeepTheServersOrder() {
        val shown = orderedDevices(listOf(device(id = second), device(id = first, current = true)))
        assertEquals(listOf(first, second), shown.map { it.id })
        assertTrue(shown.first().current)
    }

    private fun instant(value: String): Long =
        dev.octave.session.epochMillisOf(value) ?: error("not a test instant: $value")
}
