package dev.octave.tv.player

import dev.octave.contract.BitmapCue
import dev.octave.contract.BitmapCueManifest
import dev.octave.contract.BitmapObject
import dev.octave.player.PictureCue
import dev.octave.player.SubtitlePicture
import dev.octave.player.SubtitlePictures

// What one answer may bring. A part of a film, five minutes, was measured with up to a few hundred cues, so a long
// film's whole list stays well inside these.
private const val MOST_CUES = 20_000
private const val MOST_PICTURES = 40_000

// Past any film's canvas.
private const val LONGEST_SIDE = 16_384

// A picture subtitle's list as the server gave it, found sound: its cues by the part of the film they start in, on
// the clock of the film's file.
internal class PictureCues(private val list: BitmapCueManifest) {
    private val withPictures = list.cues.filter { it.objects.isNotEmpty() }
    private val byWindow = withPictures.groupBy { it.window }

    private val ready = list.readyWindows.toSet()

    val readyCount: Int get() = ready.size

    fun windowAt(clockMs: Long): Int = Math.floorDiv(clockMs, list.windowMs.toLong()).coerceIn(-1L, list.windowCount.toLong()).toInt()

    fun has(window: Int): Boolean = window in 0 until list.windowCount

    // Whether the server has read this part, so its cues are listed.
    fun isRead(window: Int): Boolean = list.complete || window in ready

    fun hasPictures(window: Int): Boolean = window in byWindow

    // Whether a cue that starts in this part shows then.
    fun showsAt(window: Int, clockMs: Long): Boolean =
        byWindow[window].orEmpty().any { clockMs >= it.startMs && clockMs < it.endMs }

    // Whether the part's pictures are all inside its pack.
    fun fits(window: Int, pack: ByteArray): Boolean =
        byWindow[window].orEmpty().all { cue -> cue.objects.all { it.off + it.len <= pack.size } }

    // The cues whose pictures are held, in the order listed, on the clock of a player where the file starts at `shiftMs`.
    fun drawn(packs: Map<Int, ByteArray>, shiftMs: Long): SubtitlePictures {
        val cues = withPictures.mapNotNull { cue -> packs[cue.window]?.let { pictureCue(cue, it, shiftMs) } }
        return SubtitlePictures(list.canvas.width, list.canvas.height, cues)
    }
}

private fun pictureCue(cue: BitmapCue, pack: ByteArray, shiftMs: Long) = PictureCue(
    startMs = cue.startMs + shiftMs,
    endMs = cue.endMs + shiftMs,
    pictures = cue.objects.map { SubtitlePicture(it.x, it.y, it.width, it.height, pack, it.off, it.len) },
)

// The list, unless it holds too much or disagrees with itself.
internal fun pictureCuesOf(list: BitmapCueManifest): PictureCues? {
    val sound = list.canvas.width in 1..LONGEST_SIDE && list.canvas.height in 1..LONGEST_SIDE &&
        list.windowMs > 0 && list.windowCount >= 0 &&
        list.cues.size <= MOST_CUES && list.cues.sumOf { it.objects.size } <= MOST_PICTURES &&
        list.readyWindows.all { it in 0 until list.windowCount } &&
        list.cues.all { isSound(it, list) }
    return if (sound) PictureCues(list) else null
}

private fun isSound(cue: BitmapCue, list: BitmapCueManifest): Boolean =
    cue.startMs >= 0 && cue.endMs >= cue.startMs &&
        cue.window == cue.startMs / list.windowMs && cue.window < list.windowCount &&
        cue.objects.all(::isSound)

private fun isSound(picture: BitmapObject): Boolean =
    picture.width in 1..LONGEST_SIDE && picture.height in 1..LONGEST_SIDE &&
        picture.off >= 0 && picture.len > 0 && picture.off.toLong() + picture.len <= MOST_PACK_BYTES
