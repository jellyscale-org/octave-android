package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.octave.player.PlayerPhase
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PicturePriority
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// How long the film goes without a wait before its chapters' pictures are asked for.
private const val STEADY_MS = 10_000L

// A picture that didn't come is asked for this many times in all, this far apart.
private const val TRIES = 4
private const val TRY_AGAIN_MS = 60_000L

// Downloads the pictures of the chapters of the version playing, one at a time and behind every other picture, so that
// they are on the disk when the viewer looks for them. None is decoded here. A wait, a jump or the player's end stops
// it until the film is steady again.
// shortcut: a picture the server had yet to make shows the next time the film is opened, read the title again as it
// plays if viewers open films before their pictures are made.
internal class ChapterPictures(private val controls: PlayerControls, private val source: PictureSource) {
    private val tries = HashMap<String, Int>()

    // The names of the pictures that came.
    var downloaded by mutableStateOf(emptySet<String>())
        private set

    suspend fun download() = snapshotFlow { wantedNow() }.collectLatest { names ->
        if (names.isEmpty()) return@collectLatest
        delay(STEADY_MS)
        while (true) {
            val missing = names.filter { it !in downloaded && tries.getOrDefault(it, 0) < TRIES }
            if (missing.isEmpty()) return@collectLatest
            for (name in missing) download(name)
            delay(TRY_AGAIN_MS)
        }
    }

    private fun wantedNow(): List<String> {
        val steady = controls.player != null && controls.state.phase == PlayerPhase.READY && controls.state.firstFrameShown
        if (!steady) return emptyList()
        return controls.chapters.mapNotNull { it.picture }.distinct()
    }

    private suspend fun download(name: String) {
        val fetched = Pictures.fetchBytes(source, name, priority = PicturePriority.Prefetch)
        if (fetched is Fetched.Bytes) downloaded = downloaded + name else tries.merge(name, 1, Int::plus)
    }
}
