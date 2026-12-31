package dev.octave.tv.player

import dev.octave.playback.StartedPlayback

// Projections of server playback and track metadata onto PlayerControls state.

internal fun projectServerAudio(
    started: StartedPlayback?,
    titleTracks: TitleTracks?,
    refusedAudio: String?,
    restarting: Boolean,
    tvSound: TvSound?,
    switchedAudio: Boolean,
    failedAudio: Set<String>,
    loadingAudio: String? = null,
): ServerAudio? {
    if (started == null) return null
    val tracks = titleTracks?.allAudio?.get(started.versionId).orEmpty()
    if (tracks.isEmpty()) return null
    return ServerAudio(tracks, started, refusedAudio, restarting, tvSound, switchedAudio, failedAudio, loadingAudio)
}

internal fun projectServerSubtitles(
    started: StartedPlayback?,
    titleTracks: TitleTracks?,
    pendingSubtitles: String?,
    refusedSubtitles: String?,
    notLoadedSubtitles: String?,
    pictures: ShownPictures?,
    unavailableSubtitles: Set<String>,
    restarting: Boolean,
): ServerSubtitles? {
    val tracks = started?.let { titleTracks?.allSubtitles?.get(it.versionId) }.orEmpty()
    if (started == null || tracks.isEmpty()) return null
    return ServerSubtitles(
        tracks = tracks,
        playback = started,
        pendingId = pendingSubtitles,
        refusedId = refusedSubtitles,
        notLoadedId = notLoadedSubtitles,
        pictures = pictures,
        unavailableIds = unavailableSubtitles,
        restarting = restarting,
    )
}

internal fun projectPlaybackInfo(
    started: StartedPlayback?,
    titleTracks: TitleTracks?,
    tvSound: TvSound?,
    switchedAudio: Boolean,
    pictures: ShownPictures?,
    restarting: Boolean,
): ServerPlaybackInfo? {
    if (started == null) return null
    return ServerPlaybackInfo(
        playback = started,
        tvSound = tvSound,
        audioTracks = titleTracks?.allAudio?.get(started.versionId).orEmpty(),
        subtitleTracks = titleTracks?.allSubtitles?.get(started.versionId).orEmpty(),
        versionPictures = titleTracks?.pictures.orEmpty(),
        switchedAudio = switchedAudio,
        textSubtitleId = pictures?.takeIf { it.isText }?.trackId,
        pictureSubtitleId = pictures?.takeUnless { it.isText }?.trackId,
        restarting = restarting,
        tracksPending = titleTracks == null,
        tracksFailed = titleTracks?.unloaded == true,
    )
}
