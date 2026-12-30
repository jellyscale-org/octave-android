package dev.octave.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.Executors

// All pictures showing at once: one whole 4K canvas, 32 MB decoded.
private const val MOST_PIXELS = 3_840L * 2_160

// Where a PNG states its bits a channel, and the most it may have: with 16, a pixel can take twice the memory.
private const val PNG_DEPTH_AT = 24
private const val MOST_DEPTH = 8

/**
 * Finds which subtitle pictures belong to the film's position and decodes those alone, away from the main thread.
 * [onChange] hears of new [cues] to draw. Call [sync] on whatever may move the film or stop it; between those it wakes
 * itself only where a picture is due to come or go.
 */
@OptIn(UnstableApi::class)
internal class PictureTimeline(player: Player, private val onChange: () -> Unit) {
    private val schedule = CueSchedule(
        player = player,
        clear = { want(Showing()) },
        update = ::update,
    )
    private val decoding = Executors.newSingleThreadExecutor { work -> Thread(work, DECODING_THREAD) }

    // Read by the decoding thread too, to leave out what is no longer wanted.
    @Volatile
    private var wanted = Showing()
    private var decoded: Map<SubtitlePicture, Bitmap> = emptyMap()

    var pictures: SubtitlePictures? = null
        set(value) {
            field = value
            schedule.sync()
        }

    /** Whether the viewer chose these subtitles. */
    var chosen: Boolean
        get() = schedule.chosen
        set(value) {
            schedule.chosen = value
        }

    /** What to draw now, the last on top. */
    var cues: List<Cue> = emptyList()
        private set

    fun sync() = schedule.sync()

    fun release() {
        // Clear wanted before shutting down so any racing worker stops without posting or retaining bitmaps.
        wanted = Showing()
        decoding.shutdownNow()
        pictures = null
        schedule.cancelAll()
        decoded = emptyMap()
        cues = emptyList()
    }

    private fun update(positionMs: Long, playing: Boolean): Long? {
        val shown = pictures ?: run {
            want(Showing())
            return null
        }
        want(shown.at(positionMs))
        return if (playing) shown.nextChangeAfter(positionMs) else null
    }

    // What shows stays until what follows is decoded, so pictures that follow each other leave no gap.
    private fun want(next: Showing) {
        if (next == wanted) return
        wanted = next
        if (next.pictures.isEmpty()) return draw(next, emptyMap())
        if (decoding.isShutdown) return
        val before = decoded
        decoding.execute {
            if (next !== wanted) return@execute
            val bitmaps = decode(next.pictures, before)
            schedule.post { if (next === wanted) draw(next, bitmaps) }
        }
    }

    private fun draw(showing: Showing, bitmaps: Map<SubtitlePicture, Bitmap>) {
        decoded = bitmaps
        cues = showing.pictures.mapNotNull { picture -> bitmaps[picture]?.let { showing.cueOf(picture, it) } }
        onChange()
    }

    internal companion object {
        const val DECODING_THREAD = "SubtitlePictures"
    }
}

/** The pictures that belong to one moment, and the canvas they lie on. */
private data class Showing(val canvasWidth: Int = 0, val canvasHeight: Int = 0, val pictures: List<SubtitlePicture> = emptyList())

private fun SubtitlePictures.at(positionMs: Long): Showing {
    if (!hasCanvas) return Showing()
    val pictures = cues.filter { positionMs >= it.startMs && positionMs < it.endMs }.flatMap { it.pictures }
    return Showing(canvasWidth, canvasHeight, pictures)
}

private val SubtitlePictures.hasCanvas: Boolean get() = canvasWidth > 0 && canvasHeight > 0

// Runs on the main thread at every change in the player, over hundreds of cues: it makes no lists.
private fun SubtitlePictures.nextChangeAfter(positionMs: Long): Long? {
    if (!hasCanvas) return null
    var next = Long.MAX_VALUE
    for (cue in cues) {
        if (cue.endMs <= cue.startMs || cue.endMs <= positionMs) continue
        val change = if (cue.startMs > positionMs) cue.startMs else cue.endMs
        next = minOf(next, change)
    }
    return next.takeIf { it != Long.MAX_VALUE }
}

@OptIn(UnstableApi::class)
private fun Showing.cueOf(picture: SubtitlePicture, bitmap: Bitmap): Cue = Cue.Builder()
    .setBitmap(bitmap)
    .setPosition(picture.x / canvasWidth.toFloat())
    .setPositionAnchor(Cue.ANCHOR_TYPE_START)
    .setLine(picture.y / canvasHeight.toFloat(), Cue.LINE_TYPE_FRACTION)
    .setLineAnchor(Cue.ANCHOR_TYPE_START)
    .setSize(picture.width / canvasWidth.toFloat())
    .setBitmapHeight(picture.height / canvasHeight.toFloat())
    .build()

// The first pictures that fit in memory together, taking those already decoded from `before`.
private fun decode(pictures: List<SubtitlePicture>, before: Map<SubtitlePicture, Bitmap>): Map<SubtitlePicture, Bitmap> {
    var room = MOST_PIXELS
    val bitmaps = mutableMapOf<SubtitlePicture, Bitmap>()
    pictures.distinct().forEach { picture ->
        val pixels = picture.width.toLong() * picture.height
        if (pixels > room) return@forEach
        val bitmap = before[picture] ?: picture.decoded() ?: return@forEach
        room -= pixels
        bitmaps[picture] = bitmap
    }
    return bitmaps
}

// The bytes come from the network. The size a PNG states is checked before its pixels are given any memory, and running
// out of memory for them costs the picture, not the film.
private fun SubtitlePicture.decoded(): Bitmap? {
    // Android's own check adds the two, which can overflow, and then reads outside the array and ends the app.
    if (offset < 0 || length <= PNG_DEPTH_AT || length > pack.size - offset) return null
    if (width <= 0 || height <= 0 || pack[offset + PNG_DEPTH_AT] > MOST_DEPTH) return null
    return runCatching {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(pack, offset, length, size)
        val asStated = size.outMimeType == "image/png" && size.outWidth == width && size.outHeight == height
        if (asStated) BitmapFactory.decodeByteArray(pack, offset, length) else null
    }.getOrNull()
}
