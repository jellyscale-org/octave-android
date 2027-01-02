package dev.octave.player

import android.view.SurfaceView
import android.view.ViewGroup

/**
 * Plays one media link at a time. It knows nothing of accounts or titles and calls no API.
 * Call everything, [release] included, on the main thread.
 */
interface VideoPlayer {
    val state: PlayerState

    /** Hears every change of [state]. */
    fun setListener(listener: ((PlayerState) -> Unit)?)

    /** Shows the picture on [view], or nowhere. The caller sizes it to [PlayerState.pictureAspectRatio]. */
    fun show(view: SurfaceView?)

    /**
     * Draws subtitles in [container], or nowhere. The caller lays it exactly over the picture.
     */
    fun showSubtitles(container: ViewGroup?)

    /** Hears where drawn text subtitle lines sit on the picture, in shares of its width and height; empty when none show. */
    fun setSubtitleTextBoundsListener(listener: ((List<SubtitleTextBounds>) -> Unit)?)

    /**
     * Subtitle pictures for the media loaded, drawn while [SubtitleChoice.Pictures] is chosen; [load] forgets them. They
     * never hold the film up: one handed in late shows for what is left of its time.
     */
    fun setSubtitlePictures(pictures: SubtitlePictures?)

    /** Text subtitles for the media loaded, drawn while [SubtitleChoice.Text] is chosen, as the pictures are. */
    fun setSubtitleText(text: SubtitleText?)

    /** Applies at once, and to later loads. */
    fun setSubtitleLook(look: SubtitleLook)

    /**
     * Something covers this share of the picture's height, from its foot. Subtitle lines end above it, as they would at
     * the foot of a picture that tall; one placed higher stays where it is, as do pictures of text and every line of a
     * styled track. 0 until set. Applies at once, and to later loads.
     */
    fun setSubtitlesCovered(share: Float)

    /** Plays the sound track with this [AudioTrack.id]. An id the media does not offer leaves the player's own pick. */
    fun selectAudio(id: String)

    fun selectSubtitles(choice: SubtitleChoice)

    /**
     * 1 is normal; the pitch stays. Kept across loads until this player is released. Sound passed through to a
     * sound system is decoded here at other speeds, and passed through again at normal speed. Where it cannot be,
     * the speed stays normal until the sound changes: see [PlayerState.speedUnavailable]. A speed or sound track
     * asked for while the sound is switching applies once that switch ends, and is dropped if it fails.
     */
    fun setSpeed(speed: Float)

    /** Replaces whatever was playing and starts playing. */
    fun load(media: Media)

    fun play()

    fun pause()

    fun seekTo(positionMs: Long)

    fun positionMs(): Long

    /** Whether the sound the film was loaded with may still turn out not to play here: until it has played a while. */
    fun soundOnTrial(): Boolean

    /** How far the film is loaded, on the same clock as [positionMs]; 0 once released. */
    fun bufferedMs(): Long

    /** Ends this player; it cannot be used again. */
    fun release()
}

/**
 * [link] is an `http`, `https` or `file` address. It is secret: never log, cache, save or show it.
 * The caller decides which servers may be reached, and over plain HTTP.
 * [audioId] and [subtitles] are the viewer's choices to start with; without them the player picks.
 * [matchFrameRate] is the viewer's choice to let the TV change its display mode to the film's frame rate even where
 * that blanks the screen, the film waiting for it. Only Android 11 and before heed it; from Android 12 the system's
 * own "match content frame rate" setting decides.
 * [notSentAsIs] are the sound formats the player decodes however the sound output answers; the others pass to it as
 * they are where it takes them. With [onlyReported], the viewer chose which formats to send, and a format the sound
 * output does not report is decoded too, rather than sent as the DTS core Media3 would fall back to.
 */
class Media(
    val link: String,
    val startPositionMs: Long = 0,
    val audioId: String? = null,
    val subtitles: SubtitleChoice = SubtitleChoice.Automatic,
    val matchFrameRate: Boolean = false,
    val notSentAsIs: Set<SoundFormat> = DECODED_UNLESS_CHOSEN,
    val onlyReported: Boolean = false,
    val dolbyVisionProfile7Mode: DolbyVisionProfile7Mode = DolbyVisionProfile7Mode.OFF,
    /** Primary-first HLS `STABLE-RENDITION-ID` values for the server's chosen audio track on separate-stream HLS. */
    val audioRenditionIds: List<String> = emptyList(),
) {
    init {
        require(startPositionMs >= 0)
    }

    override fun toString(): String = "Media([redacted])"
}

/**
 * Where a drawn text subtitle cue sits on the picture, in shares of its width and height from its top-left.
 * [top] may be below 0 when tall lines run off the picture's top.
 */
