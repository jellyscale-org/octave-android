package dev.octave.session

import java.util.GregorianCalendar
import java.util.TimeZone

// RFC 3339, as the contract's date-time fields are written. java.time needs API 26.
private val DATE_TIME = Regex("""^(\d{4})-(\d{2})-(\d{2})[Tt](\d{2}):(\d{2}):(\d{2})(\.\d+)?([Zz]|[+-]\d{2}:\d{2})$""")

private const val MINUTE_MILLIS = 60_000L

/** Milliseconds since the epoch, or null when [dateTime] is not a date and time with its offset. */
fun epochMillisOf(dateTime: String): Long? {
    val parts = DATE_TIME.matchEntire(dateTime)?.groupValues ?: return null
    val fields = parts.subList(1, 7).map(String::toInt)
    val calendar = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
        clear()
        isLenient = false
        // The calendar counts months from 0.
        set(fields[0], fields[1] - 1, fields[2], fields[3], fields[4], fields[5])
    }
    // A strict calendar refuses a field out of range when asked for the time.
    val utc = runCatching { calendar.timeInMillis }.getOrNull() ?: return null
    val offset = offsetMillis(parts[8]) ?: return null
    return utc - offset
}

private fun offsetMillis(offset: String): Long? {
    if (offset.equals("Z", ignoreCase = true)) return 0
    val sign = if (offset.startsWith("-")) -1 else 1
    val hours = offset.substring(1, 3).toLong()
    val minutes = offset.substring(4, 6).toLong()
    if (hours > 23 || minutes > 59) return null
    return sign * (hours * 60 + minutes) * MINUTE_MILLIS
}
