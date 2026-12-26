package dev.octave.contract

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// The image-subtitle answers jellyscale publishes before any server serves them. This app sends no `device.subtitles`,
// so none reaches it; if one did, it must decode, keep what it was given, and leave the rest alone.
class ImageSubtitleAnswersTest {
    private val folder = File("../spec/contract/fixtures/subtitles")

    private fun fixture(name: String): JsonObject = Json.parseToJsonElement(File(folder, name).readText()).jsonObject

    private fun fixtures(prefix: String): List<File> =
        folder.listFiles { file -> file.name.startsWith(prefix) }.orEmpty().sortedBy { it.name }

    @Test
    fun identityThatListsTheNewFieldAndOperationsDecodes() {
        val identity = decodeIdentity(fixture("identity-gate-open.json").toString())
        val version = identity.versions.first()
        assertTrue("getPlaybackBitmapManifest" in version.operations)
        assertTrue("device.subtitles" in version.optionalFields.orEmpty().getValue("startPlayback"))
    }

    @Test
    fun everyPublishedPlaybackDecodesAndKeepsEachTrackAsGiven() {
        val files = fixtures("playback-")
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val answer = fixture(file.name)
            val playback = decodePlayback(answer.toString())
            assertEquals(file.name, answer, Json.encodeToJsonElement(Playback.serializer(), playback))
        }
    }

    @Test
    fun aPictureTrackDeliveredAsCuesAndAnOrderOfNothingAreKept() {
        val playback = decodePlayback(fixture("playback-offers-text-pick.json").toString())
        val deliveries = playback.subtitles.map { it.delivery }
        assertEquals(listOf("in-file", "bitmap-cues", "bitmap-cues", "webvtt"), deliveries)
        val offer = playback.subtitles[1]
        assertNull(offer.fileOrder)
        assertTrue(offer.link.orEmpty().endsWith("/bitmap/manifest.json"))
    }

    @Test
    fun everyPublishedManifestDecodesAndKeepsEachCueAsGiven() {
        val files = File(folder, "bitmap").walk().filter { it.name.startsWith("manifest") }.toList()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val answer = Json.parseToJsonElement(file.readText())
            val manifest = decodeBitmapCueManifest(answer.toString())
            assertEquals(file.path, answer, Json.encodeToJsonElement(BitmapCueManifest.serializer(), manifest))
        }
    }

    @Test
    fun aManifestWithAFieldThisReleaseDoesNotKnowStillDecodes() {
        val published = fixture("bitmap/sd/manifest.json")
        val later = JsonObject(published + ("later" to JsonPrimitive(1)))
        assertEquals(decodeBitmapCueManifest(published.toString()), decodeBitmapCueManifest(later.toString()))
    }

    @Test
    fun everyPublishedRefusalKeepsItsReasonAndGivesAnActionThisReleaseCanFollow() {
        val files = fixtures("refusal-")
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val body = fixture(file.name).getValue("body").jsonObject
            val refusal = decodeRefusal(body.toString())
            assertEquals(file.name, body.getValue("reason").jsonPrimitive.content, refusal.reason)
            assertEquals(file.name, body.getValue("action").jsonPrimitive.content, refusal.nextAction().wire)
        }
    }
}