data class SubtitleTextBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

data class PlayerState(
    val phase: PlayerPhase = PlayerPhase.IDLE,
    /** Whether it plays when it can; false while paused. */
    val playWhenReady: Boolean = false,
    val firstFrameShown: Boolean = false,
    /** Null until known. */
    val durationMs: Long? = null,
    /** Width over height of the picture as it should look. Null until known. */
    val pictureAspectRatio: Float? = null,
    /** Set only in [PlayerPhase.FAILED]. */
    val failure: PlayerFailure? = null,
    /** The [failure] was the sound's, so the film may play with another sound track. */
    val soundFailed: Boolean = false,
    /** Held back although not paused, as while another app has the audio focus for a moment. */
    val suppressed: Boolean = false,
    /**
     * Paused by the player itself while meant to play, because the sound output went away, as when a sound system is
     * switched off, or another app took the sound for good. False again once asked to play or pause.
     */
    val pausedForSound: Boolean = false,
    /** Empty until known. */
    val audioTracks: List<AudioTrack> = emptyList(),
    val subtitleTracks: List<SubtitleTrack> = emptyList(),
    /** Whether the media's tracks have been read: until then the lists above are empty because nothing is known, not because there are none. */
    val tracksKnown: Boolean = false,
    val speed: Float = 1f,
    /** Null until a picture plays. */
    val picture: PictureFacts? = null,
    /** Set when a Profile 7 -> 8.1 conversion fell back to HDR10 in the same file; survives until the next load. */
    val dolbyVisionFallback: DolbyVisionConversionFacts? = null,
    /** Whether the display reported, as the media was loaded, that it can show HDR in any format. */
    val screenShowsHdr: Boolean = false,
    /** The TV is taking the film's frame rate, for which it may go black; the film opens once it has. */
    val tvTakesRate: Boolean = false,
    /** Null until sound plays. */
    val sound: SoundFacts? = null,
    /** Why the speed stays normal for the sound playing; null while it can change. */
    val speedUnavailable: SpeedUnavailable? = null,
    /** The sound passes to a sound system at normal speed; at other speeds it is decoded here, losing Dolby Atmos and DTS. */
    val speedLosesSurround: Boolean = false,
    /** A chosen sound or subtitle track, or a change of speed that changes the sound output, is still being applied. */
    val switchingTrack: Boolean = false,
    /** The last such change failed; the track and speed from before it play on. */
    val trackSwitchFailed: Boolean = false,
    /** The sound track switched to that couldn't play, and was left for the one before; null once another is asked for. */
    val failedAudioId: String? = null,
    /** Counts the changes of the sound output, as when a sound system is switched on or off, so a caller can read it again. */
    val soundOutputChanges: Int = 0,
    /** Still fetching the media, waiting to ask again after an error included. */
    val loading: Boolean = false,
    /** What the last load that failed showed, since the film could last play and no load has completed since; null if nothing. */
    val loadTrouble: LoadTrouble? = null,
) {
    /** Whether the media is moving now. */
    val isPlaying get() = phase == PlayerPhase.READY && playWhenReady && !suppressed

    val speedChangeable get() = speedUnavailable == null
}

/** Why the speed stays normal. Each applies only while the sound passes to a sound system as it is. */
enum class SpeedUnavailable {
    /** This device cannot decode the sound. */
    CANNOT_DECODE,

    /** DTS, DTS-HD and TrueHD stay at normal speed; only Dolby Digital and Dolby Digital Plus may change it. */
    FORMAT_PASSED_THROUGH,
}

/** What a failed load showed. Only what the server's answer, or its absence, says outright. */
enum class LoadTrouble {
    /** The server answered unavailable with Retry-After: what was asked is still being made, and the wait will pass. */
    NOT_READY,

    /** No answer came: the connection failed or timed out before the server answered. */
    NO_ANSWER,
}

/** [BUFFERING] covers the first load and a stall; [PlayerState.durationMs] and the first frame tell them apart. */
enum class PlayerPhase { IDLE, BUFFERING, READY, ENDED, FAILED }

enum class PlayerFailure {
    NETWORK,

    /** The link was refused, redirected or leads to nothing. */
    SOURCE,
    MALFORMED_MEDIA,

    /** This device cannot play the file's picture or sound. */
    DECODER_UNAVAILABLE,

    /** A decoder failed, but not the picture's, or not for certain: sound's, or one whose resources were taken away. */
    DECODER_FAILED,

    /** The decoder of the film's picture failed to start, or stopped on it. */
    PICTURE_DECODER_FAILED,
    AUDIO_OUTPUT_FAILED,
    UNSUPPORTED,
    UNKNOWN,
}
