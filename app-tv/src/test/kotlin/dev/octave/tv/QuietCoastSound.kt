package dev.octave.tv

// The Quiet Coast as the audio tests play it from a file, and the server's answers about its sound.
internal object QuietCoastSound {
    const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
    const val ENGLISH = "sound.0"
    const val FRENCH = "sound.1"
    const val DESCRIBED = "sound.2"

    const val ENGLISH_ROW = "English 7.1, Dolby TrueHD, original"
    const val FRENCH_ROW = "French 5.1, DTS"

    // The Quiet Coast with three sound tracks: English 7.1 TrueHD (the default), French 5.1 DTS and English audio
    // description in AAC stereo.
    val TITLE = title()

    // As TITLE, with the English track in Atmos.
    val ATMOS_TITLE = title(englishAtmos = true)

    // The file as the TV takes it: the default track and French in the file, which the player plays itself; the audio
    // description in a sound the TV can't play.
    val FILE =
        PlayedSound("file", "[${inFile(ENGLISH, 0)},${inFile(FRENCH, 1)},${unavailable(DESCRIBED, "player-cannot-play", 2)}]")

    // The file's three sound tracks as the Player library lists them, each with its number in the file; it can't play
    // the audio description.
    val SOUNDS = listOf(
        audio("0", "en", selected = true, fileId = "1"),
        audio("1", "fr", fileId = "2"),
        audio("2", "en", fileId = "3", supported = false),
    )

    // The player left the French track out, as Media3 does one it can't read, and plays the audio description.
    val LEFT_ONE_OUT = listOf(audio("0", "en", fileId = "1"), audio("1", "en", selected = true, fileId = "3"))

    fun inStream(id: String) = """{"delivery":"in-stream","fileOrder":null,"reason":null,"trackId":"$id"}"""

    fun unavailable(id: String, reason: String, fileOrder: Int? = null) =
        """{"delivery":"unavailable","fileOrder":$fileOrder,"reason":"$reason","trackId":"$id"}"""

    private fun inFile(id: String, order: Int) = """{"delivery":"in-file","fileOrder":$order,"reason":null,"trackId":"$id"}"""

    private fun title(englishAtmos: Boolean = false): String {
        val english = sound(ENGLISH, "eng", 8, "truehd", default = true, original = true)
            .let { if (englishAtmos) it.replace("{", """{"atmos":true,""") else it }
        val tracks = listOf(english, sound(FRENCH, "fra", 6, "dts"), described()).joinToString(",")
        return """{"id":"$FILM_ID","kind":"film","label":null,"name":"The Quiet Coast","poster":null,"ready":true,""" +
            """"versions":[{"chapters":null,"id":"7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69","lengthMs":5712000,""" +
            """"picture":{"codec":"hevc","hdr":"sdr","height":1080,"width":1920},"state":"ready","tracks":[""" +
            tracks + """]}],"widePicture":null,"year":1961}"""
    }

    private fun sound(id: String, language: String, channels: Int, codec: String, default: Boolean = false, original: Boolean? = null) =
        """{"audioDescription":false,"beside":false,"channels":$channels,"codec":"$codec","commentary":false,""" +
            """"default":$default,"forced":false,"hearingImpaired":false,"id":"$id","image":false,"kind":"audio",""" +
            """"language":"$language",${original?.let { "\"original\":$it," }.orEmpty()}"text":false,"title":null}"""

    private fun described() =
        sound(DESCRIBED, "eng", 2, "aac").replace(""""audioDescription":false""", """"audioDescription":true""")
}
