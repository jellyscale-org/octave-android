package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.PlayableVersion
import dev.octave.contract.Rendition
import dev.octave.contract.DeliveredPicture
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

internal const val machinesTooSlow = "machines-too-slow"
internal const val machinesBusy = "machines-busy"
internal const val renditionUnavailable = "rendition-unavailable"

private val tryNextLimitRefusals = setOf(
    machinesTooSlow,
    machinesBusy,
    dataCapNotMet,
    renditionUnavailable,
)

internal fun triesNextUnderLimit(answer: StartAnswer): Boolean =
    answer is StartAnswer.Refused && answer.reason in tryNextLimitRefusals

// What a Play under a limit names; neither leaves the choice to the server.
internal data class Named(val versionId: String? = null, val renditionId: String? = null)

// What a Play held to the limit: the versions as they play here, and the one the viewer holds the film to.
internal class Limited(val limit: PictureLimit, val versions: List<PlayableVersion>, val held: String?) {
    // The version the server played instead of the one asked for.
    var fellBackTo: String? = null
}

// The versions in scope for this Play: a pinned or hand-picked version alone, or every version playable here.
internal fun Limited.pool(signsVersion: String?): List<PlayableVersion> {
    val pinned = signsVersion ?: held
    if (pinned != null) return versions.filter { it.id == pinned }
    return versions.filter { it.playableHere.playable }
}

// What to ask, in order, so that nothing larger than the limit plays; empty where no rendition fits.
internal fun Limited.candidates(signsVersion: String?): List<Named> {
    val pinned = signsVersion ?: held
    if (pinned != null) return candidatesHeld(pinned)
    val here = versions.filter { it.playableHere.playable }
    val within = here.filter { version -> version.filmSize()?.let { limit.holds(it.width, it.height) } == true }
    // A picture of no known size is left to the server, and what it answers is checked.
    if (here.isEmpty() || (within.isEmpty() && here.any { it.filmSize() == null })) return listOf(Named())
    val renditions = limit.renditionsIn(here).map { Named(renditionId = it) }
    if (within.isNotEmpty()) return listOf(Named(versionId = within.maxWith(bestFirst).id)) + renditions
    return renditions
}

// A version the film is held to is converted where it is too large, never swapped.
private fun Limited.candidatesHeld(versionId: String): List<Named> {
    val version = versions.find { it.id == versionId } ?: return listOf(Named(versionId))
    val size = version.filmSize() ?: return listOf(Named(versionId))
    val renditions = limit.renditionsIn(listOf(version)).map { Named(versionId, it) }
    if (limit.holds(size.width, size.height)) return listOf(Named(versionId)) + renditions
    return renditions
}

// Re-encoded pictures within this limit, in the order to try: this limit's size HDR first (where listed) then SDR,
// then each smaller size in SDR, largest first. Each rendition id appears at most once.
internal fun PictureLimit.renditionsIn(versions: List<PlayableVersion>): List<String> {
    val reEncoded = versions
        .flatMap { it.playableHere.renditions.orEmpty() }
        .filter { it.picture.sent == "re-encoded" && it.delivery in listOf("file", "hls") }
    val atSize = reEncoded.filter { isOfThisSize(it) }
    val chosen = buildList {
        atSize.firstOrNull { it.picture.shown != "sdr" }?.let { add(it.id) }
        atSize.firstOrNull { it.picture.shown == "sdr" }?.let { add(it.id) }
        for (smaller in PictureLimit.entries.drop(ordinal + 1)) {
            reEncoded.firstOrNull { smaller.isOfThisSize(it) && it.picture.shown == "sdr" }?.let { add(it.id) }
        }
    }
    return chosen.distinct()
}

// When no picture within the limit can be made: offer the limit's own screen if the film would play without the
// limit and without converting; otherwise busy if any answer was busy, else too slow.
internal fun Limited.finalRefusal(pool: List<PlayableVersion>, anyBusy: Boolean): StartAnswer.Refused {
    if (wouldPlayWithoutConverting(pool)) return StartAnswer.Refused(dataCapNotMet, Action.CHOOSE_ANOTHER)
    if (anyBusy) return StartAnswer.Refused(machinesBusy, Action.RETRY)
    return StartAnswer.Refused(machinesTooSlow, Action.CHOOSE_ANOTHER)
}

private fun wouldPlayWithoutConverting(pool: List<PlayableVersion>): Boolean =
    pool.any { version ->
        version.playableHere.playable &&
            version.playableHere.renditions.orEmpty().any { rendition ->
                rendition.picture.sent == "as-it-is" && rendition.delivery in listOf("file", "hls")
            }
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

private fun DeliveredPicture.filmSize(): Size? {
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
