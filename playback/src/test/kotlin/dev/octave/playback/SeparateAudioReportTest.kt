package dev.octave.playback

import dev.octave.contract.AudioHLSRendition
import dev.octave.contract.DeviceStatement
import dev.octave.contract.How
import dev.octave.contract.HowPicture
import dev.octave.contract.HowSound
import dev.octave.contract.Playback
import dev.octave.contract.TrackDelivery
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

private const val RENDITION_EN = "track.0.aac"
private const val RENDITION_FR = "track.1.aac"
private const val PLAYBACK_LINK = "/api/stream/v1/playbacks/q3J8vX0bF2kT9mN4wZ7cH1sL6pR5yE8uA0dG3jK2nB4/main.m3u8"

class SeparateAudioReportTest {
    private val address = (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address

    private fun separatePlayback(id: String = "pb-1"): Playback = Playback(
        audio = listOf(
            TrackDelivery(
                delivery = "separate-stream",
                fileOrder = null,
                hlsRenditions = listOf(
                    AudioHLSRendition(channels = 2, codec = "aac", groupId = "audio-aac", hlsRenditionId = RENDITION_EN, name = "English"),
                ),
                reason = null,
                trackId = "track.0",
            ),
            TrackDelivery(
                delivery = "separate-stream",
                fileOrder = null,
                hlsRenditions = listOf(
                    AudioHLSRendition(channels = 2, codec = "aac", groupId = "audio-aac", hlsRenditionId = RENDITION_FR, name = "French"),
                ),
                reason = null,
                trackId = "track.1",
            ),
        ),
        chosen = null,
        delivery = "hls",
        endsAfterSilenceMs = 120_000,
        fileStartMs = 0,
        how = How(
            `as` = "converted",
            picture = HowPicture(codec = "h264", hdr = "sdr", height = 1080, sent = "as-it-is", shown = "sdr", width = 1920),
            sound = HowSound(channels = 2, codec = "aac", sent = "converted"),
            why = emptyList(),
        ),
        id = id,
        lengthMs = 60_000,
        link = PLAYBACK_LINK,
        mimeType = "application/vnd.apple.mpegurl",
        reportEveryMs = 10_000,
        selectedAudioTrackId = "track.0",
        startMs = 0,
        streamStartMs = 0,
        subtitles = emptyList(),
        titleId = "film-1",
        versionId = "ver-1",
    )

    private fun combinedPlayback(): Playback = separatePlayback().copy(
        audio = listOf(TrackDelivery(delivery = "in-stream", fileOrder = null, reason = null, trackId = "track.0")),
    )

    private val json = Json { encodeDefaults = true }

    private fun sessionWith(server: FakeServer, clock: FakeClock, playback: Playback): PlaybackSession {
        server.startAnswer = { _, _ ->
            ServerAnswer.Answer(201, json.encodeToString(Playback.serializer(), playback))
        }
        return PlaybackSession(
            calls = server,
            server = address,
            clock = clock,
            target = PlaybackTarget("film-1"),
            device = { DeviceStatement(delivery = listOf("hls")) },
            onState = {},
        )
    }

    @Test
    fun sendsHlsRenditionIdOnEverySeparateStreamReportAndNeverAudioTrackId() {
        val clock = FakeClock()
        val server = FakeServer(clock).apply {
            identityAnswer = {
                ServerAnswer.Answer(
                    200,
                    """{"service":"jellyscale","release":"1.0.0","versions":[{"version":"v1","operations":[],""" +
                        """"optionalFields":{"reportPlayback":["hlsRenditionId"]}}]}""",
                )
            }
        }
        val session = sessionWith(server, clock, separatePlayback())
        session.start()

        val fullLink = "https://media.example.com$PLAYBACK_LINK"
        session.changed(PlayerPoint(positionMs = 1_000L, paused = false, link = fullLink, hlsRenditionId = RENDITION_EN))
        clock.now = 10_000L
        session.tick(PlayerPoint(positionMs = 11_000L, paused = true, link = fullLink, hlsRenditionId = RENDITION_FR))

        assertEquals(2, server.reportBodies.size)
        assertEquals(RENDITION_EN, server.reportBodies[0]["hlsRenditionId"]?.jsonPrimitive?.content)
        assertEquals(RENDITION_FR, server.reportBodies[1]["hlsRenditionId"]?.jsonPrimitive?.content)
        server.reportBodies.forEach { assertFalse("audioTrackId" in it) }
    }

    @Test
    fun omitsHlsRenditionIdWhenIdentityOptionalFieldsDoesNotListIt() {
        val clock = FakeClock()
        val server = FakeServer(clock).apply {
            identityAnswer = {
                ServerAnswer.Answer(
                    200,
                    """{"service":"jellyscale","release":"1.0.0","versions":[{"version":"v1","operations":[],""" +
                        """"optionalFields":{"reportPlayback":[]}}]}""",
                )
            }
        }
        val session = sessionWith(server, clock, separatePlayback())
        session.start()

        session.changed(PlayerPoint(positionMs = 1_000L, paused = false, link = "https://media.example.com$PLAYBACK_LINK", hlsRenditionId = RENDITION_EN))

        assertNull(server.reportBodies.single()["hlsRenditionId"])
        assertFalse("audioTrackId" in server.reportBodies.single())
    }

    @Test
    fun sendsHlsRenditionIdWhenIdentityOmitsOptionalFields() {
        val clock = FakeClock()
        val server = FakeServer(clock).apply {
            identityAnswer = {
                ServerAnswer.Answer(200, """{"service":"jellyscale","release":"1.0.0","versions":[{"version":"v1","operations":[]}]}""")
            }
        }
        val session = sessionWith(server, clock, separatePlayback())
        session.start()

        session.changed(PlayerPoint(positionMs = 1_000L, paused = false, link = "https://media.example.com$PLAYBACK_LINK", hlsRenditionId = RENDITION_EN))

        assertEquals(RENDITION_EN, server.reportBodies.single()["hlsRenditionId"]?.jsonPrimitive?.content)
    }

    @Test
    fun combinedStreamOmitsHlsRenditionIdAndDoesNotQueryIdentity() {
        val clock = FakeClock()
        val server = FakeServer(clock)
        val session = sessionWith(server, clock, combinedPlayback())
        session.start()

        session.changed(PlayerPoint(positionMs = 1_000L, paused = false, link = "https://media.example.com$PLAYBACK_LINK", hlsRenditionId = RENDITION_EN))

        assertNull(server.reportBodies.single()["hlsRenditionId"])
        assertEquals(0, server.calls.count { it.path == identityPath })
    }
}
