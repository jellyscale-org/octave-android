package dev.octave.player

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.os.Build
import android.os.Looper
import android.view.Display
import android.view.Display.HdrCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDisplay
import org.robolectric.shadows.ShadowDisplayManagerGlobal
import org.robolectric.shadows.ShadowMediaCodecList

@RunWith(RobolectricTestRunner::class)
@OptIn(UnstableApi::class)
class CapabilitiesTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @After
    fun stop() {
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
    }

    @Test
    @Config(sdk = [24, 36])
    fun reportsTheDecodersTheDisplaysHdrAndTheSoundSystemsFormats() {
        addHevcDecoder()
        shadowOf(ShadowDisplay.getDefaultDisplay()).setDisplayHdrCapabilities(
            Display.DEFAULT_DISPLAY, 1000f, 500f, 0.1f, HdrCapabilities.HDR_TYPE_HDR10, HdrCapabilities.HDR_TYPE_HLG,
        )
        plugReceiver(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS)

        val capabilities = deviceCapabilities(context)

        val hevc = capabilities.videoDecoders.single()
        assertEquals(listOf(MimeTypes.VIDEO_H265, "OMX.test.hevc.decoder"), listOf(hevc.format, hevc.name))
        // Main 10 is listed twice, plain and as HDR10: it is one profile that names HDR10.
        val level = CodecProfileLevel.HEVCMainTierLevel51
        val profiles = listOf(
            VideoProfile("Main", level = level),
            VideoProfile("Main 10", level = level, ranges = setOf(DynamicRange.HDR10)),
        )
        assertEquals(profiles, hevc.profiles)
        val hardwareKnown = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        assertEquals(true.takeIf { hardwareKnown }, hevc.hardware)
        assertEquals(listOf(DynamicRange.HDR10, DynamicRange.HLG), capabilities.displayRanges)
        assertEquals(listOf(MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_DTS), capabilities.passthrough)
    }

    // Before Android 10 the platform does not say, but a software decoder is still known by its name.
    @Test
    @Config(sdk = [24, 36])
    fun reportsASoftwareDecoderAsNotHardware() {
        addDecoder(
            "OMX.google.hevc.decoder",
            MimeTypes.VIDEO_H265,
            CodecProfileLevel.HEVCMainTierLevel51,
            CodecProfileLevel.HEVCProfileMain10,
            hardware = false,
        )

        assertEquals(false, deviceCapabilities(context).videoDecoders.single().hardware)
    }

    // The Dolby Vision decoder is a decoder of its own: its profiles are named by number, as the statement reads them.
    @Test
    @Config(sdk = [36])
    fun reportsADolbyVisionDecoderByTheNumbersOfItsProfiles() {
        addDecoder(
            "test.dolby.decoder",
            MimeTypes.VIDEO_DOLBY_VISION,
            CodecProfileLevel.DolbyVisionLevelUhd60,
            CodecProfileLevel.DolbyVisionProfileDvheStn,
            CodecProfileLevel.DolbyVisionProfileDvheSt,
        )

        val dolby = deviceCapabilities(context).videoDecoders.single()

        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, dolby.format)
        assertEquals(listOf("5", "8"), dolby.profiles.map { it.name })
    }

    @Test
    @Config(sdk = [36])
    fun reportsNoHdrAndNoPassthroughWhereNoneIsReported() {
        val capabilities = deviceCapabilities(context)

        assertEquals(emptyList<DynamicRange>(), capabilities.displayRanges)
        assertEquals(emptyList<String>(), capabilities.passthrough)
    }

    @Test
    @Config(sdk = [36])
    fun leavesOutHdrTheViewerSwitchedOff() {
        shadowOf(ShadowDisplay.getDefaultDisplay()).setDisplayHdrCapabilities(
            Display.DEFAULT_DISPLAY, 1000f, 500f, 0.1f, HdrCapabilities.HDR_TYPE_HDR10, HdrCapabilities.HDR_TYPE_DOLBY_VISION,
        )
        switchOffInSettings(HdrCapabilities.HDR_TYPE_DOLBY_VISION)

        assertEquals(listOf(DynamicRange.HDR10), deviceCapabilities(context).displayRanges)
    }

    // Android's own setting, which Robolectric offers no direct way to change.
    private fun switchOffInSettings(vararg hdrTypes: Int) {
        // Android's display manager is hidden from apps, so it is reached by name.
        val global: Any = ShadowDisplayManagerGlobal::class.java.getMethod("getInstance").invoke(null)
        val info = global.javaClass.getMethod("getDisplayInfo", Int::class.java).invoke(global, Display.DEFAULT_DISPLAY)
        info.javaClass.getField("userDisabledHdrTypes").set(info, hdrTypes)
        val shadow = Shadow.extract<Any>(global)
        ShadowDisplayManagerGlobal::class.java.getDeclaredMethod("changeDisplay", Int::class.java, info.javaClass)
            .apply { isAccessible = true }
            .invoke(shadow, Display.DEFAULT_DISPLAY, info)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun addHevcDecoder() = addDecoder(
        "OMX.test.hevc.decoder",
        MimeTypes.VIDEO_H265,
        CodecProfileLevel.HEVCMainTierLevel51,
        CodecProfileLevel.HEVCProfileMain,
        CodecProfileLevel.HEVCProfileMain10,
        CodecProfileLevel.HEVCProfileMain10HDR10,
    )

    private fun addDecoder(name: String, format: String, level: Int, vararg profiles: Int, hardware: Boolean = true) {
        val profileLevels = profiles.map { profile ->
            CodecProfileLevel().apply { this.profile = profile; this.level = level }
        }
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(MediaFormat.createVideoFormat(format, 3840, 2160))
            .setProfileLevels(profileLevels.toTypedArray())
            .setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible))
            .build()
        val decoder = MediaCodecInfoBuilder.newBuilder()
            .setName(name)
            .setIsHardwareAccelerated(hardware)
            .setIsSoftwareOnly(!hardware)
            .setCapabilities(capabilities)
            .build()
        ShadowMediaCodecList.addCodec(decoder)
        MediaCodecUtil.clearDecoderInfoCache()
    }

    @Suppress("DEPRECATION")
    private fun plugReceiver(vararg encodings: Int) {
        val plug = Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG)
            .putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1)
            .putExtra(AudioManager.EXTRA_ENCODINGS, encodings)
        context.sendStickyBroadcast(plug)
    }
}
