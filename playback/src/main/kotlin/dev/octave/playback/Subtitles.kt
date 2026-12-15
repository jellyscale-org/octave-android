package dev.octave.playback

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
}

// The selected subtitle's text sits in its playback's own folder, beside the film or playlist the media link names.
private val subtitlePath = Regex("""^(/api/stream/[A-Za-z0-9]+/playbacks/[A-Za-z0-9_-]{43}/)subtitles/selected\.vtt$""")

// The subtitle the answer carries for the pick, where the player can take it: in a file it plays, or as text in the
// playback's own folder on the server's origin. None for no pick, and for a pick the answer delivers no other way.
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
        "webvtt" -> delivery.link?.let { subtitleLinkOf(it, server, media) }?.let { link ->
            // Cue zero is the file's start on the version's clock.
            PickedSubtitle.Text(trackId, link, playback.fileStartMs - playerZeroMs(playback))
        }
        else -> null
    }
}

private fun subtitleLinkOf(link: String, server: ServerAddress, media: MediaLink): MediaLink? {
    val address = server.url
    val resolved = address.resolve(link) ?: return null
    val sameOrigin = resolved.scheme == address.scheme && resolved.host == address.host && resolved.port == address.port
    if (!sameOrigin) return null
    if (resolved.encodedUsername.isNotEmpty() || resolved.encodedPassword.isNotEmpty()) return null
    if (resolved.encodedQuery != null || resolved.encodedFragment != null) return null
    val folder = subtitlePath.matchEntire(resolved.encodedPath)?.groupValues?.get(1) ?: return null
    val mediaFolder = address.resolve(media.url)?.encodedPath?.substringBeforeLast('/')?.plus('/')
    if (folder != mediaFolder) return null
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
