package dev.octave.tv

import dev.octave.player.SubtitleTrack

// The Quiet Coast as the subtitle tests play it, and the server's answers about its subtitles.
internal object QuietCoastSubtitles {
    const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
    const val ENGLISH = "sub.en"
    const val ENGLISH_DEAF = "sub.en-sdh"
    const val ENGLISH_FORCED = "sub.en-forced"
    const val FRENCH = "sub.fr"
    const val JAPANESE_PICTURES = "sub.ja"
    const val SPANISH_BESIDE = "sub.es"
    const val ENGLISH_SOUND = "sound.0"
    const val FRENCH_SOUND = "sound.1"

    const val UNAVAILABLE = "Not available right now"
    const val CANNOT_SHOW = "Not supported"
    const val NOT_YET = "Not available yet"
    const val NOT_LOADED = "Couldn’t load"

    const val LOADING = "Loading"
    const val AS_PICTURES = "Shown as pictures. Caption settings don’t change it."

    val NOTES = listOf(AS_PICTURES, UNAVAILABLE, CANNOT_SHOW, NOT_YET, NOT_LOADED, LOADING)

    // The rows of Subtitles, in order, as a screen reader names them, on a converted stream.
    val ROWS = listOf(
        "Off",
        "English",
        "English, for deaf and hard of hearing",
        "English (signs and foreign words only)",
        "French",
        "Japanese $CANNOT_SHOW",
        "Spanish $NOT_YET",
    )

    // The Quiet Coast with two sound tracks, English and French, and six subtitle tracks: English text, for the deaf and
    // hard of hearing and forced; French text; Japanese pictures; and Spanish text in a file beside the film.
    val TITLE = """{"id":"$FILM_ID","kind":"film","label":null,"name":"The Quiet Coast","poster":null,"ready":true,""" +
        """"versions":[{"chapters":null,"id":"7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69","lengthMs":5712000,""" +
        """"picture":{"codec":"hevc","hdr":"sdr","height":1080,"width":1920},"state":"ready","tracks":[""" +
        listOf(
            track(ENGLISH_SOUND, "eng", "aac", kind = "audio"),
            track(FRENCH_SOUND, "fre", "aac", kind = "audio"),
            track(ENGLISH, "eng"),
            track(ENGLISH_DEAF, "eng", hearingImpaired = true),
            track(ENGLISH_FORCED, "eng", forced = true),
            track(FRENCH, "fre"),
            track(JAPANESE_PICTURES, "jpn", "hdmv_pgs_subtitle", text = false),
            track(SPANISH_BESIDE, "spa", beside = true),
        ).joinToString(",") +
        """]}],"widePicture":null,"year":1961}"""

    // The same film for what is not about signs, which would show by themselves and take a Play of their own: its forced
    // track is a commentary's, which is never chosen for the viewer and reads the same in its row.
    val TITLE_WITHOUT_SIGNS = TITLE.replace(
        track(ENGLISH_FORCED, "eng", forced = true),
        track(ENGLISH_FORCED, "eng", forced = true).replace("\"commentary\":false", "\"commentary\":true"),
    )

    fun track(
        id: String,
        language: String,
        codec: String = "subrip",
        kind: String = "subtitle",
        text: Boolean = kind == "subtitle",
        forced: Boolean = false,
        hearingImpaired: Boolean = false,
        beside: Boolean = false,
    ) = """{"audioDescription":false,"beside":$beside,"channels":null,"codec":"$codec","commentary":false,""" +
        """"default":false,"forced":$forced,"hearingImpaired":$hearingImpaired,"id":"$id","image":${!text && kind == "subtitle"},""" +
        """"kind":"$kind","language":"$language","text":$text,"title":null}"""

    fun inFile(id: String, order: Int) = """{"delivery":"in-file","fileOrder":$order,"reason":null,"trackId":"$id"}"""

    // The film as the TV takes it, with every subtitle in the file but the one beside it.
    val IN_THE_FILE = listOf(ENGLISH, ENGLISH_DEAF, ENGLISH_FORCED, FRENCH, JAPANESE_PICTURES)
        .mapIndexed { order, id -> inFile(id, order) }
        .plus("""{"delivery":"unavailable","fileOrder":null,"reason":"not-yet","trackId":"$SPANISH_BESIDE"}""")
        .joinToString(",", prefix = "[", postfix = "]")

    // The file's subtitles as the Player library lists them, each with its number in the file after the sound's.
    val FILE_SUBTITLES: List<SubtitleTrack> =
        listOf("en", "en", "en", "fr", "ja").mapIndexed { order, language -> subtitleTrack("s$order", language, fileId = "${order + 2}") }

    // A picture track delivered as timed cues, which an app that listed no picture subtitle format is never given.
    fun cues(id: String) =
        """{"delivery":"bitmap-cues","fileOrder":null,"link":"/api/stream/v1/subtitles/$id/bitmap/manifest.json","reason":null,"trackId":"$id"}"""

    // The same in the playback's own `folder`, as an app that listed one is given it, picked or offered.
    fun offered(id: String, folder: String) =
        """{"delivery":"bitmap-cues","fileOrder":null,"link":"${folder}subtitles/$id/bitmap/manifest.json","reason":null,"trackId":"$id"}"""

    fun inStream(id: String) = """{"delivery":"in-stream","fileOrder":null,"reason":null,"trackId":"$id"}"""

    // One the player can't show from the file, where it still has its place.
    fun cannotShow(id: String, order: Int) =
        """{"delivery":"unavailable","fileOrder":$order,"reason":"player-cannot-show","trackId":"$id"}"""

    fun notYet(id: String) = """{"delivery":"unavailable","fileOrder":null,"reason":"not-yet","trackId":"$id"}"""

    // The stream with the sound the Play asked for in it, English when it asked for none.
    fun streamWithSound(asked: Sent): PlayedSound {
        val french = asked.audioTrackId == FRENCH_SOUND
        val english = if (french) notYet(ENGLISH_SOUND) else inStream(ENGLISH_SOUND)
        val other = if (french) inStream(FRENCH_SOUND) else notYet(FRENCH_SOUND)
        return PlayedSound("hls", "[$english,$other]")
    }

    fun refusal(status: Int, reason: String, action: String = "retry") =
        answer(status, """{"action":"$action","reason":"$reason","service":"jellyscale"}""")
}
