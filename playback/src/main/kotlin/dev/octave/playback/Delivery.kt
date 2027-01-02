package dev.octave.playback

import dev.octave.contract.Playback
import dev.octave.contract.PlaybackDelivery
import dev.octave.contract.decodePlaybackDelivery

/** How far the server's changes to the playback have been told of and read. They are counted afresh for each one. */
internal class DeliveryRevisions {
    private var playbackId = ""
    private var told = 0
    private var read = 0

    fun told(playbackId: String, revision: Int) {
        if (playbackId != this.playbackId) {
            this.playbackId = playbackId
            told = revision
            read = 0
            return
        }
        told = maxOf(told, revision)
    }

    fun unread(playbackId: String): Boolean = playbackId == this.playbackId && told > read

    fun read(revision: Int) {
        read = maxOf(read, revision)
    }
}

/** What the server delivers the playing film as, or none where it didn't say. */
internal fun deliveryOf(answer: ServerAnswer): PlaybackDelivery? {
    if (answer !is ServerAnswer.Answer || answer.status != 200) return null
    return try {
        decodePlaybackDelivery(answer.body)
    } catch (error: IllegalArgumentException) {
        null
    }
}

/** This playback as the server now delivers it: the same playback and link, with what [change] says of it. */
fun StartedPlayback.delivering(change: PlaybackState.DeliveryChanged): StartedPlayback {
    val sameVersion = change.versionId == versionId
    val sameSubtitle = sameVersion && change.selectedSubtitleTrackId == selectedSubtitleTrackId
    return StartedPlayback(
        titleId = titleId,
        versionId = change.versionId,
        delivery = delivery,
        selectedAudioTrackId = change.selectedAudioTrackId,
        selectedSubtitleTrackId = change.selectedSubtitleTrackId,
        subtitlePicked = subtitlePicked && sameSubtitle,
        subtitle = if (sameSubtitle) subtitle else change.subtitle,
        pictures = pictures,
        drawsPictures = drawsPictures,
        askedAudioLanguage = askedAudioLanguage,
        askedSubtitleLanguage = askedSubtitleLanguage,
        subtitleWishes = change.subtitleWishes ?: subtitleWishes.takeIf { sameVersion },
        keptChoice = keptChoice,
        // Why another version than the one asked plays; nothing to say once it is the one asked.
        chosen = chosen?.takeUnless { it.asked == change.versionId },
        how = change.how,
        audio = audio,
        subtitles = subtitles,
        lengthMs = lengthMs,
        mimeType = mimeType,
        link = link,
        playerStartMs = playerStartMs,
        playerClock = playerClock,
        limit = limit,
    )
}

internal fun Playback.delivering(delivery: PlaybackDelivery, viewerHolds: Boolean): Playback = copy(
    versionId = delivery.versionId,
    how = delivery.how,
    selectedAudioTrackId = delivery.selectedAudioTrackId,
    selectedSubtitleTrackId = if (viewerHolds) selectedSubtitleTrackId else delivery.selectedSubtitleTrackId,
    subtitleWishes = if (viewerHolds) subtitleWishes else delivery.subtitleWishes,
)
