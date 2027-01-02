package dev.octave.contract

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.util.Locale

fun decodeIdentity(body: String): Identity {
    val answer = jellyscaleAnswer(body, Identity.serializer().descriptor)
    return Json.decodeFromJsonElement(Identity.serializer(), answer)
}

fun decodeRefusal(body: String): Refusal {
    val answer = jellyscaleAnswer(body, Refusal.serializer().descriptor)
    val action = answer["action"] as? JsonPrimitive
    if (action?.isString == true) return Json.decodeFromJsonElement(Refusal.serializer(), answer)
    val retrying = JsonObject(answer + ("action" to JsonPrimitive(Action.RETRY.wire)))
    return Json.decodeFromJsonElement(Refusal.serializer(), retrying)
}

fun decodeMe(body: String): Me = decode(body, Me.serializer())

fun decodeDevice(body: String): Device = decode(body, Device.serializer())

private val DEVICE_UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

// A row without a UUID id cannot be addressed as one path segment, so it is dropped rather than given a control;
// a row that is not an object is a malformed answer. Duplicate ids keep the first row.
fun decodeDeviceList(body: String): DeviceList {
    val answer = Json.parseToJsonElement(body).withDeclaredNames(DeviceList.serializer().descriptor)
    require(answer is JsonObject) { "the device list is not an object" }
    val listed = answer["devices"]
    require(listed is JsonArray) { "the device list has no devices" }
    val deviceShape = SignedInDevice.serializer().descriptor
    val seen = mutableSetOf<String>()
    val devices = listed.mapNotNull { row ->
        val entry = row.withDeclaredNames(deviceShape)
        require(entry is JsonObject) { "a device is not an object" }
        val id = entry["id"] as? JsonPrimitive
        if (id == null || !id.isString || !DEVICE_UUID.matches(id.content)) return@mapNotNull null
        val device = Json.decodeFromJsonElement(SignedInDevice.serializer(), entry)
        if (seen.add(device.id.lowercase(Locale.ROOT))) device else null
    }
    return DeviceList(devices)
}

fun decodeWebDevice(body: String): WebDevice = decode(body, WebDevice.serializer())

fun decodeFilmList(body: String): FilmList = decode(body, FilmList.serializer())

fun decodeShowList(body: String): ShowList = decode(body, ShowList.serializer())

fun decodeLibraryFilters(body: String): LibraryFilters = decode(body, LibraryFilters.serializer())

fun decodeLetterList(body: String): LetterList = decode(body, LetterList.serializer())

fun decodeSearchResults(body: String): SearchResults = decode(body, SearchResults.serializer())

fun decodeContinueWatching(body: String): ContinueWatching = decode(body, ContinueWatching.serializer())

fun decodeFilmDetails(body: String): FilmDetails =
    decode(body, FilmDetails.serializer(), JsonElement::withoutMalformedFacts)

fun decodeShowDetails(body: String): ShowDetails =
    decode(body, ShowDetails.serializer(), JsonElement::withoutMalformedShowFacts)

fun decodeSeasonDetails(body: String): SeasonDetails =
    decode(body, SeasonDetails.serializer(), JsonElement::withoutMalformedSeasonFacts)

fun decodeEpisodeDetails(body: String): EpisodeDetails =
    decode(body, EpisodeDetails.serializer(), JsonElement::withoutMalformedFacts)

// TMDB's facts are extras on a title the server reads from its own files: one of the wrong type, one that holds no
// words, or a rating outside 0 to 10, is left out rather than refusing the whole title, and a list keeps only its
// words.
private val wordFacts = setOf("description", "director", "creator", "studio", "still")
private val listFacts = setOf("cast", "genres")
private const val HIGHEST_RATING = 10.0

private fun JsonElement.withoutMalformedFacts(): JsonElement {
    if (this !is JsonObject) return this
    return JsonObject(mapValues { (name, value) -> wellFormedFact(name, value) })
}

private fun JsonElement.withoutMalformedShowFacts(): JsonElement {
    val cleaned = withoutMalformedFacts()
    if (cleaned !is JsonObject) return cleaned
    val seasons = cleaned["seasons"] as? JsonArray ?: return cleaned
    return JsonObject(cleaned + ("seasons" to JsonArray(seasons.map(JsonElement::withoutMalformedSeasonFacts))))
}

private fun JsonElement.withoutMalformedSeasonFacts(): JsonElement {
    if (this !is JsonObject) return this
    val episodes = this["episodes"] as? JsonArray ?: return this
    return JsonObject(this + ("episodes" to JsonArray(episodes.map(JsonElement::withoutMalformedFacts))))
}

private fun wellFormedFact(name: String, value: JsonElement): JsonElement = when (name) {
    in wordFacts -> value.takeIf { it.isWords() } ?: JsonNull
    in listFacts -> (value as? JsonArray)?.let { list -> JsonArray(list.filter { it.isWords() }) } ?: JsonNull
    "rating" -> value.takeIf { it.isRating() } ?: JsonNull
    else -> value
}

private fun JsonElement.isWords(): Boolean = this is JsonPrimitive && isString && content.isNotBlank()

private fun JsonElement.isRating(): Boolean {
    if (this !is JsonPrimitive || isString) return false
    val rating = doubleOrNull ?: return false
    return rating in 0.0..HIGHEST_RATING
}

fun encodePlayabilityRequest(request: PlayabilityRequest): String =
    Json.encodeToString(PlayabilityRequest.serializer(), request)

