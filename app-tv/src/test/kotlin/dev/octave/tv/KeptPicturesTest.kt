package dev.octave.tv

import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.library.KeptPictures
import dev.octave.tv.library.ServerPictures
import dev.octave.tv.library.keepingPictures
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.Pictures
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.ForwardingSource
import okio.Path
import okio.Path.Companion.toOkioPath
import okio.Source
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

private const val POSTER = "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M"
private const val OTHER_POSTER = "/api/stream/v1/pictures/0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11/Vn3Kp8sQ1xD7cF0bH4mJ2wL9tR6yA5eG1uZ3iO8kN0E"
private const val TOO_LARGE_BYTES = 4 * 1024 * 1024 + 1
private const val CHUNK_BYTES = 64 * 1024
private const val ARRIVES_AFTER_MS = 500L
private const val SETTLES_WITHIN_MS = 5_000L

// Well under the 5 seconds an ended sign-in's calls are waited for.
private const val FORGOTTEN_WITHIN_MS = 2_000L

// What the server says of every picture: its address changes when the picture does.
private const val FOR_A_YEAR = "public, max-age=31536000, immutable"

// The pictures kept on disk between starts, over the server the TV is signed in to.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class KeptPicturesTest {
    @get:Rule val temporary = TemporaryFolder()

    private val server = MockWebServer()
    private val jellyscale = PosterServer()
    private val signIns = SignIns()
    private val folder by lazy { temporary.root.resolve("pictures") }

    @Before
    fun startServer() {
        jellyscale.answer = { keepable() }
        server.dispatcher = jellyscale
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After
    fun stopServer() {
        jellyscale.release.countDown()
        server.close()
    }

    @Test
    fun aPictureKeptShowsAtTheNextStartWithoutBeingAskedForAgain() {
        signInTo(signIns, server)

        val first = started().bytesOf(POSTER)
        val next = started().bytesOf(POSTER)

        assertArrayEquals(first, next)
        assertEquals(1, asked())
    }

    @Test
    fun nothingKeptCarriesACredentialAndNoPictureIsAskedWithOne() {
        signInTo(signIns, server)
        // A proxy in front of the server might set a cookie on any answer.
        jellyscale.answer = { keepable().newBuilder().addHeader("Set-Cookie", "session=proxy-secret").build() }

        started().bytesOf(POSTER)

        assertTrue(keptPictureFiles().isNotEmpty())
        val written = keptFiles().joinToString("\n") { it.readText(Charsets.ISO_8859_1) }
        assertTrue("credential-1" !in written && "proxy-secret" !in written)
        assertTrue(jellyscale.posters.all { it.authorization == null })
    }

    // Home, and the next load ahead for the account, ask for a picture that is still being loaded ahead.
    @Test
    fun aPictureStillComingForAnAccountIsNotDownloadedTwice() {
        val account = signInTo(signIns, server)
        jellyscale.answer = { keepable().newBuilder().bodyDelay(ARRIVES_AFTER_MS, TimeUnit.MILLISECONDS).build() }
        val kept = KeptPictures(signIns, folder, CoroutineScope(Dispatchers.Unconfined))
        val ahead = ServerPictures(signIns, kept, account)
        val drawn = ServerPictures(signIns, kept)

        val fetched = runBlocking {
            val first = async(Dispatchers.IO) { ahead.fetch(POSTER) }
            while (asked() == 0) delay(5)
            val later = listOf(drawn, ahead).map { async(Dispatchers.IO) { it.fetch(POSTER) } }
            (later + first).map { (it.await() as Fetched.Bytes).bytes }
        }

        fetched.forEach { assertArrayEquals(fetched.first(), it) }
        assertEquals(1, asked())
    }

    // Two accounts on one server share their pictures' addresses: each still keeps its own.
    @Test
    fun oneAccountsPictureIsNeverShownUnderAnother() {
        val first = signInTo(signIns, server)
        val pictures = started()
        pictures.bytesOf(POSTER)
        signInTo(signIns, server)

        pictures.bytesOf(POSTER)
        assertEquals(2, asked())

        signIns.choose(first)
        pictures.bytesOf(POSTER)
        assertEquals(2, asked())
    }

    @Test
    fun signingOutDeletesThatAccountsPicturesOnly() {
        val staying = signInTo(signIns, server)
        val pictures = started()
        pictures.bytesOf(POSTER)
        val kept = keptFiles().size
        assertTrue(keptPictureFiles().isNotEmpty())
        val leaving = signInTo(signIns, server)
        pictures.bytesOf(POSTER)
        assertTrue(keptFiles().size > kept)

        runBlocking { leaving.signOutOnceTheServerSaysSo() }

        assertEquals(kept, keptFiles().size)
        runBlocking { staying.signOutOnceTheServerSaysSo() }
        assertEquals(emptyList<File>(), keptFiles())
    }

    // Two accounts on one server share their pictures' addresses: what was drawn for one that has gone is not left in
    // memory for the next, which downloads its own and so keeps it.
    @Test
    fun aGoneAccountsPicturesAreForgottenFromMemoryToo() {
        val leaving = signInTo(signIns, server)
        val pictures = started()
        val drawn = DrawnPicture(POSTER, 200, 300)
        val address = pictures.server
        runBlocking {
            Pictures.load(pictures, drawn)
            KeptColours.load(address, POSTER, pictures)
            leaving.signOutOnceTheServerSaysSo()
        }

        assertNull(Pictures.cached(address, drawn))
        assertNull(KeptColours.kept(address, POSTER))

        signInTo(signIns, server)
        runBlocking { Pictures.load(pictures, drawn) }

        assertEquals(2, asked())
        assertTrue(keptPictureFiles().isNotEmpty())
    }

    @Test
    fun aGoneAccountsPicturesAreForgottenWithoutWaitingForACallToStop() {
        val leaving = signInTo(signIns, server)
        val pictures = started()
        val drawn = DrawnPicture(POSTER, 200, 300)
        val address = pictures.server
        val stalled = CountDownLatch(1)
        val release = CountDownLatch(1)

        runBlocking {
            Pictures.load(pictures, drawn)
            KeptColours.load(address, POSTER, pictures)
            // Goes on, once answered, on the call's own thread, and holds it.
            val call = async(Dispatchers.Unconfined) {
                pictures.fetch(OTHER_POSTER)
                stalled.countDown()
                release.await()
            }
            assertTrue(stalled.await(SETTLES_WITHIN_MS, TimeUnit.MILLISECONDS))
            val signingOut = async(Dispatchers.IO) { leaving.signOutOnceTheServerSaysSo() }

            val until = System.currentTimeMillis() + FORGOTTEN_WITHIN_MS
            while (Pictures.cached(address, drawn) != null && System.currentTimeMillis() < until) delay(10)
            val picture = Pictures.cached(address, drawn)
            val colour = KeptColours.kept(address, POSTER)
            release.countDown()
            signingOut.await()
            call.await()

            assertNull(picture)
            assertNull(colour)
        }
    }

    @Test
    fun aSignInTheServerEndsTakesItsPicturesWithIt() {
        val ended = signInTo(signIns, server)
        started().bytesOf(POSTER)
        assertTrue(keptPictureFiles().isNotEmpty())

        ended.signOut()

        assertEquals(emptyList<File>(), keptFiles())
    }

    // Ended while the app wasn't running, or its deletion cut short: nothing of it outlasts the next start.
    @Test
    fun picturesOfAnAccountNoLongerHeldGoAtTheNextStart() {
        signInTo(signIns, server)
        started().bytesOf(POSTER)
        folder.resolve("left-behind").apply { mkdirs() }.resolve("half.1").writeText("half")

        KeptPictures(SignIns(), folder, CoroutineScope(Dispatchers.Unconfined))

        assertEquals(emptyList<File>(), keptFiles())
    }

    @Test
    fun aPictureStillComingAtSignOutIsNotPutBack() {
        val leaving = signInTo(signIns, server)
        jellyscale.answer = { keepable().newBuilder().bodyDelay(ARRIVES_AFTER_MS, TimeUnit.MILLISECONDS).build() }
        val pictures = started()

        runBlocking {
            val coming = async(Dispatchers.IO) { pictures.fetch(POSTER) }
            while (asked() == 0) delay(10)
            leaving.signOutOnceTheServerSaysSo()
            assertEquals(Fetched.Missing, coming.await())
            delay(ARRIVES_AFTER_MS * 2)
        }

        assertEquals(emptyList<File>(), keptFiles())
    }

    @Test
    fun aRefusalIsNeverKept() {
        signInTo(signIns, server)
        jellyscale.answer = {
            MockResponse.Builder().code(404).addHeader("Cache-Control", "max-age=600")
                .body("""{"action":"reload","reason":"picture-not-found","service":"jellyscale"}""").build()
        }
        val pictures = started()

        repeat(2) { assertEquals(Fetched.Missing, pictures.fetched(POSTER)) }

        assertEquals(2, asked())
        assertEquals(emptyList<File>(), keptPictureFiles())
    }

    @Test
    fun aCutOffDownloadIsNeverKept() {
        signInTo(signIns, server)
        jellyscale.answer = { keepable().newBuilder().onResponseBody(SocketEffect.ShutdownConnection).build() }
        val pictures = started()
        assertEquals(Fetched.Missing, pictures.fetched(POSTER))
        assertEquals(emptyList<File>(), keptPictureFiles())

        jellyscale.answer = { keepable() }

        assertTrue(pictures.fetched(POSTER) is Fetched.Bytes)
    }

    @Test
    fun aPictureTooLargeToDrawIsNeverKept() {
        signInTo(signIns, server)
        val large = MockResponse.Builder().code(200).addHeader("Cache-Control", FOR_A_YEAR)
        val pictures = started()

        jellyscale.answer = { large.body(Buffer().write(ByteArray(TOO_LARGE_BYTES))).build() }
        assertEquals(Fetched.Missing, pictures.fetched(POSTER))
        jellyscale.answer = { large.chunkedBody(Buffer().write(ByteArray(TOO_LARGE_BYTES)), CHUNK_BYTES).build() }
        assertEquals(Fetched.Missing, pictures.fetched(OTHER_POSTER))

        assertEquals(emptyList<File>(), keptPictureFiles())
    }

    // The TV unplugged mid-write can leave a picture short, or as long as it was and empty of it.
    @Test
    fun aDamagedPictureIsDownloadedAgain() {
        val damages = listOf<(ByteArray) -> ByteArray>(
            { it.copyOf(it.size / 2) },
            { ByteArray(it.size) },
            { ByteArray(0) },
        )
        signInTo(signIns, server)
        val whole = started().bytesOf(POSTER)

        damages.forEach { damage ->
            val body = keptPictureFiles().single { it.name.endsWith(".1") }
            body.writeBytes(damage(body.readBytes()))
            val before = asked()

            assertArrayEquals(whole, started().bytesOf(POSTER))
            assertArrayEquals(whole, started().bytesOf(POSTER))

            assertEquals(before + 1, asked())
        }
    }

    // A failing disk can open a kept picture and then not read it.
    @Test
    fun aPictureThatCannotBeReadIsDownloadedAgain() {
        var failing = false
        val disk = object : ForwardingFileSystem(FileSystem.SYSTEM) {
            override fun source(file: Path): Source {
                val source = super.source(file)
                if (!failing || !file.name.endsWith(".1")) return source
                return object : ForwardingSource(source) {
                    override fun read(sink: Buffer, byteCount: Long): Long = throw IOException("The disk fails")
                }
            }
        }
        val cache = Cache(disk, folder.toOkioPath(), 1024L * 1024)
        val client = OkHttpClient.Builder().keepingPictures(cache).build()
        val request = Request.Builder().url(server.url(POSTER)).build()
        val downloaded = client.newCall(request).execute().use { it.body.bytes() }
        failing = true

        assertArrayEquals(downloaded, client.newCall(request).execute().use { it.body.bytes() })
        assertEquals(2, asked())
    }

    @Test
    fun aDamagedRecordOfAPictureIsDownloadedAgain() {
        signInTo(signIns, server)
        started().bytesOf(POSTER)
        val record = keptPictureFiles().single { it.name.endsWith(".0") }
        record.writeText(record.readText().replace(Regex("OkHttp-Sent-Millis: \\d+"), "OkHttp-Sent-Millis: soon"))

        assertTrue(started().fetched(POSTER) is Fetched.Bytes)
    }

    @Test
    fun aDamagedAddressIsNeverWrittenToTheLog() {
        signInTo(signIns, server)
        started().bytesOf(POSTER)
        val record = keptPictureFiles().single { it.name.endsWith(".0") }
        record.writeText("damaged-" + record.readText())
        ShadowLog.clear()

        assertTrue(started().fetched(POSTER) is Fetched.Bytes)

        val logged = ShadowLog.getLogs().joinToString("\n") { "${it.msg} ${it.throwable?.message}" }
        assertTrue(logged, "127.0.0.1" !in logged)
    }

    @Test
    fun aFolderThatCannotBeWrittenStillDownloads() {
        signInTo(signIns, server)
        folder.writeText("a file where the folder should be")
        val pictures = started()

        repeat(2) { assertTrue(pictures.fetched(POSTER) is Fetched.Bytes) }

        assertEquals(2, asked())
    }

    @Test
    fun whatIsKeptStaysWithinItsLimit() {
        signInTo(signIns, server)
        val size = started().bytesOf(POSTER).size.toLong()
        val limit = size * 3
        val pictures = started(limit)

        repeat(6) { pictures.bytesOf(POSTER.dropLast(1) + it) }

        val kept = { keptPictureFiles().sumOf(File::length) }
        val until = System.currentTimeMillis() + SETTLES_WITHIN_MS
        while (kept() > limit && System.currentTimeMillis() < until) Thread.sleep(20)
        assertTrue("${kept()} kept of $limit", kept() in 1..limit)
    }

    // The app started again: the same sign-ins and the same folder.
    private fun started(limit: Long = 50L * 1024 * 1024): ServerPictures =
        ServerPictures(signIns, KeptPictures(signIns, folder, CoroutineScope(Dispatchers.Unconfined), limit))

    private fun ServerPictures.fetched(name: String): Fetched = runBlocking { fetch(name) }

    private fun ServerPictures.bytesOf(name: String): ByteArray = (fetched(name) as Fetched.Bytes).bytes

    private fun asked(): Int = jellyscale.posters.size

    private fun keptFiles(): List<File> = folder.walk().filter(File::isFile).toList()

    // What is kept of the pictures themselves, without the cache's own journal.
    private fun keptPictureFiles(): List<File> = keptFiles().filterNot { it.name.startsWith("journal") }

    private fun keepable(): MockResponse = picture().newBuilder().addHeader("Cache-Control", FOR_A_YEAR).build()
}
