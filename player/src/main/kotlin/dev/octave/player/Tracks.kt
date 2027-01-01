package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi

/**
 * One choice of sound. [id] is the track's place in the file, the same each time that file is loaded,
 * so it can be saved for that file only. A null fact was not reported; a false mark was not set.
 */
data class AudioTrack(
    val id: String,
    /** A BCP 47 tag. */
    val language: String?,
    val name: String?,
    val channels: Int?,
    val isDefault: Boolean,
    val audioDescription: Boolean,
    val commentary: Boolean,
    val selected: Boolean,
    /** False when this device cannot play it; choosing it does nothing. */
    val supported: Boolean,
    /**
     * The track's own number in its file: Matroska's track number, MP4's track ID, and in MPEG-TS the sound's place
     * among the program table's sounds, from 0. Null where the container gives none. A track Media3 can't read may not
     * be listed at all, so a place in this list is not the track's place in the file.
     */
    val fileId: String? = null,
    /** Exact HLS `STABLE-RENDITION-ID` when playing a separate-stream HLS playlist; null otherwise. */
    val hlsRenditionId: String? = null,
)

/** One choice of subtitles; [id] and the facts are as for [AudioTrack]. */
data class SubtitleTrack(
    val id: String,
    val language: String?,
    val name: String?,
    val isDefault: Boolean,
    val forced: Boolean,
    val forDeaf: Boolean,
    val commentary: Boolean,
    /** Pictures of text: the viewer's size and style cannot change them. */
    val isPictures: Boolean,
    /** Carries styling of its own. A style the viewer chose replaces its colours; other parts may stay. */
    val hasOwnStyle: Boolean,
    val selected: Boolean,
    val supported: Boolean,
    /** As for [AudioTrack.fileId]. */
    val fileId: String? = null,
    /** Exact HLS `STABLE-RENDITION-ID` when playing a separate-stream HLS playlist; null otherwise. */
    val hlsRenditionId: String? = null,
)

sealed interface SubtitleChoice {
    /** What the file's marks and the device's caption settings pick. */
    data object Automatic : SubtitleChoice

    data object Off : SubtitleChoice

    data class Track(val id: String) : SubtitleChoice

    /** The text handed in with [VideoPlayer.setSubtitleText], and none of the media's own subtitles. */
    data object Text : SubtitleChoice

    /** The pictures handed in with [VideoPlayer.setSubtitlePictures], and none of the media's own subtitles. */
    data object Pictures : SubtitleChoice
}

private val PICTURE_SUBTITLES = setOf(MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)

// The choices under which none of the media's own subtitles show.
private val OWN_TEXT_OFF = setOf(SubtitleChoice.Off, SubtitleChoice.Text, SubtitleChoice.Pictures)

private fun Tracks.ofType(type: Int) = groups.filter { it.type == type }

@OptIn(UnstableApi::class)
internal fun Tracks.audioTracks(renditionIdOf: (Format) -> String? = { null }): List<AudioTrack> = ofType(C.TRACK_TYPE_AUDIO).map { group ->
    val format = group.getTrackFormat(0)
    AudioTrack(
        id = group.mediaTrackGroup.id,
        language = format.knownLanguage(),
        name = format.label,
        channels = knownChannels(format),
        isDefault = format.isMarked(C.SELECTION_FLAG_DEFAULT),
        audioDescription = format.hasRole(C.ROLE_FLAG_DESCRIBES_VIDEO),
        commentary = format.hasRole(C.ROLE_FLAG_COMMENTARY),
        selected = group.isSelected,
        supported = group.isSupported,
        // Media3's extractors set it from the container: MatroskaExtractor from the TrackEntry's number, Mp4's
        // BoxParser from the tkhd track ID, and Extractors writes "place/PID" for MPEG-TS.
        fileId = format.id?.substringBefore('/'),
        hlsRenditionId = renditionIdOf(format),
    )
}

@OptIn(UnstableApi::class)
internal fun Tracks.subtitleTracks(): List<SubtitleTrack> = ofType(C.TRACK_TYPE_TEXT).map { group ->
    val format = group.getTrackFormat(0)
    SubtitleTrack(
        id = group.mediaTrackGroup.id,
        language = format.knownLanguage(),
        name = format.label,
        isDefault = format.isMarked(C.SELECTION_FLAG_DEFAULT),
        forced = format.isMarked(C.SELECTION_FLAG_FORCED),
        forDeaf = format.hasRole(C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND),
        commentary = format.hasRole(C.ROLE_FLAG_COMMENTARY),
        isPictures = format.subtitleKind() in PICTURE_SUBTITLES,
        hasOwnStyle = format.hasOwnStyle(),
        selected = group.isSelected,
        supported = group.isSupported,
        fileId = format.id,
    )
}

