package dev.octave.catalog

// The size viewers know a picture by, by the server's rule for the sizes it names in lists. Either side is enough, so a
// picture cropped to its film's shape keeps its size: 1920 x 800 and 1440 x 1080 are both 1080p. A side not known is 0.
// shortcut: the server names a size in lists only; use its name here once it names each version's.
enum class PictureSize(val label: String) { Uhd("4K"), FullHd("1080p"), Hd("720p"), Sd("SD") }

fun pictureSize(width: Int, height: Int): PictureSize = when {
    width >= 3600 || height >= 2000 -> PictureSize.Uhd
    width >= 1800 || height >= 1000 -> PictureSize.FullHd
    width >= 1200 || height >= 680 -> PictureSize.Hd
    else -> PictureSize.Sd
}
