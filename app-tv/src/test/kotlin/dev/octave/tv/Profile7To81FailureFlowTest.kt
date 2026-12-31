package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_INFO
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DolbyVisionTransformation
import dev.octave.contract.VideoCapability
import dev.octave.playback.Clock
import dev.octave.player.DolbyVisionConversionFacts
import dev.octave.player.DolbyVisionEnhancementLayer
import dev.octave.player.DolbyVisionProfile7Mode
import dev.octave.player.DynamicRange
import dev.octave.player.PlayerFailure
import dev.octave.player.PlayerPhase
import dev.octave.tv.player.FailedPaths
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.testPictureFacts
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

private const val P7_VERSION_ID = "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69"

private val DV_HEVC = VideoCapability(
    codec = "hevc",
    dolbyVisionProfiles = listOf(5, 8),
    interlaced = false,
    maxFrameRate = 60.0,
    maxHeight = 2160,
    maxLevel = 153,
    maxWidth = 3840,
    profiles = listOf("main-10"),
    ranges = listOf("sdr", "hdr10", "dolby-vision"),
    dolbyVisionTransformations = listOf(
        DolbyVisionTransformation(from = "7.6", to = "8.1", enhancementLayers = listOf("mel"), containers = listOf("mkv")),
        DolbyVisionTransformation(from = "7.6", to = "hdr10", containers = listOf("mkv")),
    ),
)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class Profile7To81FailureFlowTest {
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

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true, firstFrameLater = true).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(audio = emptyList(), delivery = listOf("file", "hls"), video = listOf(DV_HEVC)) }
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
    fun loadsMelTo81OnlyWhenAnswerNamesTransform76To81() {
        var count = 0
        jellyscale.play = { asked ->
            count++
            val transform = if (count == 1) "7.6->8.1" else "7.6->hdr10"
            answer(201, transformPlaybackJson(count, asked, transform))
        }

        playTheFilm()
        assertEquals(DolbyVisionProfile7Mode.MEL_TO_8_1, player.media?.dolbyVisionProfile7Mode)

        compose.runOnUiThread { player.fail(PlayerFailure.NETWORK) }
        compose.waitForFocus("Try again")
        tryAgain()
        assertEquals(DolbyVisionProfile7Mode.OFF, player.media?.dolbyVisionProfile7Mode)
    }

    @Test
    fun fallbackRecords81WithReasonAndHdr10FirstFrameDoesNotEraseIt() {
        var count = 0
        jellyscale.play = { asked ->
            count++
            answer(201, transformPlaybackJson(count, asked, transform = "7.6->8.1"))
        }

        playTheFilm()
        val fallbackFacts = DolbyVisionConversionFacts(
            sourceCodecs = "dvhe.07.06",
            targetCodecs = "dvhe.08.06",
            enhancementLayer = DolbyVisionEnhancementLayer.FEL,
            fellBackToHdr10 = true,
            fallbackReason = "FEL detected in MEL-only mode",
        )
        // 1. Player falls back to HDR10 first.
        compose.runOnUiThread {
            player.publish(player.state.copy(dolbyVisionFallback = fallbackFacts))
        }
        compose.waitForIdle()
        reportsSent()

        // 2. HDR10's first frame arrives afterwards (even carrying non-zero convertedAccessUnits from before
        //    fallback): must NOT erase the 7.6->8.1 record.
        compose.runOnUiThread {
            player.publish(
                player.state.copy(
                    phase = PlayerPhase.READY,
                    firstFrameShown = true,
                    picture = testPictureFacts(DynamicRange.HDR10).copy(
                        dolbyVisionConversion = fallbackFacts.copy(convertedAccessUnits = 1L, fellBackToHdr10 = false),
                    ),
                    dolbyVisionFallback = null,
                ),
            )
        }
        compose.waitForIdle()
        reportsSent()

        // Restart triggers a new Play; the HDR10 first frame must NOT have erased the 7.6->8.1 record.
        endPlaybackAndRestart(expectedPlays = 2)
        val deviceJson = jellyscale.plays[1].json.getJSONObject("device")
        assertMatchesPinnedContract(deviceJson)
        assertTrue(cannotPlayOf(1).isEmpty())
        val entry = failedTransformationsOf(1).single()
        assertEquals(P7_VERSION_ID, entry.getString("versionId"))
        assertEquals("7.6", entry.getString("from"))
        assertEquals("8.1", entry.getString("to"))
        assertEquals("fel-detected", entry.getString("reason"))
    }

    @Test
    fun putAwayAndReturnAfterFallbackStaysInHdr10ShowsHdr10WordsAndBlamesHdr10() {
        var count = 0
        jellyscale.play = { asked ->
            count++
            answer(201, transformPlaybackJson(count, asked, transform = "7.6->8.1"))
        }

        playTheFilm()
        val fallbackFacts = DolbyVisionConversionFacts(
            sourceCodecs = "dvhe.07.06",
            targetCodecs = "dvhe.08.06",
            enhancementLayer = DolbyVisionEnhancementLayer.FEL,
            fellBackToHdr10 = true,
            fallbackReason = "FEL detected in MEL-only mode",
        )
        compose.runOnUiThread { player.publish(player.state.copy(dolbyVisionFallback = fallbackFacts)) }
        compose.waitForIdle()
        reportsSent()

        val playersBefore = players.size
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { players.size == playersBefore + 1 && player.media != null }

        // Returning on the same link must reopen in OFF (HDR10), not MEL_TO_8_1.
        assertEquals(DolbyVisionProfile7Mode.OFF, player.media?.dolbyVisionProfile7Mode)

        // Fresh player reports no fallback of its own and renders HDR10 first frame.
        compose.runOnUiThread {
            player.publish(
                player.state.copy(
                    phase = PlayerPhase.READY,
                    tracksKnown = true,
                    firstFrameShown = true,
                    picture = testPictureFacts(DynamicRange.HDR10),
                    dolbyVisionFallback = null,
                ),
            )
        }
        compose.waitForIdle()
        compose.press(KEYCODE_INFO)
        compose.onNodeWithText("Sent as it is. This TV changes the range.").assertIsDisplayed()

        // A later HDR10 picture failure must blame 7.6->hdr10 while preserving the 7.6->8.1 record.
        compose.runOnUiThread { player.fail(PlayerFailure.PICTURE_DECODER_FAILED) }
        compose.waitForFocus("Try again")
        tryAgain()
        val entries = failedTransformationsOf(1)
        assertEquals(2, entries.size)
        assertEquals("fel-detected", entries.first { it.getString("to") == "8.1" }.getString("reason"))
        assertEquals("7.6", entries.first { it.getString("to") == "hdr10" }.getString("from"))
    }

    @Test
    fun capabilityChangeFallbackDoesNotRecordLastingFailure() {
        var count = 0
        jellyscale.play = { asked ->
            count++
            answer(201, transformPlaybackJson(count, asked, transform = "7.6->8.1"))
        }

        playTheFilm()
        val capabilityFallback = DolbyVisionConversionFacts(
            sourceCodecs = "",
            targetCodecs = "",
            fellBackToHdr10 = true,
            fallbackReason = "Device cannot convert Profile 7 to 8.1",
        )
        compose.runOnUiThread { player.publish(player.state.copy(dolbyVisionFallback = capabilityFallback)) }
        compose.waitForIdle()
        reportsSent()

        endPlaybackAndRestart(expectedPlays = 2)
        assertTrue(failedTransformationsOf(1).isEmpty())
    }

    @Test
    fun hdr10PictureFailureAfterFallbackBlames76ToHdr10Not81Again() {
        var count = 0
        jellyscale.play = { asked ->
            count++
            answer(201, transformPlaybackJson(count, asked, transform = "7.6->8.1"))
        }

        playTheFilm()
        val fallbackFacts = DolbyVisionConversionFacts(
            sourceCodecs = "dvhe.07.06",
            targetCodecs = "dvhe.08.06",
            enhancementLayer = DolbyVisionEnhancementLayer.UNKNOWN,
            fellBackToHdr10 = true,
            fallbackReason = "Unknown enhancement layer in MEL-only mode",
        )
        compose.runOnUiThread {
            player.publish(player.state.copy(dolbyVisionFallback = fallbackFacts))
        }
        compose.waitForIdle()
        compose.runOnUiThread { player.fail(PlayerFailure.PICTURE_DECODER_FAILED) }
        compose.waitForFocus("Try again")
        tryAgain()

        assertTrue(cannotPlayOf(1).isEmpty())
        val entries = failedTransformationsOf(1)
        assertEquals(2, entries.size)
        val first = entries.first { it.getString("to") == "8.1" }
        val second = entries.first { it.getString("to") == "hdr10" }
        assertEquals("unknown-enhancement-layer", first.getString("reason"))
        assertEquals("7.6", second.getString("from"))
        assertEquals(P7_VERSION_ID, second.getString("versionId"))
    }

    @Test
    fun activeConversionFirstFrameClears81RecordButUnconvertedFirstFrameDoesNot() {
        var count = 0
        jellyscale.play = { asked ->
            count++
            answer(201, transformPlaybackJson(count, asked, transform = "7.6->8.1"))
        }

        playTheFilm()
        val fallbackFacts = DolbyVisionConversionFacts(
            sourceCodecs = "dvhe.07.06",
            targetCodecs = "dvhe.08.06",
            enhancementLayer = DolbyVisionEnhancementLayer.FEL,
            fellBackToHdr10 = true,
            fallbackReason = "FEL detected in MEL-only mode",
        )
        compose.runOnUiThread { player.publish(player.state.copy(dolbyVisionFallback = fallbackFacts)) }
        compose.waitForIdle()
        endPlaybackAndRestart(expectedPlays = 2)
        assertEquals(1, failedTransformationsOf(1).size)

        // First frame without conversion facts must NOT clear the 7.6->8.1 record.
        compose.runOnUiThread {
            player.publish(player.state.copy(phase = PlayerPhase.READY, firstFrameShown = true, picture = testPictureFacts(DynamicRange.HDR10)))
        }
        compose.waitForIdle()
        endPlaybackAndRestart(expectedPlays = 3)
        assertEquals(1, failedTransformationsOf(2).size)

        // First frame while actively converting (convertedAccessUnits > 0, no fallback) MUST clear it.
        val activeFacts = DolbyVisionConversionFacts(
            sourceCodecs = "dvhe.07.06",
            targetCodecs = "dvhe.08.06",
            enhancementLayer = DolbyVisionEnhancementLayer.MEL,
            convertedAccessUnits = 5L,
            fellBackToHdr10 = false,
        )
        compose.runOnUiThread {
            player.publish(
                player.state.copy(
                    phase = PlayerPhase.READY,
                    firstFrameShown = true,
                    picture = testPictureFacts(DynamicRange.DOLBY_VISION).copy(dolbyVisionConversion = activeFacts),
                ),
            )
        }
        compose.waitForIdle()
        endPlaybackAndRestart(expectedPlays = 4)
        assertTrue(failedTransformationsOf(3).isEmpty())
    }

    private fun transformPlaybackJson(number: Int, asked: Sent, transform: String): String {
        val titleId = asked.json.getString("titleId")
        val link = jellyscale.linkPath(number, "file")
        val id = jellyscale.playbackId(number)
        val is81 = transform == "7.6->8.1"
        val shown = if (is81) "dolby-vision" else "hdr10"
        val preservation = if (is81) "dynamic-metadata-preservation" else "base-layer-preservation"
        val delivered = if (is81) "8.1" else "hdr10"
        return """{"audio":[],"chosen":null,"delivery":"file","endsAfterSilenceMs":120000,"fileStartMs":0,""" +
            """"how":{"as":"as-it-is","picture":{"codec":"hevc","deliveredProfile":"$delivered",""" +
            """"enhancementLayer":"unknown","hdr":"dolby-vision","height":2160,""" +
            """"rangePreservation":"$preservation","sent":"as-it-is","shown":"$shown",""" +
            """"sourceProfile":"7.6","transform":"$transform","width":3840},""" +
            """"sound":{"sent":"as-it-is"},"why":[]},"id":"$id","lengthMs":5712000,"link":"$link",""" +
            """"mimeType":"video/x-matroska","reportEveryMs":10000,"startMs":0,"subtitles":[],""" +
            """"titleId":"$titleId","versionId":"$P7_VERSION_ID"}"""
    }

    private fun assertMatchesPinnedContract(deviceJson: JSONObject) {
        val contract = JSONObject(File("../spec/contract/contract.json").readText())
        val schemas = contract.getJSONObject("components").getJSONObject("schemas")
        assertMatchesSchema(deviceJson, "DeviceStatement", schemas)
        val videoJson = deviceJson.getJSONArray("video").getJSONObject(0)
        assertMatchesSchema(videoJson, "VideoCapability", schemas)
        val transforms = videoJson.getJSONArray("dolbyVisionTransformations")
        assertEquals(2, transforms.length())
        val tx81 = transforms.getJSONObject(0)
        assertMatchesSchema(tx81, "DolbyVisionTransformation", schemas)
        assertEquals("7.6", tx81.getString("from"))
        assertEquals("8.1", tx81.getString("to"))
        assertEquals(listOf("mel"), tx81.getJSONArray("enhancementLayers").toStringList())
        assertEquals(listOf("mkv"), tx81.getJSONArray("containers").toStringList())
        val failedJson = deviceJson.getJSONArray("failedTransformations").getJSONObject(0)
        assertMatchesSchema(failedJson, "FailedTransformation", schemas)
        assertTrue(failedJson.has("reason"))
    }

    private fun JSONArray.toStringList(): List<String> = (0 until length()).map { getString(it) }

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

    private fun tryAgain() {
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
        // Report once past steadyMs so repeated test restarts do not hit SessionLifecycle's quick-restart bound.
        jellyscale.report = null
        player.position += 31_000
        now.addAndGet(31_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        reportsSent()

        val playersBefore = players.size
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        player.position += 10_000
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitUntil(TIMEOUT) {
            jellyscale.plays.size == expectedPlays && players.size == playersBefore + 1 && player.media != null
        }
        compose.waitForIdle()
        reportsSent()
        jellyscale.report = null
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
