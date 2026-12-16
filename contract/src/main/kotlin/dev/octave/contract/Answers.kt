package dev.octave.contract

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

fun decodeMe(body: String): Me = Json.decodeFromJsonElement(Me.serializer(), Json.parseToJsonElement(body).withDeclaredNames(Me.serializer().descriptor))

fun decodeDevice(body: String): Device = Json.decodeFromJsonElement(Device.serializer(), Json.parseToJsonElement(body).withDeclaredNames(Device.serializer().descriptor))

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

fun decodeWebDevice(body: String): WebDevice = Json.decodeFromJsonElement(WebDevice.serializer(), Json.parseToJsonElement(body).withDeclaredNames(WebDevice.serializer().descriptor))

fun decodeFilmList(body: String): FilmList = Json.decodeFromJsonElement(FilmList.serializer(), Json.parseToJsonElement(body).withDeclaredNames(FilmList.serializer().descriptor))

fun decodeShowList(body: String): ShowList = Json.decodeFromJsonElement(ShowList.serializer(), Json.parseToJsonElement(body).withDeclaredNames(ShowList.serializer().descriptor))

fun decodeLetterList(body: String): LetterList = Json.decodeFromJsonElement(LetterList.serializer(), Json.parseToJsonElement(body).withDeclaredNames(LetterList.serializer().descriptor))

fun decodeContinueWatching(body: String): ContinueWatching = Json.decodeFromJsonElement(ContinueWatching.serializer(), Json.parseToJsonElement(body).withDeclaredNames(ContinueWatching.serializer().descriptor))

fun decodeFilmDetails(body: String): FilmDetails = Json.decodeFromJsonElement(FilmDetails.serializer(), Json.parseToJsonElement(body).withDeclaredNames(FilmDetails.serializer().descriptor))

fun decodeShowDetails(body: String): ShowDetails = Json.decodeFromJsonElement(ShowDetails.serializer(), Json.parseToJsonElement(body).withDeclaredNames(ShowDetails.serializer().descriptor))

fun decodeSeasonDetails(body: String): SeasonDetails = Json.decodeFromJsonElement(SeasonDetails.serializer(), Json.parseToJsonElement(body).withDeclaredNames(SeasonDetails.serializer().descriptor))

fun decodeEpisodeDetails(body: String): EpisodeDetails = Json.decodeFromJsonElement(EpisodeDetails.serializer(), Json.parseToJsonElement(body).withDeclaredNames(EpisodeDetails.serializer().descriptor))

fun decodePlayback(body: String): Playback = Json.decodeFromJsonElement(Playback.serializer(), Json.parseToJsonElement(body).withDeclaredNames(Playback.serializer().descriptor))

fun decodeTvSignIn(body: String): TvSignIn = Json.decodeFromJsonElement(TvSignIn.serializer(), Json.parseToJsonElement(body).withDeclaredNames(TvSignIn.serializer().descriptor))

fun decodeTvSignInWaiting(body: String): TvSignInWaiting = Json.decodeFromJsonElement(TvSignInWaiting.serializer(), Json.parseToJsonElement(body).withDeclaredNames(TvSignInWaiting.serializer().descriptor))

fun decodeTvApproval(body: String): TvApproval = Json.decodeFromJsonElement(TvApproval.serializer(), Json.parseToJsonElement(body).withDeclaredNames(TvApproval.serializer().descriptor))

fun Refusal.nextAction(): Action = Action.entries.firstOrNull { it.wire == action } ?: Action.RETRY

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
    if (this is JsonPrimitive && shape.kind == PrimitiveKind.BOOLEAN) {
        require(!isString && (content == "true" || content == "false")) { "a boolean field is not a boolean" }
    }
    if (this is JsonArray && shape.kind == StructureKind.LIST) {
        return JsonArray(map { it.withDeclaredNames(shape.getElementDescriptor(0)) })
    }
    if (this !is JsonObject || shape.kind != StructureKind.CLASS) return this
    val declared = (0 until shape.elementsCount).mapNotNull { index ->
        val name = shape.getElementName(index)
        val matches = entries.filter { it.key.equals(name, ignoreCase = true) }
        require(matches.size <= 1) { "$name appears more than once in different capitals" }
        matches.firstOrNull()?.let { name to it.value.withDeclaredNames(shape.getElementDescriptor(index)) }
    }
    return JsonObject(declared.toMap())
}
