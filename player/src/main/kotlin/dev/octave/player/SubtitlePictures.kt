package dev.octave.player

/**
 * Subtitles that are pictures, handed in beside the media rather than read from it. The canvas is stretched over the
 * film's picture, each way on its own. [cues] may hold only those whose pictures have arrived; hand in a new list as more do.
 */
data class SubtitlePictures(val canvasWidth: Int, val canvasHeight: Int, val cues: List<PictureCue>)

/**
 * Shows [pictures] from [startMs] up to, not including, [endMs], on the clock of [VideoPlayer.positionMs]. Cues whose
 * times overlap show together, a later one in the list over an earlier.
 */
data class PictureCue(val startMs: Long, val endMs: Long, val pictures: List<SubtitlePicture>)

/**
 * One PNG and its place on the canvas: [length] bytes of [pack] from [offset]. Pictures are equal only when they share
 * the same [pack], so handing in the same one again decodes nothing again. One that can't be read is left out.
 */
data class SubtitlePicture(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val pack: ByteArray,
    val offset: Int,
    val length: Int,
) {
    // Kotlin's own would read through the whole pack each time.
    override fun hashCode() = 31 * offset + length

    override fun toString() = "SubtitlePicture($width x $height at $x, $y)"
}
