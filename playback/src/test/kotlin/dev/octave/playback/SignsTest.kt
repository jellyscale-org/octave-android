package dev.octave.playback

import dev.octave.contract.Track
import dev.octave.contract.TrackDelivery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun track(
    id: String,
    language: String?,
    kind: String = "subtitle",
    forced: Boolean = kind == "subtitle",
    text: Boolean = kind == "subtitle",
    default: Boolean = false,
    commentary: Boolean = false,
    beside: Boolean = false,
    derivedFrom: String? = null,
) = Track(
    audioDescription = false,
    beside = beside,
    channels = null,
    codec = "codec",
    commentary = commentary,
    default = default,
    derivedFrom = derivedFrom,
    forced = forced,
    hearingImpaired = false,
    id = id,
    image = kind == "subtitle" && !text,
    kind = kind,
    language = language,
    text = text,
    title = null,
)

private val english = track("sound.eng", "en-US", kind = "audio", default = true)
private val french = track("sound.fra", "fra", kind = "audio")
private val englishSigns = track("signs.eng", "en")
private val frenchSigns = track("signs.fra", "fra")

// Which track shows by itself over the sound playing.
class SignsTest {
    private fun signs(vararg tracks: Track, sound: String? = null, shows: (Track) -> Boolean = { true }) =
        signsOver(tracks.toList(), sound, shows)?.id

    @Test
    fun theyFollowTheLanguageOfTheSoundPlayingOrElseOfTheDefaultSound() {
        assertEquals("signs.eng", signs(english, french, frenchSigns, englishSigns))
        assertEquals("signs.fra", signs(english, french, englishSigns, frenchSigns, sound = "sound.fra"))
    }

    @Test
    fun thereAreNoneOverSoundInNoKnownLanguageOrOfNoKnownTrack() {
        assertNull(signs(track("sound.any", null, kind = "audio", default = true), englishSigns))
        assertNull(signs(french, englishSigns))
        assertNull(signs(english, englishSigns, sound = "sound.gone"))
    }

    @Test
    fun onlyAForcedTrackThatIsPickedForTheViewerIsOne() {
        assertNull(
            signs(
                english,
                track("plain", "en", forced = false),
                track("commentary", "en", commentary = true),
                track("copy", "en", derivedFrom = "drawn"),
                track("beside", "en", beside = true),
            ),
        )
        assertNull(signs(english, englishSigns, shows = { false }))
    }

    @Test
    fun textComesBeforePictures() {
        assertEquals("signs.eng", signs(english, track("drawn", "en", text = false), englishSigns))
        assertEquals("drawn", signs(english, track("drawn", "en", text = false)))
    }

    @Test
    fun picturesOnAStreamShowOnlyWhereThisDeviceDrawsThemBesideIt() {
        val drawn = track("drawn", "en", text = false)
        val unshown = listOf(TrackDelivery(delivery = "unavailable", fileOrder = null, reason = "player-cannot-show", trackId = "signs.eng"))

        assertEquals(false, cannotShow(drawn, "file", emptyList(), drawsPictures = false))
        assertEquals(true, cannotShow(drawn, "hls", emptyList(), drawsPictures = false))
        assertEquals(false, cannotShow(drawn, "hls", emptyList(), drawsPictures = true))
        assertEquals(false, cannotShow(englishSigns, "hls", emptyList(), drawsPictures = false))
        assertEquals(true, cannotShow(englishSigns, "file", unshown, drawsPictures = true))
    }
}
