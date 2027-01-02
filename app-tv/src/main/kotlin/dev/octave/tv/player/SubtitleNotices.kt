package dev.octave.tv.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.octave.contract.Track
import dev.octave.design.R as SharedR
import dev.octave.tv.sharedWords
import kotlinx.coroutines.delay

private const val SUBTITLE_NOTICE_SHOWN_MS = 6_000L

// One thing said over the film about a subtitle track; each time is a new one, with its own time on screen.
// `insteadId`: the track that shows in place of one that didn't load.
internal class SubtitleNews(val trackId: String, val stillLoading: Boolean, val insteadId: String? = null)

// Whether the corner is another's: the notice on screen that the film may stop soon, the message that it can't play, or
// Subtitles and audio, where the track's own row says it.
private val PlayerControls.subtitleNoticeGivesWay: Boolean get() = endsSoonShows || failed || tracksOpen

// "Still loading" holds only while that track shows and its lines are late. A failure holds until subtitles are chosen
// again, which takes the panel, so the notice has gone by then.
private fun PlayerControls.stillHolds(notice: SubtitleNews): Boolean {
    if (!notice.stillLoading) return true
    val shown = pictures ?: return false
    return shown.trackId == notice.trackId && shown.reading.late
}

// What a viewer is told over the film about its subtitles, and how often, for one visit to the player. What happens
// while something else has the corner is never said later.
internal class SubtitleNotices(private val controls: PlayerControls) {
    private var saidLoading = emptySet<String>()
    private var saidNotLoaded = emptySet<String>()

    // Once per track.
    fun stillLoading(trackId: String) {
        if (controls.subtitleNoticeGivesWay || trackId in saidLoading) return
        saidLoading += trackId
        controls.subtitleNotice = SubtitleNews(trackId, stillLoading = true)
    }

    // Once per track, and again only when it has shown since.
    fun notLoaded(trackId: String, insteadId: String? = null) {
        if (controls.subtitleNoticeGivesWay || trackId in saidNotLoaded) return
        saidNotLoaded += trackId
        controls.subtitleNotice = SubtitleNews(trackId, stillLoading = false, insteadId)
    }

    fun shows(trackId: String) {
        saidNotLoaded -= trackId
    }
}

// Said for a few seconds, and no longer than it is true. It names the track as its row does, so it waits for the title's
// tracks; and it waits for the film to have `opened`, and for the notice about the sound, which stands in the same place.
@Composable
internal fun BoxScope.SubtitleNotice(controls: PlayerControls, opened: Boolean) {
    val notice = controls.subtitleNotice ?: return
    val givesWay = controls.subtitleNoticeGivesWay || !controls.stillHolds(notice)
    val track = controls.serverPlayback?.subtitleTracks?.firstOrNull { it.id == notice.trackId }
    val shows = opened && !givesWay && track != null && controls.fellBack == null
    LaunchedEffect(notice, givesWay, shows) {
        if (!givesWay && !shows) return@LaunchedEffect
        if (shows) delay(SUBTITLE_NOTICE_SHOWN_MS)
        if (controls.subtitleNotice === notice) controls.subtitleNotice = null
    }
    if (!shows || track == null) return
    val tracks = controls.serverPlayback?.subtitleTracks.orEmpty()
    val names = rememberSubtitleNames(tracks, emptyList())
    val name = names.getValue(track.id)
    if (notice.stillLoading) {
        PlainNotice(
            SharedR.drawable.ic_info,
            sharedWords(SharedR.string.player_subtitles_still_loading, "track" to name),
            sharedWords(SharedR.string.player_subtitles_show_when_ready),
        )
        return
    }
    PlainNotice(
        SharedR.drawable.ic_info,
        sharedWords(SharedR.string.player_subtitles_not_loaded, "track" to name),
        whatShows(tracks.firstOrNull { it.id == notice.insteadId }, names),
    )
}

// What is on screen in place of subtitles that didn't load. Signs, which show a line only now and then, say what they are.
@Composable
private fun whatShows(instead: Track?, names: Map<String, String>): String = when {
    instead == null -> sharedWords(SharedR.string.player_subtitles_are_off)
    instead.forced -> sharedWords(SharedR.string.player_subtitles_only_signs)
    else -> sharedWords(SharedR.string.player_subtitles_showing_instead, "track" to names.getValue(instead.id))
}
