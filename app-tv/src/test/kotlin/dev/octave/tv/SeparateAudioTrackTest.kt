package dev.octave.tv

import dev.octave.contract.DeviceStatement
import dev.octave.contract.Track
import dev.octave.playback.Clock
import dev.octave.playback.PlaybackCalls
import dev.octave.playback.PlaybackSession
import dev.octave.playback.PlaybackState
import dev.octave.playback.PlaybackTarget
import dev.octave.playback.ServerAnswer
import dev.octave.playback.StartedPlayback
import dev.octave.player.AudioTrack
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.tv.player.ServerAudio
import dev.octave.tv.player.playingTrackId
import dev.octave.tv.player.selectedAudioRenditionIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val LINK = "/api/stream/v1/playbacks/q3J8vX0bF2kT9mN4wZ7cH1sL6pR5yE8uA0dG3jK2nB4/main.m3u8"

class SeparateAudioTrackTest {
    private val server = (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address

    private fun audioTrack(id: String) = Track(
        audioDescription = false,
        beside = false,
        channels = 2,
        codec = "aac",
        commentary = false,
        default = false,
        forced = false,
        hearingImpaired = false,
        id = id,
        image = false,
        kind = "audio",
        language = "eng",
        text = false,
        title = "English",
    )

    private fun separateStarted(selected: String? = "t2"): StartedPlayback {
        val selectedJson = selected?.let { "\"$it\"" } ?: "null"
        val encoded = """
            {
              "audio": [
                {
                  "delivery": "separate-stream",
                  "fileOrder": null,
                  "hlsRenditions": [
                    {"channels": 2, "codec": "aac", "groupId": "audio-aac", "hlsRenditionId": "r1", "name": "English"}
                  ],
                  "reason": null,
                  "trackId": "t1"
                },
                {
                  "delivery": "separate-stream",
                  "fileOrder": null,
                  "hlsRenditions": [
                    {"channels": 6, "codec": "eac3", "groupId": "audio-eac3", "hlsRenditionId": "r2-primary", "name": "English"},
                    {"channels": 2, "codec": "aac", "groupId": "audio-aac", "hlsRenditionId": "r2-fallback", "name": "English"}
                  ],
                  "reason": null,
                  "trackId": "t2"
                }
              ],
              "chosen": null,
              "delivery": "hls",
              "endsAfterSilenceMs": 120000,
              "fileStartMs": 0,
              "how": {
                "as": "converted",
                "picture": {"codec": "h264", "hdr": "sdr", "height": 1080, "sent": "as-it-is", "shown": "sdr", "width": 1920},
                "sound": {"channels": 2, "codec": "aac", "sent": "converted"},
                "why": []
              },
              "id": "pb-1",
              "lengthMs": 60000,
              "link": "$LINK",
              "mimeType": "application/vnd.apple.mpegurl",
              "reportEveryMs": 10000,
              "selectedAudioTrackId": $selectedJson,
              "startMs": 0,
              "streamStartMs": 0,
              "subtitles": [],
              "titleId": "film-1",
              "versionId": "ver-1"
            }
        """.trimIndent()
        val calls = object : PlaybackCalls {
            override fun post(path: String, body: String) = ServerAnswer.Answer(201, encoded)

            override fun report(path: String, body: String, limitMs: Long) = ServerAnswer.Answer(204, "")

            override fun put(path: String, body: String) = ServerAnswer.NoAnswer

            override fun delete(path: String) = ServerAnswer.Answer(204, "")

            override fun get(path: String) = ServerAnswer.NoAnswer
        }
        var started: StartedPlayback? = null
        PlaybackSession(
            calls = calls,
            server = server,
            clock = Clock { 0L },
            target = PlaybackTarget("film-1"),
            device = { DeviceStatement(delivery = listOf("hls")) },
            onState = { state -> if (state is PlaybackState.Playing) started = state.playback },
        ).start()
        return started!!
    }

    private fun playerTrack(name: String, renditionId: String?, selected: Boolean = true) = AudioTrack(
        id = "g0",
        language = "en",
        name = name,
        channels = 2,
        isDefault = false,
        audioDescription = false,
        commentary = false,
        selected = selected,
        supported = true,
        hlsRenditionId = renditionId,
    )

    @Test
    fun identifiesTrackFromHlsRenditionsNeverByDisplayNameAlone() {
        val started = separateStarted(selected = null)
        val audio = ServerAudio(listOf(audioTrack("t1"), audioTrack("t2")), started)

        assertEquals("t2", playingTrackId(audio, started.link.url, listOf(playerTrack("English", "r2-fallback"))))
        assertEquals("t1", playingTrackId(audio, started.link.url, listOf(playerTrack("English", "r1"))))
        assertNull(playingTrackId(audio, started.link.url, listOf(playerTrack("English", renditionId = null))))
    }

    @Test
    fun exposesPrimaryFirstRenditionIdsForSelectedTrack() {
        assertEquals(listOf("r2-primary", "r2-fallback"), separateStarted(selected = "t2").selectedAudioRenditionIds())
        assertEquals(emptyList<String>(), separateStarted(selected = null).selectedAudioRenditionIds())
    }
}
