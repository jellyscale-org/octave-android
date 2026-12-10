package dev.octave.tv.title.stage

import kotlin.math.max
import kotlin.math.min

// A rectangle of a picture in its own stored pixels; right and bottom are just past it.
internal data class SourceBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val isEmpty: Boolean get() = right <= left || bottom <= top
}

// The brightest red, green and blue under each box, folded in one strip of pixels at a time. Nothing else is kept: no
// map of the picture.
internal class BrightestUnder(private val boxes: List<SourceBox>) {
    private val channels = IntArray(boxes.size * 3)
    private val seen = BooleanArray(boxes.size)

    // The rectangle round every box, the only part of the picture worth reading.
    val around: SourceBox? = boxes.filterNot { it.isEmpty }.reduceOrNull { first, second ->
        SourceBox(
            min(first.left, second.left),
            min(first.top, second.top),
            max(first.right, second.right),
            max(first.bottom, second.bottom),
        )
    }

    // Folds a strip of ARGB pixels, `width` wide and `rows` tall, whose top left is the picture's (`left`, `top`).
    fun fold(pixels: IntArray, left: Int, top: Int, width: Int, rows: Int) {
        boxes.forEachIndexed { index, box -> foldBox(index, box, pixels, left, top, width, rows) }
    }

    // The brightest color seen under the box at `index`; null where none of its pixels was read.
    fun brightest(index: Int): Rgb? {
        if (!seen[index]) return null
        val at = index * 3
        return Rgb(channels[at].toFloat(), channels[at + 1].toFloat(), channels[at + 2].toFloat())
    }

    private fun foldBox(index: Int, box: SourceBox, pixels: IntArray, left: Int, top: Int, width: Int, rows: Int) {
        val firstRow = max(box.top, top)
        val lastRow = min(box.bottom, top + rows)
        val firstColumn = max(box.left, left)
        val lastColumn = min(box.right, left + width)
        if (firstRow >= lastRow || firstColumn >= lastColumn) return
        seen[index] = true
        val at = index * 3
        for (row in firstRow until lastRow) {
            val rowStart = (row - top) * width - left
            for (column in firstColumn until lastColumn) {
                val pixel = pixels[rowStart + column]
                channels[at] = max(channels[at], (pixel shr 16) and 0xff)
                channels[at + 1] = max(channels[at + 1], (pixel shr 8) and 0xff)
                channels[at + 2] = max(channels[at + 2], pixel and 0xff)
            }
        }
    }
}
