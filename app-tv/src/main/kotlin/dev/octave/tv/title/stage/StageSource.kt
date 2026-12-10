package dev.octave.tv.title.stage

import android.graphics.Rect
import dev.octave.tv.pictures.Turn
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import androidx.compose.ui.geometry.Rect as StageBox

// How a picture is stored: its size, and how it turns to stand upright.
internal class StoredPicture(val turn: Turn, val width: Int, val height: Int)

// Where a stage picture's pixels come from, and where the stage shows it: `crop`, of the upright picture, covering
// `drawnWidth` by `drawnHeight` pixels. The encoded bytes it was decoded from are read once, then let go; a later read,
// when the words move, fetches them again through `refetch`.
internal class StageSource(
    decoded: ByteArray,
    private val refetch: suspend () -> ByteArray?,
    private val stored: StoredPicture,
    private val crop: Rect,
    private val drawnWidth: Int,
    private val drawnHeight: Int,
) {
    @Volatile
    private var kept: ByteArray? = decoded

    // The encoded picture, held by the caller only while it reads it. Null where it can no longer be had.
    suspend fun bytes(): ByteArray? {
        val first = kept ?: return refetch()
        kept = null
        return first
    }

    // A box on the stage, in drawn pixels, as the stored pixels drawn in it, grown by the neighbors a smoothing filter
    // blends in as it scales. Empty where the box lies off the picture.
    fun under(box: StageBox): SourceBox {
        val across = crop.width() / drawnWidth.toFloat()
        val down = crop.height() / drawnHeight.toFloat()
        val room = ceil(max(across, down)).toInt() + 1
        val shown = Rect(
            floor(crop.left + box.left * across).toInt() - room,
            floor(crop.top + box.top * down).toInt() - room,
            ceil(crop.left + box.right * across).toInt() + room,
            ceil(crop.top + box.bottom * down).toInt() + room,
        )
        if (!shown.intersect(crop)) return SourceBox(0, 0, 0, 0)
        val inStore = stored.turn.stored(shown, stored.width, stored.height)
        return SourceBox(inStore.left, inStore.top, inStore.right, inStore.bottom)
    }
}
