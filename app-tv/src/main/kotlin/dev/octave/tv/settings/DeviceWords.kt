package dev.octave.tv.settings

import dev.octave.contract.SignedInDevice
import dev.octave.session.epochMillisOf
import dev.octave.tv.accounts.signedInOn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The current device comes first, as the design says; the rest keep the server's order.
internal fun orderedDevices(devices: List<SignedInDevice>): List<SignedInDevice> =
    devices.filter { it.current } + devices.filter { !it.current }

// A device name or app is untrusted text: controls and direction marks are dropped, whitespace is made plain,
// and the result is isolated so its direction never reorders the words around it.
internal fun untrustedDeviceText(raw: String?): String? {
    val spaced = raw.orEmpty().map { character -> if (character.isWhitespace()) ' ' else character }.joinToString("")
    val plain = spaced
        .filterNot { character -> Character.isISOControl(character) || Character.getType(character) == Character.FORMAT.toInt() }
        .replace(Regex(" {2,}"), " ")
        .trim()
    if (plain.isEmpty()) return null
    return "\u2068$plain\u2069"
}

// The device's name, or its app when it has no readable name; null when neither has words.
internal fun deviceName(device: SignedInDevice): String? =
    untrustedDeviceText(device.name) ?: untrustedDeviceText(device.app)

// A valid RFC 3339 instant as the viewer's day and month, or null for anything else.
internal fun deviceDayText(value: String, locale: Locale = Locale.getDefault()): String? =
    epochMillisOf(value)?.let { signedInOn(it, locale) }

internal sealed interface LastUsed {
    data object Now : LastUsed

    data object Today : LastUsed

    data class Day(val text: String) : LastUsed

    data object Unknown : LastUsed
}

// A row's last use: now for this device, today for another used on today's local day, otherwise its day, or Unknown
// for a date that is not valid RFC 3339.
internal fun lastUsedOf(
    device: SignedInDevice,
    nowMillis: Long,
    locale: Locale = Locale.getDefault(),
): LastUsed {
    if (device.current) return LastUsed.Now
    val instant = epochMillisOf(device.lastUsedAt) ?: return LastUsed.Unknown
    if (localDay(instant) == localDay(nowMillis)) return LastUsed.Today
    return LastUsed.Day(signedInOn(instant, locale))
}

private fun localDay(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(millis))
