package dev.octave.tv

import dev.octave.player.SubtitleTrack
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_DEAF
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_SOUND
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.SPANISH_BESIDE
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.inFile
import dev.octave.tv.QuietCoastSubtitles.notYet
import dev.octave.tv.QuietCoastSubtitles.track

// The Quiet Coast with signs in both of its sounds' languages, as the signs tests play it.
internal object SignsFilm {
    const val FRENCH_FORCED = "sub.fr-forced"
    const val ENGLISH_SIGNS = "English · Signs & foreign"
    const val FRENCH_SIGNS = "French · Signs & foreign"

    private val ENGLISH_AUDIO = track(ENGLISH_SOUND, "eng", "aac", kind = "audio")

    // English is the file's own sound, as a title marks it.
    val MARKED_ENGLISH_AUDIO = ENGLISH_AUDIO.replace("\"default\":false", "\"default\":true")

    val WITH_FRENCH_SIGNS = TITLE.replace(ENGLISH_AUDIO, MARKED_ENGLISH_AUDIO).replace(
        track(FRENCH, "fre"),
        track(FRENCH, "fre") + "," + track(FRENCH_FORCED, "fre", forced = true),
    )

    private val IN_ORDER = listOf(ENGLISH, ENGLISH_DEAF, ENGLISH_FORCED, FRENCH, FRENCH_FORCED, JAPANESE_PICTURES)

    // The file as the TV takes it, with every subtitle in the file but the one beside it.
    val IN_THE_FILE = (IN_ORDER.mapIndexed { order, id -> inFile(id, order) } + notYet(SPANISH_BESIDE))
        .joinToString(",", prefix = "[", postfix = "]")

    val BOTH_SOUNDS_IN_THE_FILE = PlayedSound(
        "file",
        """[{"delivery":"in-file","fileOrder":0,"reason":null,"trackId":"$ENGLISH_SOUND","automaticSubtitleTrackId":"$ENGLISH_FORCED","automaticSubtitleNeedsNewPlay":false},""" +
            """{"delivery":"in-file","fileOrder":1,"reason":null,"trackId":"$FRENCH_SOUND","automaticSubtitleTrackId":"$FRENCH_FORCED","automaticSubtitleNeedsNewPlay":false}]""",
    )

    // The file's tracks as the Player library lists them, each with its number in the file, the sound's first.
    val FILE_AUDIO = listOf(audio("0", "en", selected = true, fileId = "0"), audio("1", "fr", fileId = "1"))
    val FILE_SUBTITLES: List<SubtitleTrack> =
        listOf("en", "en", "en", "fr", "fr", "ja").mapIndexed { order, language -> subtitleTrack("s$order", language, fileId = "${order + 2}") }

    // A stream holds no subtitle: only the text a Play names comes, beside it.
    fun onAStream(named: String?, folder: String): String = (IN_ORDER + SPANISH_BESIDE).joinToString(",", "[", "]") { id ->
        if (id != named) return@joinToString notYet(id)
        """{"delivery":"webvtt","fileOrder":null,"link":"${folder}subtitles/selected.vtt","reason":null,"trackId":"$id"}"""
    }
}
