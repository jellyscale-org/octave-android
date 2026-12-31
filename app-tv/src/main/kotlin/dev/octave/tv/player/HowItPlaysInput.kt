package dev.octave.tv.player

import androidx.compose.runtime.Composable
import dev.octave.contract.Track
import dev.octave.player.SubtitleTrack
import java.util.Locale

// Reads How it plays's input from the existing player state and server playback state without adding side channels.
@Composable
internal fun rememberHowItPlaysInput(
    controls: PlayerControls,
    locale: Locale,
    words: HowItPlaysWords,
): HowItPlaysInput {
    val server = controls.serverPlayback
    val state = controls.state
    val playerLink = controls.playerLink
    val soundChosen = controls.soundChosen()
    val soundNotSent = controls.soundNotSent()

    if (server == null) {
        val selectedSub = state.subtitleTracks.firstOrNull { it.selected }
        val subtitleLabel = selectedSub?.let {
            subtitleTrackLabel(it.language, it.name, it.forced, it.forDeaf, locale, words)
        } ?: words.off
        return HowItPlaysInput(
            subtitleLabel = subtitleLabel,
            subtitlesOff = selectedSub == null,
            playerPicture = state.picture,
            playerSound = state.sound,
            soundChosen = soundChosen,
            soundNotSent = soundNotSent,
            tracksPending = !state.tracksKnown,
            locale = locale,
        )
    }

    val playback = server.playback
    val audioHelper = ServerAudio(
        tracks = server.audioTracks,
        playback = playback,
        restarting = server.restarting,
        tvSound = server.tvSound,
        switchedInFile = server.switchedAudio,
    )
    val playingAudioId = playingTrackId(audioHelper, playerLink, state.audioTracks)
    val soundTrack = server.audioTracks.firstOrNull { it.id == playingAudioId }

    val subtitleInfo = resolveSubtitleInfo(server, playerLink, state.subtitleTracks, locale, words)
    val pictureLines = pictureSubtitleLines(server.subtitleTracks, playback, locale, words)
    val version = versionPlaying(
        chosen = playback.chosen,
        askedPicture = playback.chosen?.asked?.let(server.versionPictures::get),
        playingPicture = server.versionPictures[playback.versionId],
        words = words,
    )

    return HowItPlaysInput(
        how = playback.how,
        limit = playback.limit,
        delivery = playback.delivery,
        soundTrack = soundTrack,
        subtitleLabel = subtitleInfo.label,
        subtitleTrack = subtitleInfo.track,
        subtitleDelivery = subtitleInfo.delivery,
        subtitlesOff = subtitleInfo.off,
        pictureSubtitles = pictureLines,
        versionNote = version,
        playerPicture = state.picture,
        playerSound = state.sound,
        tvSound = server.tvSound,
        soundChosen = soundChosen,
        soundNotSent = soundNotSent,
        tracksPending = server.tracksPending || !state.tracksKnown,
        firstFrameShown = state.firstFrameShown,
        dolbyVisionFallback = controls.hasDolbyVisionFallbackFor(playback.link.url),
        locale = locale,
    )
}

private data class ResolvedSubtitles(
    val label: String?,
    val track: Track? = null,
    val delivery: String? = null,
    val off: Boolean = false,
)

private fun resolveSubtitleInfo(
    server: ServerPlaybackInfo,
    playerLink: String?,
    playerSubtitles: List<SubtitleTrack>,
    locale: Locale,
    words: HowItPlaysWords,
): ResolvedSubtitles {
    // Where the title's tracks did not come, burned-in or hand-in subtitles can't be told from none: nothing is said.
    if (server.restarting || server.tracksFailed || playerLink != server.playback.link.url) {
        return ResolvedSubtitles(label = null)
    }
    val beside = server.pictureSubtitleId?.let { it to "bitmap-cues" } ?: server.textSubtitleId?.let { it to "webvtt" }
    if (beside != null) {
        val (id, delivery) = beside
        val track = server.subtitleTracks.firstOrNull { it.id == id } ?: return ResolvedSubtitles(label = null)
        val label = subtitleTrackLabel(track.language, track.title, track.forced, track.hearingImpaired, locale, words)
        return ResolvedSubtitles(label = label, track = track, delivery = delivery)
    }
    val selected = playerSubtitles.firstOrNull { it.selected }
        ?: return ResolvedSubtitles(label = words.off, off = true)
    if (server.subtitleTracks.isNotEmpty()) {
        val helper = ServerSubtitles(server.subtitleTracks, server.playback, restarting = server.restarting)
        val id = helper.selectedInFile(playerSubtitles)
        val track = server.subtitleTracks.firstOrNull { it.id == id } ?: return ResolvedSubtitles(label = null)
        val label = subtitleTrackLabel(track.language, track.title, track.forced, track.hearingImpaired, locale, words)
        val delivery = server.playback.subtitles.firstOrNull { it.trackId == id }?.delivery
        return ResolvedSubtitles(label = label, track = track, delivery = delivery, off = false)
    }
    val label = subtitleTrackLabel(selected.language, selected.name, selected.forced, selected.forDeaf, locale, words)
    return ResolvedSubtitles(label = label, off = false)
}
