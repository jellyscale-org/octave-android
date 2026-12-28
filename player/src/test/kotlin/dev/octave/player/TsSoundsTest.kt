package dev.octave.player

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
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

private const val AAC_DECODER = "test.aac"
private const val H264_DECODER = "test.h264"
private const val DECODED_BYTES = 2048

/**
 * MPEG-TS tone files made with ffmpeg. `crossed-pids.ts` has English AAC then French AAC in the program table,
 * with the French one on the lower PID, so Media3 lists it first. `alike-sounds.ts` is the same with both English.
 * `unread-first.ts` has English SMPTE 302M, which Media3 can't read, then French AAC. `unread-only.ts` has a red
 * H.264 picture and that English sound alone. `empty-entry.ts` names English, French and German sounds in its program
 * table and carries nothing for the French one. `two-programs.ts` has an English sound in one program and a French
 * one in another.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TsSoundsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        addAacDecoder()
        addPictureDecoder()
        player = VideoPlayer(context, okhttp3.OkHttpClient())
    }

    @After
    fun stop() {
        player.release()
        ShadowMediaCodec.clearCodecs()
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
    }

    @Test
    fun eachSoundCarriesItsPlaceInTheProgramTable() {
        open("crossed-pids.ts")

        assertEquals(listOf("1" to "fr", "0" to "en"), sounds().map { it.fileId to it.language })
    }

    @Test
    fun soundsAlikeInLanguageAndChannelsStillHaveTheirOwnPlaces() {
        open("alike-sounds.ts")

        assertEquals(listOf("1", "0"), sounds().map { it.fileId })
    }

    @Test
    fun aSoundThePlayerCantReadKeepsItsPlaceAndIsNeverTheOnePlaying() {
        open("unread-first.ts")

        assertEquals(listOf("0" to "en", "1" to "fr"), sounds().map { it.fileId to it.language })
        assertEquals(listOf(false, true), sounds().map { it.supported })
        assertEquals(listOf(false, true), sounds().map { it.selected })
    }

    // The picture plays, as it did before the unreadable sound was listed.
    @Test
    fun aFilmWhoseOnlySoundCantBeReadStillPlays() {
        open("unread-only.ts")

        assertEquals(listOf("0" to false), sounds().map { it.fileId to it.supported })
        assertNull(player.state.failure)
    }

    // Media3 can't prepare a file with such an entry, so its reader is driven alone here.
    @Test
    fun aSoundNamedWithoutDataStillHoldsItsPlace() {
        val places = formatsRead("empty-entry.ts").map { it.id?.substringBefore('/') to it.language }

        assertEquals(listOf("0" to "en", "2" to "de"), places)
    }

    // A server that counts both programs' sounds then sends another count, and no sound is taken for certain.
    @Test
    fun onlyTheFirstProgramsSoundsAreListed() {
        open("two-programs.ts")

        assertEquals(listOf("0" to "en"), sounds().map { it.fileId to it.language })
    }

    private fun sounds() = player.state.audioTracks

    // Every track's format, as the app's file readers hand them on.
    private fun formatsRead(name: String): List<Format> {
        val bytes = checkNotNull(javaClass.getResource("/$name")).readBytes()
        val source = ByteArrayDataSource(bytes).apply { open(DataSpec(Uri.EMPTY)) }
        val input = DefaultExtractorInput(source, 0, C.LENGTH_UNSET.toLong())
        val formats = sortedMapOf<Int, Format>()
        val output = object : ExtractorOutput {
            override fun track(id: Int, type: Int) = object : TrackOutput by DiscardingTrackOutput() {
                override fun format(format: Format) {
                    formats[id] = format
                }
            }

            override fun endTracks() = Unit

            override fun seekMap(seekMap: SeekMap) = Unit
        }
        val extractor = Extractors.createExtractors().first { it.sniff(input).also { input.resetPeekPosition() } }
        extractor.init(output)
        val position = PositionHolder()
        while (extractor.read(input, position) == Extractor.RESULT_CONTINUE) Unit
        return formats.values.toList()
    }

    private fun open(name: String) {
        val file = folder.newFile()
        file.writeBytes(checkNotNull(javaClass.getResource("/$name")).readBytes())
        player.load(Media(Uri.fromFile(file).toString()))
        player.pause()
        waitUntil(player) { player.state.audioTracks.isNotEmpty() || player.state.failure != null }
    }

    private fun addPictureDecoder() {
        val format = MediaFormat.createVideoFormat(MimeTypes.VIDEO_H264, 64, 64)
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(format)
            .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
            .build()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName(H264_DECODER).setCapabilities(capabilities).build(),
        )
        val blank = ShadowMediaCodec.CodecConfig(64 * 1024, 64 * 64 * 3 / 2) { input, _ -> input.position(input.limit()) }
        ShadowMediaCodec.addDecoder(H264_DECODER, blank)
    }

    private fun addAacDecoder() {
        val format = MediaFormat.createAudioFormat("audio/mp4a-latm", 32_000, 1)
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format).build()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName(AAC_DECODER).setCapabilities(capabilities).build(),
        )
        val silence = ShadowMediaCodec.CodecConfig(64 * 1024, 64 * 1024) { input, output ->
            input.position(input.limit())
            output.put(ByteArray(DECODED_BYTES))
        }
        ShadowMediaCodec.addDecoder(AAC_DECODER, silence)
        MediaCodecUtil.clearDecoderInfoCache()
    }
}
