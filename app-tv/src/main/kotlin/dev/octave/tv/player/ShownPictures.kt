package dev.octave.tv.player

import androidx.compose.runtime.snapshotFlow
import dev.octave.playback.StartedPlayback
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

// A picture subtitle as it shows on one playback, by that playback's `link`. Each pick is a new one, so choosing a
// track that failed again starts afresh.
internal class ShownPictures(val trackId: String, val link: String, val reading: PictureReading)

// Reads and draws the picture subtitle the controls hold, beside a film that never waits for it. `client` is the one
// for the server's media links.
internal class PictureSubtitles(private val controls: PlayerControls, private val client: OkHttpClient?) {
    // The track, ready to be read, where this playback delivers it beside the film.
    fun of(playback: StartedPlayback, trackId: String?): ShownPictures? {
        val reader = client ?: return null
        val track = playback.pictures.firstOrNull { it.trackId == trackId } ?: return null
        val link = playback.link.url
        // Until this playback's own player opens, the film is where it will start.
        val reading = PictureReading(ServedPictures(reader, track), track.shiftMs) {
            if (controls.playerLink == link) controls.positionMs else playback.playerStartMs
        }
        return ShownPictures(track.trackId, link, reading)
    }

    // Hands the player what has been read, and nothing once another track, or none, shows. A player whose playback is
    // being replaced keeps what it draws until the new one opens.
    suspend fun draw() = snapshotFlow {
        val shown = controls.pictures
        val player = controls.player.takeIf { shown == null || shown.link == controls.playerLink }
        player to shown?.reading?.drawn
    }.collect { (player, drawn) -> player?.setSubtitlePictures(drawn) }

    // Hears each track whose lines have come, and each the film has long waited for while the server reads it, once
    // `speaksOf` says that wait is to be spoken of.
    suspend fun tell(
        lines: (trackId: String) -> Unit,
        slow: (trackId: String) -> Unit,
        speaksOf: (trackId: String) -> Boolean,
    ) = coroutineScope {
        launch { whenShown { it.reading.drawn?.cues?.isNotEmpty() == true }.collect(lines) }
        launch { whenShown { it.reading.slow && speaksOf(it.trackId) }.collect(slow) }
    }

    // Reads the track shown while `reads` says so; any change of either stops a request on its way at once. `ended`
    // hears a track that can't go on.
    suspend fun read(reads: () -> Boolean, ended: suspend (ShownPictures, PicturesEnd) -> Unit) =
        snapshotFlow { controls.pictures.takeIf { reads() } }.collectLatest { shown ->
            if (shown != null) ended(shown, shown.reading.follow())
        }

    private fun whenShown(holds: (ShownPictures) -> Boolean): Flow<String> =
        snapshotFlow { controls.pictures?.takeIf(holds) }.mapNotNull { it?.trackId }
}