fun encodeUnconvertedPicturesRequest(request: UnconvertedPicturesRequest): String =
    Json.encodeToString(UnconvertedPicturesRequest.serializer(), request)

fun decodeUnconvertedPicturesAnswer(body: String): UnconvertedPicturesAnswer =
    decode(body, UnconvertedPicturesAnswer.serializer())

fun decodePlayabilityAnswer(body: String): PlayabilityAnswer {
    val answer = decode(body, PlayabilityAnswer.serializer())
    answer.versions.forEach { require(it.playableHere.isAsPublished()) { "a version's playability is not as the contract gives it" } }
    return answer
}

private val cannotPlayReasons = setOf("device-cannot-play", "server-picture-limit-not-met")
private val cannotPlayActions = setOf(Action.CHOOSE_ANOTHER.wire, Action.ASK_OPERATOR.wire)

// Playable with no reason, or not playable with a reason and an action the contract names.
private fun PlayableHere.isAsPublished(): Boolean {
    if (playable) return reason == null && action == null
    return reason in cannotPlayReasons && action in cannotPlayActions && renditions == null
}

fun decodeProfileList(body: String): ProfileList = decode(body, ProfileList.serializer())

fun decodeProfile(body: String): Profile = decode(body, Profile.serializer())

fun decodeLanguagePreferences(body: String): LanguagePreferences = decode(body, LanguagePreferences.serializer())

fun decodePlayback(body: String): Playback = decode(body, Playback.serializer())

fun decodePlaybackDelivery(body: String): PlaybackDelivery = decode(body, PlaybackDelivery.serializer())

fun decodeBitmapCueManifest(body: String): BitmapCueManifest = decode(body, BitmapCueManifest.serializer())

fun decodeTrackPicks(body: String): TrackPicks = decode(body, TrackPicks.serializer())

fun encodeTrackPicksRequest(request: TrackPicksRequest): String =
    Json.encodeToString(TrackPicksRequest.serializer(), request)

fun decodeTvSignIn(body: String): TvSignIn = decode(body, TvSignIn.serializer())

fun decodeTvSignInWaiting(body: String): TvSignInWaiting = decode(body, TvSignInWaiting.serializer())

fun decodeTvApproval(body: String): TvApproval = decode(body, TvApproval.serializer())

fun Refusal.nextAction(): Action = Action.entries.firstOrNull { it.wire == action } ?: Action.RETRY

private fun <T> decode(
    body: String,
    serializer: KSerializer<T>,
    clean: ((JsonElement) -> JsonElement)? = null,
): T {
    val element = Json.parseToJsonElement(body).withDeclaredNames(serializer.descriptor)
    return Json.decodeFromJsonElement(serializer, if (clean != null) clean(element) else element)
}

// Anything that does not name jellyscale is a foreign answer, to be judged by its HTTP status.
private fun jellyscaleAnswer(body: String, shape: SerialDescriptor): JsonObject {
    val answer = Json.parseToJsonElement(body).jsonObject.withDeclaredNames(shape).jsonObject
    require(answer["service"] == JsonPrimitive(service)) { "the answer is not from $service" }
    return answer
}

// The contract matches body field names in any capitals. This keeps only the model's fields, under
// the model's names. Two matches for one field are ambiguous, so neither is trusted.
@OptIn(ExperimentalSerializationApi::class)
private fun JsonElement.withDeclaredNames(shape: SerialDescriptor): JsonElement {
    // kotlinx.serialization reads a quoted "true" as a boolean, so reject it before decoding.
    if (this is JsonPrimitive && this !is JsonNull && shape.kind == PrimitiveKind.BOOLEAN) {
        require(!isString && (content == "true" || content == "false")) { "a boolean field is not a boolean" }
    }
    if (this is JsonArray && shape.kind == StructureKind.LIST) {
        return withDeclaredElementNames(shape.getElementDescriptor(0))
    }
    if (this !is JsonObject || shape.kind != StructureKind.CLASS) return this
    if (hasOnlyDeclaredNames(shape)) return this
    val declared = (0 until shape.elementsCount).mapNotNull { index ->
        val name = shape.getElementName(index)
        val matches = entries.filter { it.key.equals(name, ignoreCase = true) }
        require(matches.size <= 1) { "$name appears more than once in different capitals" }
        matches.firstOrNull()?.let { name to it.value.withDeclaredNames(shape.getElementDescriptor(index)) }
    }
    return JsonObject(declared.toMap())
}

@OptIn(ExperimentalSerializationApi::class)
private fun JsonArray.withDeclaredElementNames(elementShape: SerialDescriptor): JsonArray {
    var rebuilt: MutableList<JsonElement>? = null
    for (index in indices) {
        val item = this[index]
        val normalized = item.withDeclaredNames(elementShape)
        if (normalized !== item) {
            if (rebuilt == null) {
                rebuilt = ArrayList(size)
                for (prior in 0 until index) rebuilt.add(this[prior])
            }
            rebuilt.add(normalized)
        } else {
            rebuilt?.add(item)
        }
    }
    return if (rebuilt == null) this else JsonArray(rebuilt)
}

@OptIn(ExperimentalSerializationApi::class)
private fun JsonObject.hasOnlyDeclaredNames(shape: SerialDescriptor): Boolean {
    for ((key, value) in entries) {
        val index = shape.getElementIndex(key)
        if (index == CompositeDecoder.UNKNOWN_NAME) return false
        if (value.withDeclaredNames(shape.getElementDescriptor(index)) !== value) return false
    }
    return true
}