/** Whether these are styled subtitles, which place and draw their lines themselves. */
internal fun Format.hasOwnStyle() = subtitleKind() == MimeTypes.TEXT_SSA

// Media3 turns subtitles into its own form while reading and keeps the file's kind in `codecs`.
@OptIn(UnstableApi::class)
private fun Format.subtitleKind(): String? = if (sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) codecs else sampleMimeType

/** The group a subtitle choice names, if any. */
internal fun Tracks.subtitleGroupId(choice: SubtitleChoice): String? = when (choice) {
    is SubtitleChoice.Track -> choice.id
    SubtitleChoice.Automatic, SubtitleChoice.Off, SubtitleChoice.Text, SubtitleChoice.Pictures -> null
}

/**
 * These parameters with the viewer's choices among [tracks]. A choice the file does not offer is left out.
 * [soundOff] stops the sound for a moment, so that it starts again with a fresh choice of output.
 */
internal fun TrackSelectionParameters.choosing(
    tracks: Tracks,
    audioId: String?,
    subtitle: SubtitleChoice,
    soundOff: Boolean = false,
    audioRenditionIds: List<String> = emptyList(),
    renditionIdOf: (Format) -> String? = { null },
): TrackSelectionParameters {
    val chosen = buildUpon()
        .clearOverrides()
        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, soundOff)
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitle in OWN_TEXT_OFF)
    val audioOverride = tracks.overrideFor(C.TRACK_TYPE_AUDIO, audioId)
        ?: tracks.overrideForRenditions(audioRenditionIds, renditionIdOf)
    audioOverride?.let(chosen::addOverride)
    tracks.overrideFor(C.TRACK_TYPE_TEXT, tracks.subtitleGroupId(subtitle))?.let(chosen::addOverride)
    return chosen.build()
}

/** The format of the selected track of [type], if any. */
internal fun Tracks.selectedFormat(type: Int): Format? {
    val group = ofType(type).firstOrNull { it.isSelected } ?: return null
    val index = (0 until group.length).firstOrNull(group::isTrackSelected) ?: return null
    return group.getTrackFormat(index)
}

@OptIn(UnstableApi::class)
internal fun Tracks.selectedAudioId(): String? = ofType(C.TRACK_TYPE_AUDIO).firstOrNull { it.isSelected }?.mediaTrackGroup?.id

/**
 * The track to hear instead of [stalled], a sound that can't play here: one of another format that this device plays, in
 * the same language and of the same kind, so never a commentary for the film's sound. None where the language is unknown.
 */
@OptIn(UnstableApi::class)
internal fun Tracks.audioInsteadOf(stalled: Format): String? {
    val language = stalled.knownLanguage() ?: return null
    return ofType(C.TRACK_TYPE_AUDIO).firstOrNull { group ->
        val format = group.getTrackFormat(0)
        val sameKind = format.language == language && format.roleFlags == stalled.roleFlags
        group.isSupported && sameKind && format.sampleMimeType != stalled.sampleMimeType
    }?.mediaTrackGroup?.id
}

/** Whether choosing the track [id] of [type] would change what plays: it is offered, playable and not playing. */
@OptIn(UnstableApi::class)
internal fun Tracks.wouldSwitchTo(type: Int, id: String?): Boolean {
    val group = ofType(type).firstOrNull { it.mediaTrackGroup.id == id } ?: return false
    return group.isSupported && !group.isSelected
}

@OptIn(UnstableApi::class)
private fun Tracks.overrideFor(type: Int, id: String?): TrackSelectionOverride? = ofType(type)
    .firstOrNull { it.mediaTrackGroup.id == id && it.isSupported }
    ?.let { TrackSelectionOverride(it.mediaTrackGroup, 0) }

@OptIn(UnstableApi::class)
private fun Tracks.overrideForRenditions(
    renditionIds: List<String>,
    renditionIdOf: (Format) -> String?,
): TrackSelectionOverride? {
    if (renditionIds.isEmpty()) return null
    val audioGroups = ofType(C.TRACK_TYPE_AUDIO).filter { it.isSupported }
    return renditionIds.firstNotNullOfOrNull { wanted ->
        audioGroups.firstOrNull { group -> renditionIdOf(group.getTrackFormat(0)) == wanted }
            ?.let { TrackSelectionOverride(it.mediaTrackGroup, 0) }
    }
}

private fun Format.knownLanguage(): String? = language?.takeIf { it != C.LANGUAGE_UNDETERMINED }

private fun Format.isMarked(flag: Int) = selectionFlags and flag != 0

private fun Format.hasRole(role: Int) = roleFlags and role != 0
