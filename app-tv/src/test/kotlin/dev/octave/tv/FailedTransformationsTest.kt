package dev.octave.tv

import dev.octave.contract.CannotPlay
import dev.octave.contract.DeviceStatement
import dev.octave.contract.FailedTransformation
import dev.octave.contract.VideoCapability
import dev.octave.tv.player.failedTransformationEntry
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val FIRST_SERVER = "https://one.example/".toHttpUrl()
private val SECOND_SERVER = "https://other.example/".toHttpUrl()
private val HDR10_TRANSFORM = FailedTransformation(versionId = "ver-1", from = "7.6", to = "hdr10")
private val DV81_TRANSFORM = FailedTransformation(versionId = "ver-1", from = "7.6", to = "8.1")
private val BASE_VIDEO = VideoCapability(
    codec = "hevc",
    dolbyVisionProfiles = emptyList(),
    interlaced = false,
    maxFrameRate = 60.0,
    maxHeight = 2160,
    maxLevel = 153,
    maxWidth = 3840,
    profiles = listOf("main-10"),
    ranges = listOf("sdr", "hdr10"),
)

class FailedTransformationsTest {
    private val statement = DeviceStatement(delivery = listOf("file", "hls"), video = listOf(BASE_VIDEO))

    @Test
    fun recordsTransformationFailurePerServerWithoutTouchingCannotPlay() {
        val paths = FailedPaths()
        paths.failedTransformation(FIRST_SERVER, HDR10_TRANSFORM, statement)

        val onFirst = paths.stated(FIRST_SERVER, statement)
        val onSecond = paths.stated(SECOND_SERVER, statement)
        assertEquals(listOf(HDR10_TRANSFORM), onFirst.failedTransformations)
        assertNull(onFirst.cannotPlay)
        assertNull(onSecond.failedTransformations)
        assertNull(onSecond.cannotPlay)
    }

    @Test
    fun forgetsTransformationFailureWhenVideoCapabilitiesChange() {
        val paths = FailedPaths()
        paths.failedTransformation(FIRST_SERVER, HDR10_TRANSFORM, statement)

        val same = statement.copy(video = listOf(BASE_VIDEO.copy()))
        val changed = statement.copy(video = listOf(BASE_VIDEO.copy(maxFrameRate = 30.0)))

        assertEquals(listOf(HDR10_TRANSFORM), paths.stated(FIRST_SERVER, same).failedTransformations)
        assertNull(paths.stated(FIRST_SERVER, changed).failedTransformations)
    }

    @Test
    fun clearsOnlyMatchingTransformationOnSuccess() {
        val paths = FailedPaths()
        val cannotPlay = CannotPlay(trackId = null, versionId = "ver-1")
        paths.failed(FIRST_SERVER, cannotPlay, statement)
        paths.failedTransformation(FIRST_SERVER, HDR10_TRANSFORM, statement)
        paths.failedTransformation(FIRST_SERVER, DV81_TRANSFORM, statement)

        paths.played(FIRST_SERVER, "ver-1", PICTURE_AS_IT_IS)
        assertEquals(listOf(HDR10_TRANSFORM, DV81_TRANSFORM), paths.stated(FIRST_SERVER, statement).failedTransformations)
        assertNull(paths.stated(FIRST_SERVER, statement).cannotPlay)

        paths.failed(FIRST_SERVER, cannotPlay, statement)
        paths.transformationPlayed(FIRST_SERVER, HDR10_TRANSFORM)
        val stated = paths.stated(FIRST_SERVER, statement)
        assertEquals(listOf(DV81_TRANSFORM), stated.failedTransformations)
        assertEquals(listOf(cannotPlay), stated.cannotPlay)
    }

    @Test
    fun deduplicatesIdenticalTransformationFailure() {
        val paths = FailedPaths()
        paths.failedTransformation(FIRST_SERVER, HDR10_TRANSFORM, statement)
        paths.failedTransformation(FIRST_SERVER, HDR10_TRANSFORM, statement)

        assertEquals(listOf(HDR10_TRANSFORM), paths.stated(FIRST_SERVER, statement).failedTransformations)
    }

    @Test
    fun parsesValidTransformLabelsAndRejectsMalformedOnes() {
        assertEquals(HDR10_TRANSFORM, failedTransformationEntry("ver-1", "7.6->hdr10"))
        assertEquals(DV81_TRANSFORM, failedTransformationEntry("ver-1", "7.6->8.1"))
        assertNull(failedTransformationEntry("ver-1", null))
        assertNull(failedTransformationEntry("ver-1", ""))
        assertNull(failedTransformationEntry("ver-1", "7.6"))
        assertNull(failedTransformationEntry("ver-1", "->hdr10"))
        assertNull(failedTransformationEntry("ver-1", "7.6->"))
    }
}
