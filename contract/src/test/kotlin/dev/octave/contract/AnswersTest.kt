package dev.octave.contract

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
                    assertVersionsAsPublished(example.getValue("versions").jsonArray, details.versions)
                    assertEquals(example["description"]?.jsonPrimitive?.content, details.description)
                    assertEquals(example["genres"]?.jsonArray?.map { it.jsonPrimitive.content }, details.genres)
                    assertEquals(example["cast"]?.jsonArray?.size, details.cast?.size)
                    assertEquals(example["director"]?.jsonPrimitive?.content, details.director)
                    assertEquals(example["studio"]?.jsonPrimitive?.content, details.studio)
                    assertEquals(example["rating"]?.jsonPrimitive?.content?.toDouble(), details.rating)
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
                    assertEquals(example["description"]?.jsonPrimitive?.content, details.description)
                    assertEquals(example["cast"]?.jsonArray?.size, details.cast?.size)
                    assertEquals(example["rating"]?.jsonPrimitive?.content?.toDouble(), details.rating)
                }
                "#/components/schemas/PlayabilityAnswer" -> {
                    val answer = decodePlayabilityAnswer(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(PlayabilityAnswer.serializer(), answer))
                }
                "#/components/schemas/ProfileList" -> {
                    val list = decodeProfileList(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(ProfileList.serializer(), list))
                }
                "#/components/schemas/LanguagePreferences" -> {
                    val preferences = decodeLanguagePreferences(example.toString())
                    assertEquals(example.getValue("audioMode").jsonPrimitive.content, preferences.audioMode)
                    assertEquals(example.getValue("subtitleMode").jsonPrimitive.content, preferences.subtitleMode)
                    assertEquals(
                        example["preferredAudioLanguage"]?.jsonPrimitive?.contentOrNull,
                        preferences.preferredAudioLanguage,
                    )
                }
                "#/components/schemas/PersonalCollection" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        PersonalCollection.serializer(),
                        Json.decodeFromJsonElement(PersonalCollection.serializer(), example),
                    ),
                )
                "#/components/schemas/PersonalCollectionList" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        PersonalCollectionList.serializer(),
                        Json.decodeFromJsonElement(PersonalCollectionList.serializer(), example),
                    ),
                )
                "#/components/schemas/PersonalCollectionSummary" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        PersonalCollectionSummary.serializer(),
                        Json.decodeFromJsonElement(PersonalCollectionSummary.serializer(), example),
                    ),
                )
                "#/components/schemas/Profile" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(Profile.serializer(), Json.decodeFromJsonElement(Profile.serializer(), example)),
                )
                "#/components/schemas/SearchResults" -> {
                    val results = decodeSearchResults(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(SearchResults.serializer(), results))
                }
                "#/components/schemas/ContinueWatching" -> {
                    val list = decodeContinueWatching(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(ContinueWatching.serializer(), list))
                }
                "#/components/schemas/Playback" -> {
                    val playback = decodePlayback(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(Playback.serializer(), playback))
                }
                "#/components/schemas/PlaybackDelivery" -> {
                    val delivery = Json.decodeFromJsonElement(PlaybackDelivery.serializer(), example)
                    val expected = if (delivery.selectedSubtitleTrackId == null) {
                        JsonObject(example.filterKeys { it != "selectedSubtitleTrackId" })
                    } else {
                        example
                    }
                    assertEquals(
                        example["selectedSubtitleTrackId"]?.jsonPrimitive?.contentOrNull,
                        delivery.selectedSubtitleTrackId,
                    )
                    assertEquals(expected, Json.encodeToJsonElement(PlaybackDelivery.serializer(), delivery))
                }
                "#/components/schemas/BitmapCueManifest" -> {
                    val manifest = decodeBitmapCueManifest(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(BitmapCueManifest.serializer(), manifest))
                }
                "#/components/schemas/TrackPicks" -> {
                    val picks = decodeTrackPicks(example.toString())
                    assertEquals(example, Json.encodeToJsonElement(TrackPicks.serializer(), picks))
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
                "#/components/schemas/SignedInDevice" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        SignedInDevice.serializer(),
                        Json.decodeFromJsonElement(SignedInDevice.serializer(), example),
                    ),
                )
                "#/components/schemas/LibraryFilters" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        LibraryFilters.serializer(),
                        Json.decodeFromJsonElement(LibraryFilters.serializer(), example),
                    ),
                )
                "#/components/schemas/ProtectionStatus" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        ProtectionStatus.serializer(),
                        Json.decodeFromJsonElement(ProtectionStatus.serializer(), example),
                    ),
                )
                "#/components/schemas/ManagementSession" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        ManagementSession.serializer(),
                        Json.decodeFromJsonElement(ManagementSession.serializer(), example),
                    ),
                )
                "#/components/schemas/TitleMatch" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        TitleMatch.serializer(),
                        Json.decodeFromJsonElement(TitleMatch.serializer(), example),
                    ),
                )
                "#/components/schemas/TitleMatchSuggestions" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        TitleMatchSuggestions.serializer(),
                        Json.decodeFromJsonElement(TitleMatchSuggestions.serializer(), example),
                    ),
                )
                "#/components/schemas/ProfileApprovalList" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        ProfileApprovalList.serializer(),
                        Json.decodeFromJsonElement(ProfileApprovalList.serializer(), example),
                    ),
                )
                "#/components/schemas/SetProfileApprovalsResult" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        SetProfileApprovalsResult.serializer(),
                        Json.decodeFromJsonElement(SetProfileApprovalsResult.serializer(), example),
                    ),
                )
                "#/components/schemas/RevokeProfileApprovalsResult" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        RevokeProfileApprovalsResult.serializer(),
                        Json.decodeFromJsonElement(RevokeProfileApprovalsResult.serializer(), example),
                    ),
                )
                "#/components/schemas/UnreviewedTitleList" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        UnreviewedTitleList.serializer(),
                        Json.decodeFromJsonElement(UnreviewedTitleList.serializer(), example),
                    ),
                )
                "#/components/schemas/UnconvertedPicturesAnswer" -> assertEquals(
                    example,
                    Json.encodeToJsonElement(
                        UnconvertedPicturesAnswer.serializer(),
                        Json.decodeFromJsonElement(UnconvertedPicturesAnswer.serializer(), example),
                    ),
                )
                else -> assertEquals("3.1.0", example.getValue("openapi").jsonPrimitive.content)
            }
        }
    }

    // The simpler contract no longer says how the container is sent, and names the rendition playing by its id alone.
    @Test
    fun aPlaybackWithoutTheContainerAndWithARenditionIdDecodes() {
        val playback = decodePlayback(
            """{"audio":[],"chosen":null,"delivery":"hls","endsAfterSilenceMs":120000,"fileStartMs":0,""" +
                """"how":{"as":"converted","picture":{"codec":"h264","hdr":"sdr","height":720,"sent":"re-encoded",""" +
                """"shown":"sdr","width":1280},"sound":{"sent":"as-it-is"},"why":["data-cap"]},""" +
                """"id":"0b6f3c1e-2d4a-4e8b-9c7d-5a1f2e3d4c01","lengthMs":5712000,"link":"/film","mimeType":"video/mp4",""" +
                """"renditionId":"720p","reportEveryMs":10000,"startMs":0,"subtitles":[],""" +
                """"titleId":"5eb97db7-0e14-4f7e-a883-38f7173f875f","versionId":"7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69"}""",
        )
        assertEquals("converted", playback.how.`as`)
        assertEquals("720p", playback.renditionId)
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
        assertNull(decodeEpisodeDetails("""{$fields,"still":"  "}""").still)
    }

    // A title's TMDB facts of the wrong type, or a rating outside 0 to 10, are left out, and the title still opens with
    // the facts that are well formed; a list keeps only its words.
    @Test
    fun malformedFactsAreLeftOutAndTheTitleStillDecodes() {
        val fields = """"id":"film-1","kind":"film","label":null,"name":"Low Tide","poster":null,"ready":true,""" +
            """"versions":[],"widePicture":null,"year":2020"""
        val film = decodeFilmDetails(
            """{$fields,"description":42,"genres":["Drama",7,null],"director":["Director A"],"cast":"Performer A",""" +
                """"rating":11.5,"studio":"Studio One"}""",
        )
        assertNull(film.description)
        assertEquals(listOf("Drama"), film.genres)
        assertNull(film.director)
        assertNull(film.cast)
        assertNull(film.rating)
        assertEquals("Studio One", film.studio)
        for (rating in listOf("\"8.4\"", "-0.1", "true")) {
            assertNull(rating, decodeFilmDetails("""{$fields,"rating":$rating}""").rating)
        }
        assertEquals(10.0, decodeFilmDetails("""{$fields,"rating":10}""").rating)
    }

    // A fact that holds no words, blank or only spaces, is left out as if the server never sent it; so is such a word
    // in a list, and an episode's blank still.
    @Test
    fun blankFactsAreLeftOut() {
        val fields = """"id":"film-1","kind":"film","label":null,"name":"Low Tide","poster":null,"ready":true,""" +
            """"versions":[],"widePicture":null,"year":2020"""
        val film = decodeFilmDetails(
            """{$fields,"description":"   ","genres":["Drama","","  "],"director":"\t","cast":[" ","Performer A"],""" +
                """"studio":""}""",
        )
        assertNull(film.description)
        assertEquals(listOf("Drama"), film.genres)
        assertNull(film.director)
        assertEquals(listOf("Performer A"), film.cast)
        assertNull(film.studio)
    }

    @Test
    fun malformedShowFactsAreLeftOutAndTheShowStillDecodes() {
        val fields = """"id":"show-1","kind":"show","name":"Harbor Light","poster":null,"seasons":[],"widePicture":null,"year":2023"""
        val show = decodeShowDetails(
            """{$fields,"description":"A lighthouse mystery.","genres":["Drama",9],"creator":"   ",""" +
                """"cast":["Performer A",""],"rating":12.0,"studio":"Studio One"}""",
        )
        assertEquals("A lighthouse mystery.", show.description)
        assertEquals(listOf("Drama"), show.genres)
        assertNull(show.creator)
        assertEquals(listOf("Performer A"), show.cast)
        assertNull(show.rating)
        assertEquals("Studio One", show.studio)
    }

    @Test
    fun seasonAndShowEpisodesDecodeFactsAndDropMalformedValues() {
        val still = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/still/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        val base = """"lastNumber":null,"ready":true,"seasonName":null,"seasonNumber":1,"seasonSpecials":false,"showName":"Harbor Light""""
        val episodes = """[
            {"id":"ep-1","name":"Signal","number":1,$base,"description":"The tide turns.","still":"$still","lengthMs":3180000},
            {"id":"ep-2","name":"Fog","number":2,$base},
            {"id":"ep-3","name":"Gale","number":3,$base,"description":42,"still":"   ","lengthMs":2700000}
        ]"""
        val show = decodeShowDetails(
            """{"id":"show-1","kind":"show","name":"Harbor Light","poster":null,"widePicture":null,"year":2023,"seasons":[{"id":"s-1","name":null,"number":1,"specials":false,"episodes":$episodes}]}""",
        )
        val season = decodeSeasonDetails(
            """{"id":"s-1","kind":"season","name":null,"number":1,"showId":"show-1","showName":"Harbor Light","specials":false,"episodes":$episodes}""",
        )
        for (list in listOf(show.seasons.single().episodes, season.episodes)) {
            assertEquals(3, list.size)
            assertEquals("The tide turns.", list[0].description)
            assertEquals(still, list[0].still)
            assertEquals(3_180_000, list[0].lengthMs)
            assertNull(list[1].description)
            assertNull(list[1].still)
            assertNull(list[1].lengthMs)
            assertNull(list[2].description)
            assertNull(list[2].still)
            assertEquals(2_700_000, list[2].lengthMs)
        }
    }

    // A version is playable with no reason, or not playable with a reason and an action the contract names.
    @Test
    fun aPlayabilityAnswerMustBeAsTheContractGivesIt() {
        val playable = """{"versions":[{"id":"version-1","playableHere":{"playable":true}}]}"""
        assertTrue(decodePlayabilityAnswer(playable).versions.single().playableHere.playable)
        val tooLarge = """{"playable":false,"reason":"server-picture-limit-not-met","action":"ask-operator"}"""
        val answer = decodePlayabilityAnswer("""{"versions":[{"id":"version-1","playableHere":$tooLarge}]}""")
        assertFalse(answer.versions.single().playableHere.playable)
        val rejected = listOf(
            """{"playable":true,"reason":"device-cannot-play","action":"choose-another"}""",
            """{"playable":false}""",
            """{"playable":false,"reason":"device-cannot-play"}""",
            """{"playable":false,"reason":"other","action":"choose-another"}""",
            """{"playable":false,"reason":"device-cannot-play","action":"choose-another","renditions":[]}""",
        )
        for (here in rejected) {
            assertThrows(here, IllegalArgumentException::class.java) {
                decodePlayabilityAnswer("""{"versions":[{"id":"version-1","playableHere":$here}]}""")
            }
        }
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

    @Test
    fun aPlayRequestSendsItsDataCapOnlyWhereOneIsSet() {
        val statement = DeviceStatement(delivery = listOf("file"))
        val capped = PlayRequest(device = statement, titleId = "film", maxBitrate = 4_128_000)

        val sent = Json.encodeToString(PlayRequest.serializer(), capped)
        val uncapped = Json.encodeToString(PlayRequest.serializer(), capped.copy(maxBitrate = null))

        assertEquals("4128000", Json.parseToJsonElement(sent).jsonObject.getValue("maxBitrate").jsonPrimitive.content)
        assertNull(Json.parseToJsonElement(uncapped).jsonObject["maxBitrate"])
    }

    @Test
    fun aPlayRequestSendsMaxPictureOnlyWhereOneIsSet() {
        val statement = DeviceStatement(delivery = listOf("file"))
        val limited = PlayRequest(device = statement, titleId = "film", maxPicture = MaxPicture(1280, 720))

        val sent = Json.parseToJsonElement(Json.encodeToString(PlayRequest.serializer(), limited)).jsonObject
        val unlimited = Json.parseToJsonElement(Json.encodeToString(PlayRequest.serializer(), limited.copy(maxPicture = null))).jsonObject

        val box = sent.getValue("maxPicture").jsonObject
        assertEquals("1280", box.getValue("width").jsonPrimitive.content)
        assertEquals("720", box.getValue("height").jsonPrimitive.content)
        assertNull(sent["maxBitrate"])
        assertNull(unlimited["maxPicture"])
    }

    @Test
    fun aRefusalDecodesPlaysWithoutIncludingUnknownNames() {
        val refusal = decodeRefusal(
            """{"service":"jellyscale","reason":"picture-limit-not-met","action":"choose-another","playsWithout":["maxPicture"]}""",
        )
        assertEquals(listOf("maxPicture"), refusal.playsWithout)

        val future = decodeRefusal(
            """{"service":"jellyscale","reason":"picture-limit-not-met","action":"choose-another","playsWithout":["maxPicture","futureLimit"]}""",
        )
        assertEquals(listOf("maxPicture", "futureLimit"), future.playsWithout)

        val absent = decodeRefusal("""{"service":"jellyscale","reason":"machines-busy","action":"retry"}""")
        assertNull(absent.playsWithout)
    }

    @Test
    fun anIdentitySaysTheSmallestDataCapItsServerHolds() {
        val identity = decodeIdentity(
            """{"service":"jellyscale","release":"1.0.0","versions":[{"version":"v1","operations":[],""" +
                """"minimums":{"startPlayback":{"maxBitrate":1006800}}}]}""",
        )

        assertEquals(1_006_800L, identity.versions.single().minimums?.get("startPlayback")?.get("maxBitrate"))
    }

    private fun vectors(group: String): List<Pair<String, JsonObject>> =
        cases.getValue(group).jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content to it.jsonObject }

    // Each version as the example gives it: its picture, why it can't play, and each track's codec. The profile and
    // Atmos come from ffprobe, and an absent Atmos says nothing.
    private fun assertVersionsAsPublished(published: JsonArray, versions: List<Version>) {
        published.forEachIndexed { index, element ->
            val example = element.jsonObject
            val version = versions[index]
            assertEquals((example["picture"] as? JsonObject)?.get("codec")?.jsonPrimitive?.content, version.picture?.codec)
            assertEquals(example["reason"]?.jsonPrimitive?.contentOrNull, version.reason)
            val tracks = (example["tracks"] as? JsonArray)?.map { it.jsonObject }
            assertEquals(tracks?.map { it.getValue("codec").jsonPrimitive.content }, version.tracks?.map { it.codec })
            assertEquals(tracks?.map { it["profile"]?.jsonPrimitive?.contentOrNull }, version.tracks?.map { it.profile })
            assertEquals(tracks?.map { it["atmos"]?.jsonPrimitive?.booleanOrNull }, version.tracks?.map { it.atmos })
            val chapters = (example["chapters"] as? JsonArray)?.map { it.jsonObject }
            assertEquals(chapters?.map { it.getValue("startMs").jsonPrimitive.int }, version.chapters?.map { it.startMs })
            assertEquals(chapters?.map { it["picture"]?.jsonPrimitive?.contentOrNull }, version.chapters?.map { it.picture })
            assertEquals(chapters?.map { it["pictureState"]?.jsonPrimitive?.contentOrNull }, version.chapters?.map { it.pictureState })
        }
    }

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
