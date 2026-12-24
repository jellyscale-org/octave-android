package dev.octave.playback

/**
 * The viewer's limit on the picture, largest first: the box it must fit, and the cap that holds a re-encode of that
 * box as jellyscale counts it (6 bits a pixel a second, stereo sound at 192 kbit/s, and a quarter's headroom).
 */
enum class PictureLimit(val width: Int, val height: Int, val maxBitrate: Long) {
    UpTo1080(1920, 1080, 15_792_000),
    UpTo720(1280, 720, 7_152_000),
    UpTo540(960, 540, 4_128_000),
    UpTo360(640, 360, 1_968_000),
    UpTo240(426, 240, 1_006_800),
    ;

    fun holds(width: Int, height: Int): Boolean = width <= this.width && height <= this.height
}
