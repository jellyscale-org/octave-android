@file:OptIn(UnstableApi::class)

package dev.octave.player

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi

// Names are ffprobe's, as most servers report them. A profile not listed is left unnamed. A profile the platform lists
// for HDR names that range too: HDR10+ carries HDR10 under it.
private fun named(name: String, vararg ranges: DynamicRange) = VideoProfile(name, ranges = ranges.toSet())

private fun deep(name: String, bitDepth: Int, vararg ranges: DynamicRange) =
    VideoProfile(name, bitDepth, ranges = ranges.toSet())

private fun dolbyVision(profile: Int) = VideoProfile(profile.toString())

// The platform's profile constants are compile-time numbers, so naming them works on every version.
@Suppress("InlinedApi")
private val PROFILES: Map<String, Map<Int, VideoProfile>> = mapOf(
    MimeTypes.VIDEO_H264 to mapOf(
        CodecProfileLevel.AVCProfileConstrainedBaseline to named("Constrained Baseline"),
        CodecProfileLevel.AVCProfileBaseline to named("Baseline"),
        CodecProfileLevel.AVCProfileMain to named("Main"),
        CodecProfileLevel.AVCProfileExtended to named("Extended"),
        CodecProfileLevel.AVCProfileHigh to named("High"),
        CodecProfileLevel.AVCProfileHigh10 to named("High 10"),
    ),
    MimeTypes.VIDEO_H265 to mapOf(
        CodecProfileLevel.HEVCProfileMain to named("Main"),
        CodecProfileLevel.HEVCProfileMain10 to named("Main 10"),
        CodecProfileLevel.HEVCProfileMain10HDR10 to named("Main 10", DynamicRange.HDR10),
        CodecProfileLevel.HEVCProfileMain10HDR10Plus to named("Main 10", DynamicRange.HDR10, DynamicRange.HDR10_PLUS),
        CodecProfileLevel.HEVCProfileMainStill to named("Main Still Picture"),
    ),
    MimeTypes.VIDEO_AV1 to mapOf(
        CodecProfileLevel.AV1ProfileMain8 to deep("Main", 8),
        CodecProfileLevel.AV1ProfileMain10 to deep("Main", 10),
        CodecProfileLevel.AV1ProfileMain10HDR10 to deep("Main", 10, DynamicRange.HDR10),
        CodecProfileLevel.AV1ProfileMain10HDR10Plus to deep("Main", 10, DynamicRange.HDR10, DynamicRange.HDR10_PLUS),
    ),
    MimeTypes.VIDEO_VP9 to mapOf(
        CodecProfileLevel.VP9Profile0 to deep("Profile 0", 8),
        CodecProfileLevel.VP9Profile1 to deep("Profile 1", 8),
        CodecProfileLevel.VP9Profile2 to deep("Profile 2", 10),
        CodecProfileLevel.VP9Profile2HDR to deep("Profile 2", 10, DynamicRange.HDR10),
        CodecProfileLevel.VP9Profile2HDR10Plus to deep("Profile 2", 10, DynamicRange.HDR10, DynamicRange.HDR10_PLUS),
        CodecProfileLevel.VP9Profile3 to deep("Profile 3", 10),
        CodecProfileLevel.VP9Profile3HDR to deep("Profile 3", 10, DynamicRange.HDR10),
        CodecProfileLevel.VP9Profile3HDR10Plus to deep("Profile 3", 10, DynamicRange.HDR10, DynamicRange.HDR10_PLUS),
    ),
    MimeTypes.VIDEO_DOLBY_VISION to mapOf(
        CodecProfileLevel.DolbyVisionProfileDvheDtr to dolbyVision(4),
        CodecProfileLevel.DolbyVisionProfileDvheStn to dolbyVision(5),
        CodecProfileLevel.DolbyVisionProfileDvheDth to dolbyVision(6),
        CodecProfileLevel.DolbyVisionProfileDvheDtb to dolbyVision(7),
        CodecProfileLevel.DolbyVisionProfileDvheSt to dolbyVision(8),
        CodecProfileLevel.DolbyVisionProfileDvavSe to dolbyVision(9),
        CodecProfileLevel.DolbyVisionProfileDvav110 to dolbyVision(10),
    ),
    MimeTypes.VIDEO_MPEG2 to mapOf(
        CodecProfileLevel.MPEG2ProfileSimple to named("Simple"),
        CodecProfileLevel.MPEG2ProfileMain to named("Main"),
        CodecProfileLevel.MPEG2ProfileHigh to named("High"),
    ),
    MimeTypes.VIDEO_MP4V to mapOf(
        CodecProfileLevel.MPEG4ProfileSimple to named("Simple Profile"),
        CodecProfileLevel.MPEG4ProfileAdvancedSimple to named("Advanced Simple Profile"),
    ),
)

internal fun videoProfile(format: String, constant: Int): VideoProfile? = PROFILES[format]?.get(constant)
