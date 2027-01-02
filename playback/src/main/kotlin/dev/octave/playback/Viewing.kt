package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.Chosen
import dev.octave.contract.How
import dev.octave.contract.KeptChoice
import dev.octave.contract.Playback
import dev.octave.contract.SubtitleWishes
import dev.octave.contract.TrackDelivery
import dev.octave.session.ServerAddress

/** What the viewer asked to play. */
data class PlaybackTarget(
    val titleId: String,
    /** The version the viewer chose; null lets the server choose. */
    val versionId: String? = null,
    /** Where to start on the version's own clock: the viewer's place to resume, 0 to start over. */
    val startMs: Long? = null,
    /** The subtitle track picked earlier in this viewing, which every Play asks for until the viewer changes it. */
    val subtitleTrackId: String? = null,
    /** The viewer turned subtitles off earlier in this viewing: no Play asks for any until the viewer picks one. */
    val subtitlesOff: Boolean = false,
    /** The viewer picked [versionId] by hand, so a picture limit converts it and never swaps it. */
    val versionPicked: Boolean = false,
    /** The viewer asked earlier in this viewing to play without the picture limit. */
    val limitOff: Boolean = false,
)

/**
 * Where the player is now, taken from the player playing [link]. A sample from a player a new playback has
 * replaced is dropped by the session: its place is on the old playback's clock, not the new one's.
 */
data class PlayerPoint(
    /** On the player's own clock, as the player reports it; null while it does not know yet. */
    val positionMs: Long?,
    val paused: Boolean,
    /** The link the sample was taken from, as the player holds it; null while it is not known. It is secret. */
    val link: String? = null,
    /** Exact HLS `STABLE-RENDITION-ID` of the active audio rendition when playing separate-stream HLS. */
    val hlsRenditionId: String? = null,
) {
    override fun toString(): String = "PlayerPoint(positionMs=$positionMs, paused=$paused, link=[redacted])"
}

/** A clock that only moves forwards, such as the time since the device started. */
fun interface Clock {
    fun nowMs(): Long
}

/**
 * The link the player plays. It is secret: give [url] only to the player; never log, store, show or share it.
 * It carries no credential, and none is sent with it.
 */
class MediaLink internal constructor(val url: String) {
    override fun toString(): String = "MediaLink([redacted])"
}

/** A playback the server started: how it plays, and the link to play. */
class StartedPlayback internal constructor(
    val titleId: String,
    /** The version that plays. */
    val versionId: String,
    /** file or hls. */
    val delivery: String,
    /** The audio track that plays by the viewer's pick or [askedAudioLanguage]; null where the server chose. */
    val selectedAudioTrackId: String?,
    /** The subtitle track that shows by the viewer's pick or [askedSubtitleLanguage]; null for neither. */
    val selectedSubtitleTrackId: String?,
    /** Whether the viewer picked that subtitle track, rather than the profile's languages. */
    val subtitlePicked: Boolean,
    /** How the player shows that track; none for no track, and for one the answer delivers in no way the player takes. */
    val subtitle: PickedSubtitle?,
    /** The subtitle tracks delivered as timed pictures, which show on this playback without a new Play. */
    val pictures: List<PickedSubtitle.Pictures>,
    /** Whether Play was told that this device draws timed pictures, so that a picture track can be asked for on a stream. */
    val drawsPictures: Boolean,
    /** The language Play asked for the audio in, from the profile's languages; null where it asked for none. */
    val askedAudioLanguage: String?,
    /** The language Play asked for subtitles in, from the profile's languages; null where it asked for none. */
    val askedSubtitleLanguage: String?,
    /** What became of the subtitle wishes Play sent; null when none were sent or not answered. */
    val subtitleWishes: SubtitleWishes?,
    /** What Play did with the sound and subtitles kept for the film or show; null where it considered none. */
    val keptChoice: KeptChoice?,
    /** Why another version than the one asked for plays; null when the asked one does. */
    val chosen: Chosen?,
    val how: How,
    val audio: List<TrackDelivery>,
    val subtitles: List<TrackDelivery>,
    val lengthMs: Long,
    val mimeType: String,
    val link: MediaLink,
    /** Where the player starts, on its own clock. */
    val playerStartMs: Long,
    internal val playerClock: PlayerClock,
    /** The picture limit Play was asked under; null for none. */
    val limit: PictureLimit?,
) {
    override fun toString(): String = "StartedPlayback(titleId=$titleId, versionId=$versionId)"
}

