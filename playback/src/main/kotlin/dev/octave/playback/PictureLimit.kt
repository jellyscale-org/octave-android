package dev.octave.playback

/** The viewer's largest picture size, largest first. */
enum class PictureLimit(val width: Int, val height: Int) {
    UpTo1080(1920, 1080),
    UpTo720(1280, 720),
    UpTo540(960, 540),
    UpTo360(640, 360),
    UpTo240(426, 240),
    ;

    fun holds(width: Int, height: Int): Boolean = width <= this.width && height <= this.height
}
