package dev.octave.playback

import dev.octave.contract.PlayableVersion
import dev.octave.contract.Rendition
import dev.octave.contract.RenditionPicture
import dev.octave.contract.decodeIdentity
import dev.octave.contract.decodePlayabilityAnswer

/**
 * The viewer's limit on the picture, largest first: the box it must fit, and the cap that holds a re-encode of that
 * box as jellyscale counts it (6 bits a pixel a second, stereo sound at 192 kbit/s, and a quarter's headroom).
 */
enum class PictureLimit(val width: Int, val height: Int, val maxBitrate: Long) {
    UpTo1080(1920, 1080, 15_792_000),
    UpTo720(1280, 720, 7_152_000),
    UpTo540(960, 540, 4_128_000),
    UpTo360(640, 360, 1_968_000),
    UpTo240(426, 240, 1_006_800),
    ;

    fun holds(width: Int, height: Int): Boolean = width <= this.width && height <= this.height
}

// What a Play under a limit names; neither leaves the choice to the server.
internal data class Named(val versionId: String? = null, val renditionId: String? = null)

// What a Play held to the limit: the versions as they play here, and the one the viewer holds the film to.
internal class Limited(val limit: PictureLimit, val versions: List<PlayableVersion>, val held: String?) {
    // The version the server played instead of the one asked for.
    var fellBackTo: String? = null
}

// What to name so that nothing larger than the limit plays; null where the limit can't be met.
internal fun Limited.named(): Named? {
    if (held != null) return namedHeld(held)
    val here = versions.filter { it.playableHere.playable }
    val within = here.filter { version -> version.filmSize()?.let { limit.holds(it.width, it.height) } == true }
    if (within.isNotEmpty()) return Named(versionId = within.maxWith(bestFirst).id)
    // A picture of no known size is left to the server, and what it answers is checked.
    if (here.isEmpty() || here.any { it.filmSize() == null }) return Named()
    return limit.renditionIn(here)?.let { Named(renditionId = it) }
}

// A version the viewer holds the film to is converted where it is too large, never swapped.
private fun Limited.namedHeld(versionId: String): Named? {
    val version = versions.find { it.id == versionId } ?: return Named(versionId)
    val size = version.filmSize() ?: return Named(versionId)
    if (limit.holds(size.width, size.height)) return Named(versionId)
    return limit.renditionIn(listOf(version))?.let { Named(versionId, it) }
}

// The re-encoded picture of this limit's size, an HDR one where listed: the server lists HDR only where the device
// shows it.
internal fun PictureLimit.renditionIn(versions: List<PlayableVersion>): String? {
    val ofSize = versions.flatMap { it.playableHere.renditions.orEmpty() }.filter { isOfThisSize(it) }
    val chosen = ofSize.firstOrNull { it.picture.shown != "sdr" } ?: ofSize.firstOrNull()
    return chosen?.id
}

// In this limit's box and not in the next smaller one, so a film of any shape counts at one size.
private fun PictureLimit.isOfThisSize(rendition: Rendition): Boolean {
    val picture = rendition.picture
    if (picture.sent != "re-encoded" || rendition.delivery !in listOf("file", "hls")) return false
    val smaller = PictureLimit.entries.getOrNull(ordinal + 1)
    return holds(picture.width, picture.height) && smaller?.holds(picture.width, picture.height) != true
}

internal fun Limited.notMet(): PlaybackState.LimitNotMet {
    val heldSize = versions.find { it.id == held }?.filmSize()
    val fellBackSize = versions.find { it.id == fellBackTo }?.filmSize()
    val size = fellBackSize ?: heldSize ?: versions.filter { it.playableHere.playable }.maxWithOrNull(bestFirst)?.filmSize()
    val largerPicked = heldSize != null && !limit.holds(heldSize.width, heldSize.height)
    return PlaybackState.LimitNotMet(limit, largerPicked, size?.width)
}

private data class Size(val width: Int, val height: Int)

private fun PlayableVersion.filmSize(): Size? =
    playableHere.renditions.orEmpty().firstNotNullOfOrNull { it.picture.filmSize() }

private fun RenditionPicture.filmSize(): Size? {
    if (sent == "as-it-is") return Size(width, height)
    return Size(filmWidth ?: return null, filmHeight ?: return null)
}

// HDR before SDR where this device shows it, then the larger picture; ties keep the server's order.
private val bestFirst = compareBy<PlayableVersion> { version ->
    version.playableHere.renditions.orEmpty().any { it.picture.shown != "sdr" }
}.thenBy { version -> version.filmSize()?.let { it.width * it.height } ?: 0 }

// Null where the server didn't say how the versions play.
internal fun playableVersions(answer: ServerAnswer): List<PlayableVersion>? {
    if (answer !is ServerAnswer.Answer || answer.status != 200) return null
    return runCatching { decodePlayabilityAnswer(answer.body).versions }.getOrNull()
}

// The smallest cap the server says it holds, 0 where it names none, or null where it didn't answer.
internal fun smallestCapOf(answer: ServerAnswer): Long? {
    if (answer !is ServerAnswer.Answer || answer.status != 200) return null
    val identity = runCatching { decodeIdentity(answer.body) }.getOrNull() ?: return null
    val minimums = identity.versions.find { it.version == "v1" }?.minimums
    return minimums?.get("startPlayback")?.get("maxBitrate") ?: 0
}
