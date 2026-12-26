package dev.octave.tv

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.MockResponse
import okio.Buffer

// A picture subtitle's list and packs as the jellyscale for playback serves them, from the published fixtures. `film`:
// the fixture that every picture track is. `list` and `pack` answer in its place where a test sets them, by the
// request and, for a pack, its part of the film; a null answer leaves it to the fixture.
internal class ServedBitmaps {
    @Volatile var film = "hd"
    @Volatile var list: ((Sent) -> MockResponse?)? = null
    @Volatile var pack: ((Sent, Int) -> MockResponse?)? = null

    val asked = CopyOnWriteArrayList<Sent>()

    fun serves(path: String) = "/bitmap/" in path && path.startsWith("/api/stream/")

    fun answerTo(sent: Sent): MockResponse {
        asked.add(sent)
        val window = sent.path.substringAfterLast('/').removeSuffix(".pack").toIntOrNull()
        if (window == null) return list?.invoke(sent) ?: published("manifest.json")
        return pack?.invoke(sent, window) ?: published("windows/$window.pack")
    }

    fun published(file: String): MockResponse {
        val bytes = File("../spec/contract/fixtures/subtitles/bitmap/$film/$file").readBytes()
        return MockResponse.Builder().code(200).body(Buffer().write(bytes)).build()
    }

    // The server is still reading this out of the film.
    fun reading(): MockResponse = refused(503, "unavailable", "retry").newBuilder().addHeader("Retry-After", "1").build()

    fun refused(status: Int, reason: String, action: String): MockResponse =
        answer(status, """{"action":"$action","reason":"$reason","service":"jellyscale"}""")
}
