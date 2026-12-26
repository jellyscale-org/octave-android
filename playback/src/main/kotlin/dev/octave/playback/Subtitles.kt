package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.contract.Playback
import dev.octave.session.ServerAddress

/** The subtitle a playback carries for the viewer's pick, as the player shows it. */
sealed interface PickedSubtitle {
    val trackId: String

    /** In the file playing, at [fileOrder] among the file's subtitle tracks. */
    data class InFile(override val trackId: String, val fileOrder: Int) : PickedSubtitle

    /**
     * Text at [link], outside the file or stream. The link is secret, as the media link is. Its cues count from the
     * file's start: [shiftMs] places them on the player's clock.
     */
    class Text(override val trackId: String, val link: MediaLink, val shiftMs: Long) : PickedSubtitle {
        override fun toString(): String = "Text(trackId=$trackId, link=[redacted], shiftMs=$shiftMs)"
    }

    /**
     * Timed pictures outside the file or stream, delivered in parts: [manifest] lists the cues, and [packOf] names the
     * pictures of one part. The links are secret, as the media link is. The cues count from the file's start:
     * [shiftMs] places them on the player's clock.
     */
    class Pictures(override val trackId: String, val manifest: MediaLink, val shiftMs: Long) : PickedSubtitle {
        fun packOf(window: Int): MediaLink = MediaLink("${manifest.url.substringBeforeLast('/')}/windows/$window.pack")

        override fun toString(): String = "Pictures(trackId=$trackId, manifest=[redacted], shiftMs=$shiftMs)"
    }
}

// The subtitle the answer carries for the pick, where the player can take it: in a file it plays, or as text or timed
// pictures in the playback's own folder on the server's origin. None for no pick, and for a pick the answer delivers no other way.
// [trackId]: the pick, the answer's own unless the viewer has picked again since it was asked.
internal fun pickedSubtitleOf(
    playback: Playback,
    server: ServerAddress,
    media: MediaLink,
    trackId: String? = playback.selectedSubtitleTrackId,
): PickedSubtitle? {
    if (trackId == null) return null
    val delivery = playback.subtitles.firstOrNull { it.trackId == trackId } ?: return null
    return when (delivery.delivery) {
        "in-file" -> delivery.fileOrder?.takeIf { playback.delivery == "file" }?.let { PickedSubtitle.InFile(trackId, it) }
        "webvtt" -> delivery.link?.let { subtitleLinkOf(it, server, media, "selected.vtt") }?.let { link ->
            PickedSubtitle.Text(trackId, link, cueZeroMs(playback))
        }
        "bitmap-cues" -> delivery.link?.let { subtitleLinkOf(it, server, media, "$trackId/bitmap/manifest.json") }?.let { link ->
            PickedSubtitle.Pictures(trackId, link, cueZeroMs(playback))
        }
        else -> null
    }
}

// Whether the statement says the device draws timed pictures from a link.
internal fun drawsPictures(device: DeviceStatement): Boolean = "bitmap-cues-png" in device.subtitles?.externalBitmap.orEmpty()

// Every subtitle the answer delivers as timed pictures: the one picked, and those to switch to with no new Play.
internal fun picturesOf(playback: Playback, server: ServerAddress, media: MediaLink): List<PickedSubtitle.Pictures> =
    playback.subtitles.mapNotNull { pickedSubtitleOf(playback, server, media, it.trackId) as? PickedSubtitle.Pictures }

// Cue zero is the file's start on the version's clock; this is where that is on the player's.
private fun cueZeroMs(playback: Playback): Long = playback.fileStartMs - playerZeroMs(playback)

// The link, if it names [file] among the subtitles in its playback's own folder, beside the film or playlist the media
// link names.
private fun subtitleLinkOf(link: String, server: ServerAddress, media: MediaLink, file: String): MediaLink? {
    val address = server.url
    val resolved = address.resolve(link) ?: return null
    val sameOrigin = resolved.scheme == address.scheme && resolved.host == address.host && resolved.port == address.port
    if (!sameOrigin) return null
    if (resolved.encodedUsername.isNotEmpty() || resolved.encodedPassword.isNotEmpty()) return null
    if (resolved.encodedQuery != null || resolved.encodedFragment != null) return null
    val mediaFolder = address.resolve(media.url)?.encodedPath?.substringBeforeLast('/') ?: return null
    if (resolved.encodedPath != "$mediaFolder/subtitles/$file") return null
    return MediaLink(resolved.toString())
}

// A new playback whose subtitle is a text file, with its link, before it replaces the player showing `shown`: the
// playback playing, or one the server just ended. `onlySubtitles`: it was asked for the subtitle pick alone, so the
// one playing goes on without it. `answeredAtMs`: when Play answered, from which its reports are due.
internal class Waiting(
    val playback: Playback,
    val link: MediaLink,
    val trackId: String,
    val shown: Playback,
    val onlySubtitles: Boolean,
    val answeredAtMs: Long,
)
