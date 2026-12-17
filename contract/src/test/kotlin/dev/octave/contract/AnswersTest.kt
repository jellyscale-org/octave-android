package dev.octave.contract

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AnswersTest {
    private val published = Json.parseToJsonElement(File("../spec/contract/contract.json").readText()).jsonObject
    private val cases = Json.parseToJsonElement(File("../spec/cases/contract-tolerance.json").readText()).jsonObject

    // A title's details come in four shapes, each with its own kind.
    private val kinds = published.getValue("components").jsonObject.getValue("schemas").jsonObject
        .mapNotNull { (name, value) ->
            val schema = value as? JsonObject ?: return@mapNotNull null
            val kind = (schema["properties"] as? JsonObject)?.get("kind")?.let { it as? JsonObject }
                ?.get("const")?.jsonPrimitive?.content
            kind?.let { it to "#/components/schemas/$name" }
        }.toMap()

    @Test
    fun everyPublishedExampleAnswerDecodes() {
        val examples = mutableListOf<Pair<String?, JsonObject>>()
        published.getValue("paths").jsonObject.values.forEach { collectExamples(it as JsonObject, examples) }
        published.getValue("x-reasons").jsonObject.values.forEach {
            examples.add("#/components/schemas/Refusal" to (it as JsonObject).getValue("example").jsonObject)
        }
        assertTrue(examples.size >= 12)
        examples.forEach { (schema, example) ->
            when (schema) {
                "#/components/schemas/Refusal" -> {
                    val refusal = decodeRefusal(example.toString())
                    assertEquals(example.getValue("reason").jsonPrimitive.content, refusal.reason)
                    assertEquals(example.getValue("action").jsonPrimitive.content, refusal.nextAction().wire)
                }
                "#/components/schemas/Identity" -> assertEquals(
                    example.getValue("release").jsonPrimitive.content,
                    decodeIdentity(example.toString()).release,
                )
                "#/components/schemas/Me" -> assertEquals(
                    example.getValue("isOperator").jsonPrimitive.content,
                    decodeMe(example.toString()).isOperator.toString(),
                )
                "#/components/schemas/Device" -> assertEquals(
                    example.getValue("credential").jsonPrimitive.content,
                    decodeDevice(example.toString()).credential,
                )
                "#/components/schemas/DeviceList" -> {
                    val devices = decodeDeviceList(example.toString()).devices
                    assertEquals(example.getValue("devices").jsonArray.size, devices.size)
                    assertEquals(
                        example.getValue("devices").jsonArray[0].jsonObject.getValue("id").jsonPrimitive.content,
                        devices[0].id,
                    )
                }
                "#/components/schemas/WebDevice" -> assertEquals(
                    example.getValue("device").jsonObject.getValue("id").jsonPrimitive.content,
                    decodeWebDevice(example.toString()).device.id,
                )
                "#/components/schemas/FilmList" -> {
                    val list = decodeFilmList(example.toString()).films
                    assertEquals(example.getValue("films").jsonArray.size, list.size)
                    assertEquals(
                        example.getValue("films").jsonArray[0].jsonObject.getValue("poster").jsonPrimitive.content,
                        list[0].poster,
                    )
                }
                "#/components/schemas/ShowList" -> {
                    val list = decodeShowList(example.toString()).shows
                    assertEquals(example.getValue("shows").jsonArray.size, list.size)
                    assertEquals(
                        example.getValue("shows").jsonArray[0].jsonObject.getValue("poster").jsonPrimitive.content,
                        list[0].poster,
                    )
                }
                "#/components/schemas/LetterList" -> assertEquals(
                    example.getValue("letters").jsonArray.size,
                    decodeLetterList(example.toString()).letters.size,
                )
                "#/components/schemas/FilmDetails" -> {
                    val details = decodeFilmDetails(example.toString())
                    assertEquals(example.getValue("poster").jsonPrimitive.content, details.poster)
                    assertEquals(example.getValue("id").jsonPrimitive.content, details.id)
                    assertEquals(example.getValue("name").jsonPrimitive.content, details.name)
                    assertEquals(example.getValue("versions").jsonArray.size, details.versions.size)
                    assertEquals("hevc", details.versions[0].picture?.codec)
                    assertEquals("truehd", details.versions[0].tracks?.first()?.codec)
                    // The profile and Atmos come from ffprobe, and an absent Atmos says nothing.
                    assertEquals("Dolby TrueHD + Dolby Atmos", details.versions[0].tracks?.first()?.profile)
                    assertEquals(true, details.versions[0].tracks?.first()?.atmos)
                    assertNull(details.versions[0].tracks?.get(2)?.profile)
                    assertNull(details.versions[0].tracks?.get(2)?.atmos)
                    assertEquals(2000, details.versions[0].chapters?.first()?.startMs)
                    assertEquals("unreadable", details.versions[1].reason)
                    assertNull(details.versions[1].picture)
                    assertNull(details.versions[1].tracks)
                }
                "#/components/schemas/ShowDetails" -> {
                    val details = decodeShowDetails(example.toString())
                    assertEquals(example.getValue("poster").jsonPrimitive.content, details.poster)
                    assertEquals(example.getValue("id").jsonPrimitive.content, details.id)
                    assertEquals(example.getValue("name").jsonPrimitive.content, details.name)
                    assertEquals(example.getValue("seasons").jsonArray.size, details.seasons.size)
                    assertEquals(
                        example.getValue("seasons").jsonArray[0].jsonObject.getValue("episodes").jsonArray.size,
                        details.seasons[0].episodes.size,
                    )
                }
                "#/components/schemas/SeasonDetails" -> {
                    val details = decodeSeasonDetails(example.toString())
                    assertEquals(example.getValue("id").jsonPrimitive.content, details.id)
                    assertEquals(example.getValue("showName").jsonPrimitive.content, details.showName)
                    assertEquals(example.getValue("episodes").jsonArray.size, details.episodes.size)
                    assertEquals(
                        example.getValue("episodes").jsonArray[0].jsonObject.getValue("id").jsonPrimitive.content,
                        details.episodes[0].id,
                    )
                }
                "#/components/schemas/EpisodeDetails" -> {
                    val details = decodeEpisodeDetails(example.toString())
                    assertEquals(example.getValue("id").jsonPrimitive.content, details.id)
                    assertEquals(example.getValue("showName").jsonPrimitive.content, details.showName)
                    assertEquals(example.getValue("versions").jsonArray.size, details.versions.size)
                    assertEquals("hevc", details.versions[0].picture?.codec)
                    assertEquals("truehd", details.versions[0].tracks?.first()?.codec)
                    assertEquals(example["still"]?.jsonPrimitive?.content, details.still)
                }
                "#/components/schemas/ContinueWatching" -> {
                    val list = decodeContinueWatching(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(ContinueWatching.serializer(), list))
                }
                "#/components/schemas/Playback" -> {
                    val playback = decodePlayback(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(Playback.serializer(), playback))
                }
                "#/components/schemas/TvSignIn" -> {
                    val signIn = decodeTvSignIn(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(TvSignIn.serializer(), signIn))
                }
                "#/components/schemas/TvSignInWaiting" -> {
                    val waiting = decodeTvSignInWaiting(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(TvSignInWaiting.serializer(), waiting))
                }
                "#/components/schemas/TvApproval" -> {
                    val approval = decodeTvApproval(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(TvApproval.serializer(), approval))
                }
                else -> assertEquals("3.1.0", example.getValue("openapi").jsonPrimitive.content)
            }
        }
    }

    @Test
    fun anEpisodeStillDecodesWhenTheServerSendsOneAndIsNullWhenItDoesNot() {
        val still = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/still/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        val fields = """"id":"episode-1","kind":"episode","lastNumber":null,"name":"Low Tide","number":2,"ready":true,""" +
            """"seasonId":"season-1","seasonName":null,"seasonNumber":1,"seasonSpecials":false,"showId":"show-1",""" +
            """"showName":"Harbour Lights","versions":[]"""
        assertEquals(still, decodeEpisodeDetails("""{$fields,"still":"$still"}""").still)
        assertNull(decodeEpisodeDetails("""{$fields,"still":null}""").still)
        assertNull(decodeEpisodeDetails("{$fields}").still)
    }

    @Test
    fun aTvWaitingForApprovalMayHaveNoNameButTheFieldMustBeThere() {
        val start = """"code":"BDFG-HJKL","app":"android-tv","expiresAt":"2026-12-04T18:12:00Z""""
        assertNull(decodeTvApproval("""{$start,"name":null}""").name)
        assertEquals("Shield TV", decodeTvApproval("""{$start,"NAME":"Shield TV"}""").name)
        assertThrows(IllegalArgumentException::class.java) { decodeTvApproval("{$start}") }
    }

    @Test
    fun aBooleanAnswerKeepsItsWireType() {
        assertTrue(decodeMe("""{"ISOPERATOR":true}""").isOperator)
        for (value in listOf("\"true\"", "1", "null", "{}")) {
            assertThrows("a $value flag must not decode", IllegalArgumentException::class.java) {
                decodeMe("""{"isOperator":$value}""")
            }
        }
    }

    @Test
    fun unknownFieldsAndOtherCapitalsDoNotBreakAnIdentityAnswer() {
        for ((name, item) in vectors("identities")) {
            val identity = decodeIdentity(item.getValue("body").toString())
            assertEquals(name, item.getValue("release").jsonPrimitive.content, identity.release)
            val version = identity.versions.first()
            assertEquals(name, item.getValue("version").jsonPrimitive.content, version.version)
            assertEquals(name, item.getValue("operations").jsonArray.map { it.jsonPrimitive.content }, version.operations)
        }
    }

    @Test
    fun aRefusalKeepsItsReasonAndGivesAnActionThisReleaseCanFollow() {
        for ((name, item) in vectors("refusals")) {
            val refusal = decodeRefusal(item.getValue("body").toString())
            assertEquals(name, item.getValue("reason").jsonPrimitive.content, refusal.reason)
            assertEquals(name, item.getValue("action").jsonPrimitive.content, refusal.nextAction().wire)
        }
    }

    @Test
    fun foreignAndAmbiguousAnswersAreRejected() {
        for ((name, item) in vectors("rejectedIdentities")) {
            assertThrows(name, IllegalArgumentException::class.java) { decodeIdentity(item.getValue("body").toString()) }
        }
        for ((name, item) in vectors("rejectedRefusals")) {
            assertThrows(name, IllegalArgumentException::class.java) { decodeRefusal(item.getValue("body").toString()) }
        }
    }

    private fun vectors(group: String): List<Pair<String, JsonObject>> =
        cases.getValue(group).jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content to it.jsonObject }

    private fun collectExamples(item: JsonObject, into: MutableList<Pair<String?, JsonObject>>) {
        for (operation in item.values) {
            val responses = (operation as? JsonObject)?.get("responses") as? JsonObject ?: continue
            for (response in responses.values) {
                val content = (response as? JsonObject)?.get("content") as? JsonObject ?: continue
                val answer = content["application/json"] as? JsonObject ?: continue
                val schema = answer["schema"] as? JsonObject
                (answer["example"] as? JsonObject)?.let { into.add(schema?.get("\$ref")?.jsonPrimitive?.content to it) }
                val examples = answer["examples"] as? JsonObject ?: continue
                for (named in examples.values) {
                    val value = (named as JsonObject).getValue("value").jsonObject
                    into.add(shapeOf(schema, value) to value)
                }
            }
        }
    }

    private fun shapeOf(schema: JsonObject?, example: JsonObject): String? {
        schema?.get("\$ref")?.jsonPrimitive?.content?.let { return it }
        if (schema?.get("oneOf") == null) return null
        val kind = example["kind"]?.jsonPrimitive?.content ?: return null
        return kinds[kind]
    }
}
