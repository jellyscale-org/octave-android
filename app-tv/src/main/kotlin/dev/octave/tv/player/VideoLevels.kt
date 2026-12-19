package dev.octave.tv.player

import android.media.MediaCodecInfo.CodecProfileLevel

// The platform's level constants as ffprobe's level numbers: H.264 5.2 is 52, HEVC 5.1 is 153 for either tier, VP9 5.1
// is 51, AV1 5.1 is its index, 13. Null for a level this table doesn't name.
internal fun ffprobeLevel(format: String, level: Int): Int? = when (format) {
    "video/avc" -> AVC_LEVELS[level]
    "video/hevc" -> HEVC_LEVELS[level]
    "video/x-vnd.on2.vp9" -> VP9_LEVELS[level]
    "video/av01" -> AV1_LEVELS[level]
    else -> null
}

private val AVC_LEVELS = mapOf(
    CodecProfileLevel.AVCLevel1 to 10, CodecProfileLevel.AVCLevel11 to 11, CodecProfileLevel.AVCLevel12 to 12,
    CodecProfileLevel.AVCLevel13 to 13, CodecProfileLevel.AVCLevel2 to 20, CodecProfileLevel.AVCLevel21 to 21,
    CodecProfileLevel.AVCLevel22 to 22, CodecProfileLevel.AVCLevel3 to 30, CodecProfileLevel.AVCLevel31 to 31,
    CodecProfileLevel.AVCLevel32 to 32, CodecProfileLevel.AVCLevel4 to 40, CodecProfileLevel.AVCLevel41 to 41,
    CodecProfileLevel.AVCLevel42 to 42, CodecProfileLevel.AVCLevel5 to 50, CodecProfileLevel.AVCLevel51 to 51,
    CodecProfileLevel.AVCLevel52 to 52, CodecProfileLevel.AVCLevel6 to 60, CodecProfileLevel.AVCLevel61 to 61,
    CodecProfileLevel.AVCLevel62 to 62,
)

private val HEVC_LEVELS = mapOf(
    CodecProfileLevel.HEVCMainTierLevel1 to 30, CodecProfileLevel.HEVCHighTierLevel1 to 30,
    CodecProfileLevel.HEVCMainTierLevel2 to 60, CodecProfileLevel.HEVCHighTierLevel2 to 60,
    CodecProfileLevel.HEVCMainTierLevel21 to 63, CodecProfileLevel.HEVCHighTierLevel21 to 63,
    CodecProfileLevel.HEVCMainTierLevel3 to 90, CodecProfileLevel.HEVCHighTierLevel3 to 90,
    CodecProfileLevel.HEVCMainTierLevel31 to 93, CodecProfileLevel.HEVCHighTierLevel31 to 93,
    CodecProfileLevel.HEVCMainTierLevel4 to 120, CodecProfileLevel.HEVCHighTierLevel4 to 120,
    CodecProfileLevel.HEVCMainTierLevel41 to 123, CodecProfileLevel.HEVCHighTierLevel41 to 123,
    CodecProfileLevel.HEVCMainTierLevel5 to 150, CodecProfileLevel.HEVCHighTierLevel5 to 150,
    CodecProfileLevel.HEVCMainTierLevel51 to 153, CodecProfileLevel.HEVCHighTierLevel51 to 153,
    CodecProfileLevel.HEVCMainTierLevel52 to 156, CodecProfileLevel.HEVCHighTierLevel52 to 156,
    CodecProfileLevel.HEVCMainTierLevel6 to 180, CodecProfileLevel.HEVCHighTierLevel6 to 180,
    CodecProfileLevel.HEVCMainTierLevel61 to 183, CodecProfileLevel.HEVCHighTierLevel61 to 183,
    CodecProfileLevel.HEVCMainTierLevel62 to 186, CodecProfileLevel.HEVCHighTierLevel62 to 186,
)

private val VP9_LEVELS = mapOf(
    CodecProfileLevel.VP9Level1 to 10, CodecProfileLevel.VP9Level11 to 11, CodecProfileLevel.VP9Level2 to 20,
    CodecProfileLevel.VP9Level21 to 21, CodecProfileLevel.VP9Level3 to 30, CodecProfileLevel.VP9Level31 to 31,
    CodecProfileLevel.VP9Level4 to 40, CodecProfileLevel.VP9Level41 to 41, CodecProfileLevel.VP9Level5 to 50,
    CodecProfileLevel.VP9Level51 to 51, CodecProfileLevel.VP9Level52 to 52, CodecProfileLevel.VP9Level6 to 60,
    CodecProfileLevel.VP9Level61 to 61, CodecProfileLevel.VP9Level62 to 62,
)

// AV1's levels in order: 2.0 is index 0, then 2.1 to 7.3.
private val AV1_LEVELS = listOf(
    CodecProfileLevel.AV1Level2, CodecProfileLevel.AV1Level21, CodecProfileLevel.AV1Level22,
    CodecProfileLevel.AV1Level23, CodecProfileLevel.AV1Level3, CodecProfileLevel.AV1Level31,
    CodecProfileLevel.AV1Level32, CodecProfileLevel.AV1Level33, CodecProfileLevel.AV1Level4,
    CodecProfileLevel.AV1Level41, CodecProfileLevel.AV1Level42, CodecProfileLevel.AV1Level43,
    CodecProfileLevel.AV1Level5, CodecProfileLevel.AV1Level51, CodecProfileLevel.AV1Level52,
    CodecProfileLevel.AV1Level53, CodecProfileLevel.AV1Level6, CodecProfileLevel.AV1Level61,
    CodecProfileLevel.AV1Level62, CodecProfileLevel.AV1Level63, CodecProfileLevel.AV1Level7,
    CodecProfileLevel.AV1Level71, CodecProfileLevel.AV1Level72, CodecProfileLevel.AV1Level73,
).withIndex().associate { (index, level) -> level to index }
