package dev.octave.catalog

// The size viewers know a picture by. It goes by width, since a wide film has fewer lines than its size's name.
enum class PictureSize(val label: String) { Uhd("4K"), FullHd("1080p"), Hd("720p"), Sd("SD") }

private const val UHD_WIDTH = 3840
private const val FULL_HD_WIDTH = 1920
private const val HD_WIDTH = 1280

fun pictureSize(width: Int): PictureSize = when {
    width >= UHD_WIDTH -> PictureSize.Uhd
    width >= FULL_HD_WIDTH -> PictureSize.FullHd
    width >= HD_WIDTH -> PictureSize.Hd
    else -> PictureSize.Sd
}
