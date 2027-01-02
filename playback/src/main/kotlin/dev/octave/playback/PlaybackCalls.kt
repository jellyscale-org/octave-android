package dev.octave.playback

/** One answer from the server: its status and its body, or that there was none. */
sealed interface ServerAnswer {
    /**
     * Play's body holds the media link, so it is never printed. `endsSoon` is the value of the answer's single
     * `Jellyscale-Ends-Soon` header, if it sent exactly one, and `deliveryRevision` that of
     * `Jellyscale-Delivery-Revision`.
     */
    class Answer(
        val status: Int,
        val body: String,
        val endsSoon: String? = null,
        val deliveryRevision: String? = null,
    ) : ServerAnswer {
        override fun toString(): String = "Answer($status, [redacted])"
    }

    data object NoAnswer : ServerAnswer
}

/**
 * The one authenticated client: every request this library makes goes through it.
 *
 * The app shell wires it to the client Session gives, which holds the credential and the server's address.
 * This library sends no request of its own and knows no credential. The calls block, so they belong on a
 * background thread. Each path arrives already percent-encoded: use it as it is.
 */
interface PlaybackCalls {
    /** Sends [body], a JSON object, to the signed-in server. */
    fun post(path: String, body: String): ServerAnswer

    /**
     * Sends a playback's report, given up after [limitMs] at most, so a report the server hardly answers never holds
     * back the next one. The app may give it up sooner still.
     */
    fun report(path: String, body: String, limitMs: Long): ServerAnswer

    /** Puts [body], a JSON object, at [path] in place of what is there. */
    fun put(path: String, body: String): ServerAnswer

    fun delete(path: String): ServerAnswer

    fun get(path: String): ServerAnswer

    /** Reads [path], given up after [limitMs] at most. */
    fun get(path: String, limitMs: Long): ServerAnswer = get(path)
}

// The server's own paths, as the contract names them.
internal const val startPath = "/api/v1/playbacks"
internal const val identityPath = "/api"

internal fun reportPath(playbackId: String) = "$startPath/${pathSegment(playbackId)}/reports"

internal fun deliveryPath(playbackId: String) = "$startPath/${pathSegment(playbackId)}/delivery"

internal fun trackPicksPath(titleId: String) = "/api/v1/titles/${pathSegment(titleId)}/track-picks"

internal fun endPath(playbackId: String) = "$startPath/${pathSegment(playbackId)}"

// The server's id goes into the path as one segment: every other byte is escaped, so it cannot change the path.
private fun pathSegment(value: String): String = buildString {
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val code = byte.toInt() and 0xFF
        val character = code.toChar()
        if (character in 'A'..'Z' || character in 'a'..'z' || character in '0'..'9' || character == '-' || character == '_') {
            append(character)
        } else {
            append('%')
            append(hexDigits[code shr 4])
            append(hexDigits[code and 0x0F])
        }
    }
}

private const val hexDigits = "0123456789ABCDEF"
