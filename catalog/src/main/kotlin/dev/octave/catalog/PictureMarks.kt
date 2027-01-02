package dev.octave.catalog

import dev.octave.contract.PictureFormat

/** Maximum number of title IDs allowed in a single unconverted-pictures request. */
const val UNCONVERTED_PICTURES_LIMIT = 50

/**
 * The mark shown at the end of a title's or episode's existing line when it plays unconverted in 4K, HDR, or
 * Dolby Vision on this screen.
 */
enum class PictureMark {
    FourK,
    Hdr,
    FourKHdr,
    DolbyVision,
    FourKDolbyVision,
}

/**
 * Picks the mark for the best unconverted [PictureFormat] pair answered by the server: largest known size first,
 * then richest known range within that size. Never combines size and range from different entries.
 *
 * Returns null for an empty list, for a standard picture below 4K, or whenever the best candidate carries a
 * size or range word Octave does not recognize (so an unknown format is never misreported as a lesser one).
 */
fun pictureMarkOf(formats: List<PictureFormat>): PictureMark? {
    if (formats.isEmpty()) return null
    var bestSize = -1
    for (format in formats) {
        val size = sizeRank(format.size) ?: return null
        if (size > bestSize) bestSize = size
    }
    var bestRange = -1
    for (format in formats) {
        if (sizeRank(format.size) != bestSize) continue
        val range = rangeRank(format.hdr) ?: return null
        if (range > bestRange) bestRange = range
    }
    val fourK = bestSize == SIZE_4K
    return when {
        fourK && bestRange == RANGE_DOLBY_VISION -> PictureMark.FourKDolbyVision
        fourK && bestRange == RANGE_HDR -> PictureMark.FourKHdr
        fourK -> PictureMark.FourK
        bestRange == RANGE_DOLBY_VISION -> PictureMark.DolbyVision
        bestRange == RANGE_HDR -> PictureMark.Hdr
        else -> null
    }
}

/**
 * Whether a list entry's formats let a title be called standard range: at least one pair, and every pair SDR. Omitted
 * formats mean unknown.
 */
fun listsOnlySdr(formats: List<PictureFormat>?): Boolean = !formats.isNullOrEmpty() && formats.all { it.hdr == "sdr" }

private const val SIZE_4K = 3
private const val RANGE_HDR = 1
private const val RANGE_DOLBY_VISION = 2

private fun sizeRank(size: String): Int? = when (size) {
    "sd" -> 0
    "720p" -> 1
    "1080p" -> 2
    "4k" -> SIZE_4K
    else -> null
}

private fun rangeRank(hdr: String): Int? = when (hdr) {
    "sdr" -> 0
    "hdr10", "hdr10-plus", "hlg" -> RANGE_HDR
    "dolby-vision" -> RANGE_DOLBY_VISION
    else -> null
}
