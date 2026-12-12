package dev.octave.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import java.io.IOException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// What a media link's loads may read, also once another link has replaced it while they still run.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaReadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val client = OkHttpClient()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    // A playlist's load still running after a new link, and then a file, were loaded: it reads only its own
    // link's folder, never the new link's or anywhere else on the server.
    @Test
    fun aLoadRunningAfterAReplacementKeepsToItsOwnLinksFolder() {
        repeat(3) { server.enqueue(MockResponse.Builder().body("x").build()) }
        val old = checkNotNull(mediaDataSources(client, link("/first/main.m3u8"))).createDataSource()
        checkNotNull(mediaDataSources(client, link("/second/main.m3u8")))
        checkNotNull(mediaDataSources(client, Uri.fromFile(folder.newFile("film.wav"))))

        assertThrows(IOException::class.java) { old.open(DataSpec(link("/second/stream/seg000.m4s"))) }
        assertThrows(IOException::class.java) { old.open(DataSpec(Uri.parse(server.url("/outside/seg000.m4s").toString()))) }
        assertEquals(0, server.requestCount)

        old.open(DataSpec(link("/first/stream/seg000.m4s")))
        old.close()
        assertEquals(1, server.requestCount)
    }

    // A link at the server's root would cover the whole server, so it has no way to be read.
    @Test
    fun aLinkAtTheServersRootCannotBeRead() {
        assertNull(mediaDataSources(client, Uri.parse(server.url("/main.m3u8").toString())))
    }

    private fun link(path: String) = Uri.parse(server.url("/media/api/stream/v1/playbacks/canary$path").toString())
}
