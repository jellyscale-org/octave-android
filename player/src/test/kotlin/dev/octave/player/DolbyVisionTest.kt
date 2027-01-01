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

private val PROFILE_5 = picture("dvhe.05.06", colorInfo = null)
private val PROFILE_7 = picture("dvhe.07.06")
private val PROFILE_7_FULL = picture("dvhe.07.06", colorRange = C.COLOR_RANGE_FULL)
private val PROFILE_8 = picture("dvhe.08.06")

// Whether Media3 1.12 falls back cleanly to HEVC HDR10 or refuses non-backward-compatible Dolby Vision streams.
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
    fun fallsBackToHevcForProfile7LimitedRangeWhenDvDecoderLacksProfile7() {
        showOnScreen(HdrCapabilities.HDR_TYPE_DOLBY_VISION, HdrCapabilities.HDR_TYPE_HDR10)
        addDecoder(
            "test.dv.decoder",
            MimeTypes.VIDEO_DOLBY_VISION,
            CodecProfileLevel.DolbyVisionProfileDvheStn,
            CodecProfileLevel.DolbyVisionProfileDvheSt,
        )
        val decoders = Decoders(context, Screen(context))

        assertEquals(C.FORMAT_HANDLED, support(PROFILE_7, decoders))
        val selected = MediaCodecUtil.getDecoderInfosSoftMatchFilteredByFormatSupport(context, decoders, PROFILE_7, false, false)
        assertEquals(listOf("test.hevc.decoder"), selected.map { it.name })
    }

    @Test
    fun playsProfile7LimitedRangeAndProfile8BaseLayerOnHdr10OnlyDisplay() {
        showOnScreen(HdrCapabilities.HDR_TYPE_HDR10)
        addDecoder("test.dv.decoder", MimeTypes.VIDEO_DOLBY_VISION, CodecProfileLevel.DolbyVisionProfileDvheDtb)
        val decoders = Decoders(context, Screen(context))

        assertEquals(C.FORMAT_HANDLED, support(PROFILE_7, decoders))
        assertEquals(C.FORMAT_HANDLED, support(PROFILE_8, decoders))
        val selected = MediaCodecUtil.getDecoderInfosSoftMatchFilteredByFormatSupport(context, decoders, PROFILE_7, false, false)
        assertEquals(listOf("test.hevc.decoder"), selected.map { it.name })
    }

    @Test
    fun playsProfile7OnDolbyVisionDecoderThatListsProfile7() {
        showOnScreen(HdrCapabilities.HDR_TYPE_DOLBY_VISION)
        addDecoder("test.dv.decoder", MimeTypes.VIDEO_DOLBY_VISION, CodecProfileLevel.DolbyVisionProfileDvheDtb)
        val decoders = Decoders(context, Screen(context))

        assertEquals(C.FORMAT_HANDLED, support(PROFILE_7, decoders))
        val selected = MediaCodecUtil.getDecoderInfosSoftMatchFilteredByFormatSupport(context, decoders, PROFILE_7, false, false)
        assertEquals("test.dv.decoder", selected.first().name)
    }

    @Test
    fun refusesProfile5WhenOnlyProfile8DolbyVisionDecoderExists() {
        showOnScreen(HdrCapabilities.HDR_TYPE_DOLBY_VISION, HdrCapabilities.HDR_TYPE_HDR10)
        addDecoder("test.dv.decoder", MimeTypes.VIDEO_DOLBY_VISION, CodecProfileLevel.DolbyVisionProfileDvheSt)

        assertEquals(C.FORMAT_UNSUPPORTED_SUBTYPE, support(PROFILE_5))
    }

    @Test
    fun refusesFullRangeProfile7WhenOnlyProfile8DolbyVisionDecoderExists() {
        showOnScreen(HdrCapabilities.HDR_TYPE_DOLBY_VISION, HdrCapabilities.HDR_TYPE_HDR10)
        addDecoder("test.dv.decoder", MimeTypes.VIDEO_DOLBY_VISION, CodecProfileLevel.DolbyVisionProfileDvheSt)

        assertEquals(C.FORMAT_UNSUPPORTED_SUBTYPE, support(PROFILE_7_FULL))
    }

    @Test
    fun mapsMlpaCodecStringToTrueHdMimeType() {
        assertEquals(MimeTypes.AUDIO_TRUEHD, MimeTypes.getMediaMimeType("mlpa"))
    }

    @Test
    fun handsProfile7ToDolbyVisionDecoderEvenWhenProfile7IsUnlistedInNativeModeOnly() {
        showOnScreen(HdrCapabilities.HDR_TYPE_DOLBY_VISION, HdrCapabilities.HDR_TYPE_HDR10)
        addDecoder(
            "test.dv.decoder",
            MimeTypes.VIDEO_DOLBY_VISION,
            CodecProfileLevel.DolbyVisionProfileDvheDtr,
            CodecProfileLevel.DolbyVisionProfileDvheStn,
            CodecProfileLevel.DolbyVisionProfileDvheSt,
            CodecProfileLevel.DolbyVisionProfileDvavSe,
        )
        val decoders = Decoders(context, Screen(context))
        val defaultSelected = MediaCodecUtil.getDecoderInfosSoftMatchFilteredByFormatSupport(context, decoders, PROFILE_7, false, false)
        assertEquals(listOf("test.hevc.decoder"), defaultSelected.map { it.name })

        // NATIVE mode bypasses Media3's profile filter and HEVC fallback, handing Profile 7 to the DV decoder anyway.
        val nativeSelected = selectVideoDecoders(
            context = context,
            requireDolbyVisionOnly = true,
            mediaCodecSelector = decoders,
            format = PROFILE_7,
            requiresSecureDecoder = false,
            tunneling = false,
            defaultSelection = { defaultSelected },
        )
        assertEquals(listOf("test.dv.decoder"), nativeSelected.map { it.name })

        // Every other mode keeps Media3's default selection unchanged.
        for (mode in listOf(DolbyVisionProfile7Mode.OFF, DolbyVisionProfile7Mode.MEL_TO_8_1, DolbyVisionProfile7Mode.ALL_TO_8_1)) {
            val selected = selectVideoDecoders(
                context = context,
                requireDolbyVisionOnly = usesNativeDolbyVisionOnly(mode),
                mediaCodecSelector = decoders,
                format = PROFILE_7,
                requiresSecureDecoder = false,
                tunneling = false,
                defaultSelection = { defaultSelected },
            )
            assertEquals("mode $mode must preserve default selection", listOf("test.hevc.decoder"), selected.map { it.name })
        }

        // Non-Dolby Vision tracks keep default selection even when NATIVE mode is on.
        val hevcTrack = PROFILE_7.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).build()
        val hevcSelected = selectVideoDecoders(
            context = context,
            requireDolbyVisionOnly = true,
            mediaCodecSelector = decoders,
            format = hevcTrack,
            requiresSecureDecoder = false,
            tunneling = false,
            defaultSelection = { defaultSelected },
        )
        assertEquals(listOf("test.hevc.decoder"), hevcSelected.map { it.name })
    }

    @Test
    fun returnsNoDecoderInNativeModeWhenDisplayLacksDolbyVision() {
        showOnScreen(HdrCapabilities.HDR_TYPE_HDR10)
        addDecoder(
            "test.dv.decoder",
            MimeTypes.VIDEO_DOLBY_VISION,
            CodecProfileLevel.DolbyVisionProfileDvheSt,
        )
        val decoders = Decoders(context, Screen(context))
        val defaultSelected = MediaCodecUtil.getDecoderInfosSoftMatchFilteredByFormatSupport(context, decoders, PROFILE_7, false, false)
        assertEquals(listOf("test.hevc.decoder"), defaultSelected.map { it.name })

        val nativeSelected = selectVideoDecoders(
            context = context,
            requireDolbyVisionOnly = true,
            mediaCodecSelector = decoders,
            format = PROFILE_7,
            requiresSecureDecoder = false,
            tunneling = false,
            defaultSelection = { defaultSelected },
        )
        assertEquals(emptyList<String>(), nativeSelected.map { it.name })
    }

    private fun support(format: Format, decoders: Decoders = Decoders(context, Screen(context))): Int {
        val renderer = MediaCodecVideoRenderer.Builder(context).setMediaCodecSelector(decoders).build()
        return RendererCapabilities.getFormatSupport(renderer.capabilities.supportsFormat(format))
    }

    private fun showOnScreen(vararg hdrTypes: Int) {
        shadowOf(ShadowDisplay.getDefaultDisplay()).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.1f, *hdrTypes)
    }

    private fun addDecoder(name: String, mime: String, vararg profiles: Int) {
        val levelValue = if (mime == MimeTypes.VIDEO_DOLBY_VISION) {
            CodecProfileLevel.DolbyVisionLevelUhd60
        } else {
            CodecProfileLevel.HEVCMainTierLevel51
        }
        val profileLevels = profiles.map { profile ->
            CodecProfileLevel().apply {
                this.profile = profile
                this.level = levelValue
            }
        }.toTypedArray()
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(MediaFormat.createVideoFormat(mime, 3840, 2160))
            .setProfileLevels(profileLevels)
            .setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible))
            .build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName(name).setCapabilities(capabilities).build())
        MediaCodecUtil.clearDecoderInfoCache()
    }
}

// Defaults to an HDR10 base layer, as profiles 7.6 and 8.1 carry.
@OptIn(UnstableApi::class)
private fun picture(
    codecs: String,
    colorRange: Int = C.COLOR_RANGE_LIMITED,
    colorInfo: ColorInfo? = ColorInfo.Builder()
        .setColorSpace(C.COLOR_SPACE_BT2020)
        .setColorTransfer(C.COLOR_TRANSFER_ST2084)
        .setColorRange(colorRange)
        .build(),
): Format = Format.Builder()
    .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
    .setCodecs(codecs)
    .setWidth(1920)
    .setHeight(1080)
    .setColorInfo(colorInfo)
    .build()