/** Where the viewing is. */
sealed interface PlaybackState {
    /** Play is asked; nothing plays yet. */
    data object Starting : PlaybackState

    /** Load [playback] into the player, paused when [startPaused]. A new one replaces the one before it. */
    data class Playing(val playback: StartedPlayback, val startPaused: Boolean) : PlaybackState

    /**
     * The server ended the playback while the film played, or the app did to make room for a new audio or subtitle
     * pick at the account's limit, and Play is asked again from where the viewer is. The player plays on what it has
     * until a new [Playing] replaces it; which track plays is not known meanwhile.
     */
    data object Restarting : PlaybackState

    /**
     * The audio track picked now can't be had: the server can't send it, or no usable answer brought the stream asked
     * for a sound the file playing holds. What plays goes on, with the server's own choice.
     */
    data class AudioRefused(val trackId: String) : PlaybackState

    /**
     * The server didn't play the subtitle track picked now, for whatever reason. What plays goes on; the pick is
     * dropped, so the player shows no subtitles and no later Play asks for any. [unavailable]: the server said it
     * can't deliver this very track, so asking again in this play is no use.
     */
    data class SubtitlesRefused(val trackId: String, val unavailable: Boolean) : PlaybackState

    /** The signs [trackId], which show by themselves, weren't played: the film plays without them. */
    data class SignsNotShown(val trackId: String, val unavailable: Boolean) : PlaybackState

    /** What shows by itself changed with no new playback: [signs], or nothing. */
    data class SignsChanged(val signs: PickedSubtitle?) : PlaybackState

    /**
     * A new playback is ready to replace the player showing: after a subtitle pick that asked a Play, or after an audio
     * pick or an ended playback whose new subtitle is a text file. Take it at once with [PlaybackSession.takeOver],
     * which starts it where the film is then. Its subtitle is read beside the film.
     */
    data class SubtitlesReady(val playback: StartedPlayback) : PlaybackState

    /**
     * The server warns the conversion may stop soon ([coming]), or no longer does. Nothing pauses and what plays goes
     * on; it is told only when it begins or ends. [alreadySaid] marks a warning back with no report having come without
     * it in between, as after a new playback replaced the one it was about.
     */
    data class EndsSoon(val coming: Boolean, val alreadySaid: Boolean = false) : PlaybackState

    /**
     * The conversion fell behind the film and the playback ended. [retry][PlaybackSession.retry] plays again from
     * [placeMs], the place on the version's clock where the film stopped.
     */
    data class ConversionStopped(val placeMs: Long) : PlaybackState

    /**
     * The film's file changed while it was playing and the playback ended. [retry][PlaybackSession.retry] plays again
     * from [placeMs], the place on the version's clock where the film stopped.
     */
    data class FilmChanged(val placeMs: Long) : PlaybackState

    /** The server refused, and says what this app may do about it. */
    data class Refused(val reason: String, val action: Action) : PlaybackState

    /**
     * The film can't play within the viewer's picture limit. [largerPicked]: a version the viewer holds the film to
     * is larger than it. [playWithoutLimit][PlaybackSession.playWithoutLimit] then [retry][PlaybackSession.retry] plays
     * it anyway.
     */
    data class LimitNotMet(val limit: PictureLimit, val largerPicked: Boolean) : PlaybackState

    /** The server started a playback in a delivery this release does not know. The playback has been ended. */
    data object UnknownDelivery : PlaybackState

    /** The server answered as something else, or not at all, or the player could not go on. */
    data object Failed : PlaybackState

    /**
     * The player's decoder failed on the picture of [versionId], sent as [picture] (the contract's `how.picture.sent`),
     * and the server says the playback was live. The playback has been ended. When [transform] names a client-side
     * Dolby Vision transformation, only that transformation failed, not the file itself.
     */
    data class PictureFailed(val versionId: String, val picture: String, val transform: String? = null) : PlaybackState

    /**
     * The server delivers the playing film another way, as after it moved it to another stream: these are the version,
     * how it is sent, the sound, and the subtitle (when the viewer has not picked or turned subtitles off) now. What
     * plays is the same playback.
     */
    data class DeliveryChanged(
        val versionId: String,
        val how: How,
        val selectedAudioTrackId: String?,
        val selectedSubtitleTrackId: String? = null,
        val subtitleWishes: SubtitleWishes? = null,
        val subtitle: PickedSubtitle? = null,
    ) : PlaybackState
}

