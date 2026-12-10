package dev.octave.player

import android.content.Context
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.view.Display
import android.view.Display.HdrCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowDisplay
import org.robolectric.shadows.ShadowMediaCodecList

private val PROFILE_7 = picture("dvhe.07.06")
private val PROFILE_8 = picture("dvhe.08.06")

// Whether the player would take a picture: refused, or played even if beyond what the decoder says it can.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(UnstableApi::class)
class DolbyVisionTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun start() {
        MediaCodecUtil.clearDecoderInfoCache()
        addDecoder("test.hevc.decoder", MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCProfileMain10)
    }

    @After
    fun stop() {
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
    }

    @Test
    fun refusesDolbyVisionThatTheOnlyDolbyVisionDecoderDoesNotList() {
        showOnScreen(HdrCapabilities.HDR_TYPE_DOLBY_VISION, HdrCapabilities.HDR_TYPE_HDR10)
        addDecoder("test.dv.decoder", MimeTypes.VIDEO_DOLBY_VISION, CodecProfileLevel.DolbyVisionProfileDvheStn)

        assertEquals(C.FORMAT_UNSUPPORTED_SUBTYPE, support(PROFILE_7))
    }

    @Test
    fun playsDolbyVisionOnADecoderThatListsItsProfile() {
        showOnScreen(HdrCapabilities.HDR_TYPE_DOLBY_VISION)
        addDecoder("test.dv.decoder", MimeTypes.VIDEO_DOLBY_VISION, CodecProfileLevel.DolbyVisionProfileDvheDtb)

        assertEquals(C.FORMAT_HANDLED, support(PROFILE_7))
    }

    @Test
    fun onATvWithoutDolbyVisionPlaysProfile8sBaseLayerAndRefusesProfile7() {
        showOnScreen(HdrCapabilities.HDR_TYPE_HDR10)
        addDecoder("test.dv.decoder", MimeTypes.VIDEO_DOLBY_VISION, CodecProfileLevel.DolbyVisionProfileDvheDtb)

        assertNotEquals(C.FORMAT_UNSUPPORTED_SUBTYPE, support(PROFILE_8))
        assertEquals(C.FORMAT_UNSUPPORTED_SUBTYPE, support(PROFILE_7))
    }

    private fun support(format: Format): Int {
        val decoders = Decoders(context, Screen(context))
        val renderer = MediaCodecVideoRenderer.Builder(context).setMediaCodecSelector(decoders).build()
        return RendererCapabilities.getFormatSupport(DolbyVisionGuard(renderer, decoders).capabilities.supportsFormat(format))
    }

    private fun showOnScreen(vararg hdrTypes: Int) {
        shadowOf(ShadowDisplay.getDefaultDisplay()).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.1f, *hdrTypes)
    }

    private fun addDecoder(name: String, mime: String, profile: Int) {
        val level = CodecProfileLevel().apply {
            this.profile = profile
            level = if (mime == MimeTypes.VIDEO_DOLBY_VISION) CodecProfileLevel.DolbyVisionLevelUhd60 else CodecProfileLevel.HEVCMainTierLevel51
        }
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(MediaFormat.createVideoFormat(mime, 3840, 2160))
            .setProfileLevels(arrayOf(level))
            .setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible))
            .build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName(name).setCapabilities(capabilities).build())
        MediaCodecUtil.clearDecoderInfoCache()
    }
}

// An HDR10 base layer, as profiles 7 and 8.1 carry.
@OptIn(UnstableApi::class)
private fun picture(codecs: String): Format {
    val hdr10 = ColorInfo.Builder()
        .setColorSpace(C.COLOR_SPACE_BT2020)
        .setColorTransfer(C.COLOR_TRANSFER_ST2084)
        .setColorRange(C.COLOR_RANGE_LIMITED)
        .build()
    return Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
        .setCodecs(codecs)
        .setWidth(1920)
        .setHeight(1080)
        .setColorInfo(hdr10)
        .build()
}
