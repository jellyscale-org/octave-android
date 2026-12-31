package dev.octave.player

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(UnstableApi::class)
class Profile7To81PlayerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()

    @After
    fun cleanUp() {
        ShadowMediaCodec.clearCodecs()
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
    }

    @Test
    fun decodersRejectsConversionWithoutDolbyVisionDisplayOrWithNativeProfile7() {
        addDolbyVisionDecoder(
            "test.dv.p8",
            CodecProfileLevel.DolbyVisionProfileDvheSt,
        )
        val decoders = Decoders(context, Screen(context))
        assertFalse(decoders.canConvertProfile7To81())

        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
        addDolbyVisionDecoder(
            "test.dv.p7p8",
            CodecProfileLevel.DolbyVisionProfileDvheDtb,
            CodecProfileLevel.DolbyVisionProfileDvheSt,
        )
        assertFalse(decoders.canConvertProfile7To81())
    }

    @Test
    fun playerPublishesFallbackFactsWhenConversionWasAskedButCannotStart() {
        val file = folder.newFile("film-23.976.mkv")
        checkNotNull(javaClass.classLoader?.getResourceAsStream("film-23.976.mkv"))
            .use { input -> file.outputStream().use { input.copyTo(it) } }

        val player = VideoPlayer(context, OkHttpClient())
        try {
            player.load(
                Media(
                    link = Uri.fromFile(file).toString(),
                    dolbyVisionProfile7Mode = DolbyVisionProfile7Mode.MEL_TO_8_1,
                ),
            )
            val fallback = player.state.dolbyVisionFallback
            assertNotNull(fallback)
            assertTrue(fallback!!.fellBackToHdr10)
            assertEquals("Device cannot convert Profile 7 to 8.1", fallback.fallbackReason)
        } finally {
            player.release()
        }
    }

    private fun addDolbyVisionDecoder(name: String, vararg profiles: Int) {
        val format = MediaFormat.createVideoFormat(MimeTypes.VIDEO_DOLBY_VISION, 3840, 2160)
        val levels = profiles.map { profile ->
            CodecProfileLevel().apply {
                this.profile = profile
                this.level = CodecProfileLevel.DolbyVisionLevelUhd60
            }
        }.toTypedArray()
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(format)
            .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
            .setProfileLevels(levels)
            .build()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName(name).setCapabilities(capabilities).build(),
        )
        MediaCodecUtil.clearDecoderInfoCache()
    }
}
