package dev.octave.tv.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegLicenceTest {
    private val cmake = File("../player/src/main/cpp/CMakeLists.txt").readText()
    private val notice = File("../player/src/main/assets/ffmpeg/NOTICE.txt").readText()

    @Test
    fun noticeAndLicenceScreenMatchCmakeFfmpegVersionAndHash() {
        val version = Regex("""set\(ffmpeg_version ([^)]+)\)""").find(cmake)?.groupValues?.get(1)
            ?: error("ffmpeg_version not found in CMakeLists.txt")
        val sha256 = Regex("""set\(ffmpeg_sha256 ([0-9a-f]{64})\)""").find(cmake)?.groupValues?.get(1)
            ?: error("ffmpeg_sha256 not found in CMakeLists.txt")

        assertTrue("NOTICE.txt must name FFmpeg $version", "FFmpeg $version" in notice)
        assertTrue(
            "NOTICE.txt must name ffmpeg-$version.tar.xz",
            "https://ffmpeg.org/releases/ffmpeg-$version.tar.xz" in notice,
        )
        assertTrue("NOTICE.txt must name SHA-256 $sha256", sha256 in notice)
        assertEquals(
            "LICENCES must name FFmpeg $version",
            listOf("FFmpeg $version"),
            LICENCES.map { it.name }.filter { it.startsWith("FFmpeg ") },
        )
    }
}
