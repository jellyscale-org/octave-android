package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DolbyVisionTransformation
import dev.octave.contract.VideoCapability
import dev.octave.playback.Clock
import dev.octave.player.PlayerFailure
import dev.octave.tv.player.FailedPaths
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject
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

private const val DV7_VERSION_ID = "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69"
private const val OTHER_VERSION_ID = "9b2e4f10-5c3e-4b9a-8f61-0e2d3c4b5a70"

private val HDR10_HEVC = VideoCapability(
    codec = "hevc",
    dolbyVisionProfiles = emptyList(),
    interlaced = false,
    maxFrameRate = 60.0,
    maxHeight = 2160,
    maxLevel = 153,
    maxWidth = 3840,
    profiles = listOf("main-10"),
    ranges = listOf("sdr", "hdr10"),
    dolbyVisionTransformations = listOf(
        DolbyVisionTransformation(from = "7.6", to = "hdr10", containers = listOf("mkv")),
    ),
)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class Profile7Hdr10FailureFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val failedBefore = ServerPlaying.failed

    @Volatile private var video: List<VideoCapability> = listOf(HDR10_HEVC)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(audio = emptyList(), delivery = listOf("file", "hls"), video = video) }
        ServerPlaying.failed = FailedPaths()
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.failed = failedBefore
        app.server.close()
    }

    @Test
    fun pictureDecoderFailureOnTransformRouteRecordsFailedTransformationAndNotCannotPlay() {
        var playCount = 0
        jellyscale.play = { asked ->
            playCount++
            if (playCount == 1) {
                answer(201, transformPlaybackJson(playCount, asked, DV7_VERSION_ID, transform = "7.6->hdr10"))
            } else {
                answer(201, strippedHlsPlaybackJson(playCount, asked, DV7_VERSION_ID))
            }
        }

        playTheFilm()
        assertTrue(failedTransformationsOf(0).isEmpty())
        assertTrue(cannotPlayOf(0).isEmpty())

        failAndTryAgain(PlayerFailure.PICTURE_DECODER_FAILED)

        assertTrue(cannotPlayOf(1).isEmpty())
        val deviceJson = jellyscale.plays[1].json.getJSONObject("device")
        assertMatchesPinnedContract(deviceJson)
        val entry = failedTransformationsOf(1).single()
        assertEquals(DV7_VERSION_ID, entry.getString("versionId"))
        assertEquals("7.6", entry.getString("from"))
        assertEquals("hdr10", entry.getString("to"))
        assertFalse(entry.has("reason"))
        assertFalse(entry.getString("versionId") == OTHER_VERSION_ID)

        // Converted route plays; a later restart still carries failedTransformations until the transform route plays.
        endPlaybackAndRestart(expectedPlays = 3)
        assertTrue(cannotPlayOf(2).isEmpty())
        assertEquals(1, failedTransformationsOf(2).size)
    }

    private fun assertMatchesPinnedContract(deviceJson: JSONObject) {
        val contract = JSONObject(File("../spec/contract/contract.json").readText())
        val schemas = contract.getJSONObject("components").getJSONObject("schemas")
        assertMatchesSchema(deviceJson, "DeviceStatement", schemas)
        val videoJson = deviceJson.getJSONArray("video").getJSONObject(0)
        assertMatchesSchema(videoJson, "VideoCapability", schemas)
        val transformJson = videoJson.getJSONArray("dolbyVisionTransformations").getJSONObject(0)
        assertMatchesSchema(transformJson, "DolbyVisionTransformation", schemas)
        assertEquals("7.6", transformJson.getString("from"))
        assertEquals("hdr10", transformJson.getString("to"))
        val containers = transformJson.getJSONArray("containers")
        assertEquals(listOf("mkv"), (0 until containers.length()).map { containers.getString(it) })
        assertFalse(transformJson.has("enhancementLayers"))
        val failedJson = deviceJson.getJSONArray("failedTransformations").getJSONObject(0)
        assertMatchesSchema(failedJson, "FailedTransformation", schemas)
    }

    private fun assertMatchesSchema(obj: JSONObject, schemaName: String, schemas: JSONObject) {
        val schema = schemas.getJSONObject(schemaName)
        val required = schema.optJSONArray("required") ?: JSONArray()
        val properties = schema.getJSONObject("properties")
        for (index in 0 until required.length()) {
            val key = required.getString(index)
            assertTrue("$schemaName missing required field '$key'", obj.has(key))
        }
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            assertTrue("$schemaName has undeclared field '$key'", properties.has(key))
            val value = obj.get(key)
            val propType = properties.getJSONObject(key).optString("type").ifEmpty { continue }
            when (propType) {
                "string" -> assertTrue("$schemaName.$key should be string", value is String)
                "array" -> assertTrue("$schemaName.$key should be array", value is JSONArray)
                "object" -> assertTrue("$schemaName.$key should be object", value is JSONObject)
                "boolean" -> assertTrue("$schemaName.$key should be boolean", value is Boolean)
                "integer", "number" -> assertTrue("$schemaName.$key should be number", value is Number)
            }
        }
    }

    @Test
    fun networkAndNonPictureFailuresRecordNothingOnTransformRoute() {
        var playCount = 0
        jellyscale.play = { asked ->
            playCount++
            answer(201, transformPlaybackJson(playCount, asked, DV7_VERSION_ID, transform = "7.6->hdr10"))
        }

        playTheFilm()
        failAndTryAgain(PlayerFailure.NETWORK)
        assertTrue(failedTransformationsOf(1).isEmpty())
        assertTrue(cannotPlayOf(1).isEmpty())

        failAndTryAgain(PlayerFailure.DECODER_FAILED)
        assertTrue(failedTransformationsOf(2).isEmpty())
        assertTrue(cannotPlayOf(2).isEmpty())
    }

    @Test
    fun laterSuccessOfSameTransformRouteClearsFailedTransformation() {
        var playCount = 0
        jellyscale.play = { asked ->
            playCount++
            answer(201, transformPlaybackJson(playCount, asked, DV7_VERSION_ID, transform = "7.6->hdr10"))
        }

        playTheFilm()
        failAndTryAgain(PlayerFailure.PICTURE_DECODER_FAILED)
        assertEquals(1, failedTransformationsOf(1).size)

        // Second Play succeeded on the same 7.6->hdr10 route, so the next Play clears it.
        endPlaybackAndRestart(expectedPlays = 3)
        assertTrue(failedTransformationsOf(2).isEmpty())
        assertTrue(cannotPlayOf(2).isEmpty())
    }

    private fun transformPlaybackJson(number: Int, asked: Sent, versionId: String, transform: String): String {
        val titleId = asked.json.getString("titleId")
        val link = jellyscale.linkPath(number, "file")
        val id = jellyscale.playbackId(number)
        return """{"audio":[],"chosen":null,"delivery":"file","endsAfterSilenceMs":120000,"fileStartMs":0,""" +
            """"how":{"as":"as-it-is","picture":{"codec":"hevc","deliveredProfile":"hdr10",""" +
            """"enhancementLayer":"fel","hdr":"dolby-vision","height":2160,""" +
            """"rangePreservation":"base-layer-preservation","sent":"as-it-is","shown":"hdr10",""" +
            """"sourceProfile":"7.6","transform":"$transform","width":3840},""" +
            """"sound":{"sent":"as-it-is"},"why":[]},"id":"$id","lengthMs":5712000,"link":"$link",""" +
            """"mimeType":"video/x-matroska","reportEveryMs":10000,"startMs":0,"subtitles":[],""" +
            """"titleId":"$titleId","versionId":"$versionId"}"""
    }

    private fun strippedHlsPlaybackJson(number: Int, asked: Sent, versionId: String): String {
        val titleId = asked.json.getString("titleId")
        val link = jellyscale.linkPath(number, "hls")
        val id = jellyscale.playbackId(number)
        return """{"audio":[],"chosen":null,"delivery":"hls","endsAfterSilenceMs":120000,"fileStartMs":0,""" +
            """"how":{"as":"converted","picture":{"codec":"hevc","deliveredProfile":"hdr10",""" +
            """"enhancementLayer":"fel","hdr":"hdr10","height":2160,""" +
            """"rangePreservation":"base-layer-preservation","sent":"as-it-is","shown":"hdr10",""" +
            """"sourceProfile":"7.6","width":3840},""" +
            """"sound":{"channels":6,"codec":"eac3","filmChannels":8,"filmCodec":"truehd","sent":"converted"},""" +
            """"why":["range-not-played","sound-not-played","fewer-channels"]},"id":"$id","lengthMs":5712000,""" +
            """"link":"$link","mimeType":"application/vnd.apple.mpegurl","reportEveryMs":10000,"startMs":0,""" +
            """"subtitles":[],"titleId":"$titleId","versionId":"$versionId"}"""
    }

    private fun failAndTryAgain(failure: PlayerFailure) {
        compose.runOnUiThread { player.fail(failure) }
        compose.waitForFocus("Try again")
        val playsBefore = jellyscale.plays.size
        val playersBefore = players.size
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            jellyscale.plays.size == playsBefore + 1 && players.size == playersBefore + 1 && player.media != null
        }
        compose.waitForIdle()
        reportsSent()
    }

    private fun endPlaybackAndRestart(expectedPlays: Int) {
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        player.position += 10_000
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == expectedPlays }
        compose.waitForIdle()
        reportsSent()
    }

    private fun failedTransformationsOf(play: Int): List<JSONObject> {
        val list = jellyscale.plays[play].json.getJSONObject("device").optJSONArray("failedTransformations")
            ?: return emptyList()
        return (0 until list.length()).map { list.getJSONObject(it) }
    }

    private fun cannotPlayOf(play: Int): List<JSONObject> {
        val list = jellyscale.plays[play].json.getJSONObject("device").optJSONArray("cannotPlay")
            ?: return emptyList()
        return (0 until list.length()).map { list.getJSONObject(it) }
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        reportsSent()
    }

    private fun reportsSent() {
        val sent = CountDownLatch(1)
        ServerPlaying.reports.execute { sent.countDown() }
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
