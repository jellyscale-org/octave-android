package dev.octave.catalog

import dev.octave.contract.DeviceStatement
import dev.octave.contract.PictureFormat
import dev.octave.contract.UnconvertedPicturesRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureMarksTest {
    @Test
    fun pictureMarkMapsEveryKnownSizeAndRange() {
        assertEquals(PictureMark.FourK, pictureMarkOf(listOf(PictureFormat(hdr = "sdr", size = "4k"))))
        assertEquals(PictureMark.Hdr, pictureMarkOf(listOf(PictureFormat(hdr = "hdr10", size = "1080p"))))
        assertEquals(PictureMark.Hdr, pictureMarkOf(listOf(PictureFormat(hdr = "hdr10-plus", size = "720p"))))
        assertEquals(PictureMark.Hdr, pictureMarkOf(listOf(PictureFormat(hdr = "hlg", size = "sd"))))
        assertEquals(PictureMark.FourKHdr, pictureMarkOf(listOf(PictureFormat(hdr = "hdr10", size = "4k"))))
        assertEquals(PictureMark.DolbyVision, pictureMarkOf(listOf(PictureFormat(hdr = "dolby-vision", size = "1080p"))))
        assertEquals(
            PictureMark.FourKDolbyVision,
            pictureMarkOf(listOf(PictureFormat(hdr = "dolby-vision", size = "4k"))),
        )
    }

    @Test
    fun sdrBelow4kAndEmptyAnswerHaveNoMark() {
        assertNull(pictureMarkOf(emptyList()))
        assertNull(pictureMarkOf(listOf(PictureFormat(hdr = "sdr", size = "sd"))))
        assertNull(pictureMarkOf(listOf(PictureFormat(hdr = "sdr", size = "720p"))))
        assertNull(pictureMarkOf(listOf(PictureFormat(hdr = "sdr", size = "1080p"))))
    }

    @Test
    fun neverCombinesSizeAndRangeFromDifferentVersions() {
        val formats = listOf(
            PictureFormat(hdr = "sdr", size = "4k"),
            PictureFormat(hdr = "dolby-vision", size = "1080p"),
        )
        assertEquals(PictureMark.FourK, pictureMarkOf(formats))
    }

    @Test
    fun picksLargestSizeThenBestRangeEvenIfOutOfOrder() {
        val formats = listOf(
            PictureFormat(hdr = "sdr", size = "1080p"),
            PictureFormat(hdr = "hdr10", size = "4k"),
            PictureFormat(hdr = "dolby-vision", size = "4k"),
        )
        assertEquals(PictureMark.FourKDolbyVision, pictureMarkOf(formats))
    }

    @Test
    fun unknownSizeOrRangeOnBestSizeProducesNoMark() {
        assertNull(
            pictureMarkOf(
                listOf(
                    PictureFormat(hdr = "hdr10", size = "8k"),
                    PictureFormat(hdr = "hdr10", size = "4k"),
                ),
            ),
        )
        assertNull(
            pictureMarkOf(
                listOf(
                    PictureFormat(hdr = "hdr-future", size = "4k"),
                    PictureFormat(hdr = "hdr10", size = "4k"),
                ),
            ),
        )
        assertEquals(
            PictureMark.FourKHdr,
            pictureMarkOf(
                listOf(
                    PictureFormat(hdr = "hdr10", size = "4k"),
                    PictureFormat(hdr = "hdr-future", size = "1080p"),
                ),
            ),
        )
    }

    @Test
    fun unconvertedPicturesPostsRequestAndRejectsInvalidBatchSizes() {
        val calls = mutableListOf<Pair<String, String>>()
        val catalog = Catalog(
            object : ServerCall {
                override fun get(path: String, query: Map<String, String>) = ServerAnswer.NoAnswer

                override fun post(path: String, json: String): ServerAnswer {
                    calls.add(path to json)
                    return ServerAnswer.Answer(
                        200,
                        """{"titles":[{"id":"film-1","pictureFormats":[{"size":"4k","hdr":"hdr10"}]},""" +
                            """{"id":"film-2","pictureFormats":[]}]}""",
                    )
                }
            },
        )
        val device = DeviceStatement(delivery = listOf("file", "hls"))

        assertTrue(catalog.unconvertedPictures(UnconvertedPicturesRequest(device, titleIds = emptyList())) is CatalogResult.Failed)
        val tooMany = (1..51).map { "film-$it" }
        assertTrue(catalog.unconvertedPictures(UnconvertedPicturesRequest(device, titleIds = tooMany)) is CatalogResult.Failed)
        assertTrue(calls.isEmpty())

        val ok = catalog.unconvertedPictures(
            UnconvertedPicturesRequest(
                device = device,
                preferredAudioLanguage = "eng",
                titleIds = listOf("film-1", "film-2"),
            ),
        ) as CatalogResult.Ok
        assertEquals(1, calls.size)
        assertEquals("/api/v1/unconverted-pictures", calls.single().first)
        assertTrue(calls.single().second.contains(""""preferredAudioLanguage":"eng""""))
        assertEquals(listOf("film-1", "film-2"), ok.value.titles.map { it.id })
        assertEquals(PictureMark.FourKHdr, pictureMarkOf(ok.value.titles[0].pictureFormats))
        assertNull(pictureMarkOf(ok.value.titles[1].pictureFormats))
    }

    @Test
    fun aTitleIsListedInSdrOnlyWhereEveryPairIsSdr() {
        val sdr = PictureFormat(hdr = "sdr", size = "1080p")

        assertTrue(listsOnlySdr(listOf(sdr, PictureFormat(hdr = "sdr", size = "4k"))))
        assertFalse(listsOnlySdr(listOf(sdr, PictureFormat(hdr = "hdr10", size = "4k"))))
        assertFalse(listsOnlySdr(listOf(sdr, PictureFormat(hdr = "a-new-range", size = "4k"))))
        assertFalse(listsOnlySdr(emptyList()))
        assertFalse(listsOnlySdr(null))
    }
}