// The link is a path on the server's own address, inside one playback's folder; anything else is never played.
// A file delivery names the film file; an hls delivery names the multivariant playlist.
private val streamPath = Regex("""^/api/stream/[A-Za-z0-9]+/playbacks/[A-Za-z0-9_-]{43}/(film\.[A-Za-z0-9]+|main\.m3u8)$""")

internal fun mediaLinkOf(link: String, server: ServerAddress): MediaLink? {
    val address = server.url
    val resolved = address.resolve(link) ?: return null
    val sameOrigin = resolved.scheme == address.scheme && resolved.host == address.host && resolved.port == address.port
    if (!sameOrigin) return null
    if (resolved.encodedUsername.isNotEmpty() || resolved.encodedPassword.isNotEmpty()) return null
    if (resolved.encodedQuery != null || resolved.encodedFragment != null) return null
    if (!streamPath.matches(resolved.encodedPath)) return null
    return MediaLink(resolved.toString())
}

// The player's zero sits at the file's start for a file, and at streamStartMs for hls (the contract's clock
// fields); a start before that zero is the player's position 0. Unverified for a file whose clock does not start
// at 0: no such file has been played on Android yet.
// `subtitleTrackId`: the subtitle it shows, the one it was asked with unless the viewer turned it off or picked
// another since.
internal fun startedPlayback(
    playback: Playback,
    link: MediaLink,
    server: ServerAddress,
    asked: AskedTracks,
    subtitlePicked: Boolean,
    drawsPictures: Boolean,
    startMs: Long = playback.startMs.toLong(),
    subtitleTrackId: String? = playback.selectedSubtitleTrackId,
    limit: PictureLimit? = null,
    chosen: Chosen? = playback.chosen,
) = StartedPlayback(
    titleId = playback.titleId,
    versionId = playback.versionId,
    delivery = playback.delivery,
    selectedAudioTrackId = playback.selectedAudioTrackId,
    selectedSubtitleTrackId = subtitleTrackId,
    subtitlePicked = subtitlePicked,
    subtitle = pickedSubtitleOf(playback, server, link, subtitleTrackId),
    pictures = picturesOf(playback, server, link),
    drawsPictures = drawsPictures,
    askedAudioLanguage = asked.audioLanguage,
    askedSubtitleLanguage = asked.subtitleLanguage,
    subtitleWishes = playback.subtitleWishes,
    keptChoice = playback.keptChoice,
    chosen = chosen,
    how = playback.how,
    audio = playback.audio,
    subtitles = playback.subtitles,
    lengthMs = playback.lengthMs.toLong(),
    mimeType = playback.mimeType,
    link = link,
    playerStartMs = playerClockOf(playback).at(startMs),
    playerClock = playerClockOf(playback),
    limit = limit,
)

/** The player's clock beside the version's, whose place [zeroMs] is the player's position 0. */
internal class PlayerClock(private val zeroMs: Long, private val filmStartMs: Long) {
    // From the film's own start it is 0 even where the file's clock starts late, so that a film from its beginning isn't
    // taken for one resumed partway.
    fun at(versionMs: Long): Long = if (versionMs <= filmStartMs) 0L else maxOf(0L, versionMs - zeroMs)
}

private fun playerClockOf(playback: Playback): PlayerClock {
    val zeroMs = playerZeroMs(playback)
    return PlayerClock(zeroMs, if (playback.delivery == "file") playback.fileStartMs.toLong() else zeroMs)
}

// Where the player's position 0 sits on the version's clock. Media3 counts an MPEG-TS file from its first picture, and
// opens any other file at the file's own clock.
internal fun playerZeroMs(playback: Playback): Long = when {
    playback.delivery == "hls" -> playback.streamStartMs?.toLong() ?: 0L
    playback.mimeType == "video/mp2t" -> playback.fileStartMs.toLong()
    else -> 0L
}

// The playback's link at the server's address, of the kind its delivery names: a file delivery's names the film file,
// an hls delivery's the playlist. None for any other link, which this library can't take.
internal fun linkOf(playback: Playback, server: ServerAddress): MediaLink? {
    val link = mediaLinkOf(playback.link, server) ?: return null
    val fileName = link.url.substringAfterLast('/')
    val kindMatches = when (playback.delivery) {
        "file" -> fileName.startsWith("film.")
        "hls" -> fileName == "main.m3u8"
        else -> false
    }
    return link.takeIf { kindMatches }
}
