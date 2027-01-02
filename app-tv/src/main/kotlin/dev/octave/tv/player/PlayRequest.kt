package dev.octave.tv.player

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.saveable.Saver
import dev.octave.session.SignIns
import dev.octave.tv.library.Plays
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleFilms
import java.io.File

// A film file bundled with the app, in its assets, and how long it runs.
internal data class TestFilm(val asset: String, val lengthMs: Long)

// What a title's page asks to play. `place` is the sample's share of the title watched, for Resume; `fromStart` is
// Start over. `kind` is film or episode, for the words when it can't play. `art` is the page's art, whose poster or
// wide picture gives the player the title's color, and `showName` the show an episode belongs to, whose picture and
// name give it too. `versionId` is the version Play asks for; none lets the server choose, and `versionPicked` says the
// viewer chose it in More. `seasonNumber`
// and `episodeNumber` say where an episode sits in its show, where known. `triedVersionIds` are the versions this
// play has already tried, carried from Choose another version; `readyVersionIds` are those its title's page offers
// for Version, where known; `versionChoiceOffered` says the title's page offers a version choice for this title;
// `showId` is a show's id for an episode, where known.
internal data class PlayAsk(
    val title: String,
    val titleId: String,
    val kind: String,
    val place: Float? = null,
    val fromStart: Boolean = false,
    val art: SampleArt = SampleArt(),
    val showName: String? = null,
    val versionId: String? = null,
    val versionPicked: Boolean = false,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val showId: String? = null,
    val triedVersionIds: List<String> = emptyList(),
    val readyVersionIds: List<String>? = null,
    val versionChoiceOffered: Boolean = true,
    // Whether whichever version plays is listed in SDR; false too where nothing lists its range. Play's answer
    // overrules it.
    val listedSdr: Boolean = false,
    // How many episodes in a row have auto-played without a press on the remote before this one.
    val episodesWithoutPress: Int = 0,
)

internal const val KIND_FILM = "film"
internal const val KIND_EPISODE = "episode"

// Where the film comes from: the test film bundled with a debug build, or the title's own film from the server the TV
// is signed in to.
internal sealed interface PlaySource {
    data class Bundled(val film: TestFilm) : PlaySource

    data class Server(
        val titleId: String,
        val signIns: SignIns,
        val versionId: String? = null,
        val versionPicked: Boolean = false,
    ) : PlaySource
}

// A film being played: its title, where it comes from, the art and name its color comes from, and the place the
// player is at, kept as it plays so that the player starts there again after Octave is put away or Android rebuilds the
// screen. `returning` is set while Octave is put away, and on a request Android rebuilt: the next player waits paused,
// with the band showing. From the server, a null place asks it for the viewer's own.
internal class PlayRequest(
    val title: String,
    val kind: String,
    val source: PlaySource,
    startMs: Long?,
    var returning: Boolean = false,
    val art: SampleArt = SampleArt(),
    val showName: String? = null,
    // Where an episode sits in its show, where known.
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    subtitleTrackId: String? = null,
    subtitlesOff: Boolean = false,
    val showId: String? = null,
    val triedVersionIds: List<String> = emptyList(),
    val readyVersionIds: List<String>? = null,
    val versionChoiceOffered: Boolean = true,
    limitOff: Boolean = false,
    val listedSdr: Boolean = false,
    val episodesWithoutPress: Int = 0,
) {
    // The viewer asked to play without the picture limit, which lasts as long as this request.
    var limitOff: Boolean = limitOff

    // The version this play asked for, where the viewer chose one.
    val askedVersionId: String? get() = (source as? PlaySource.Server)?.versionId

    // The server title this play is for, none for a bundled film.
    val titleId: String? get() = (source as? PlaySource.Server)?.titleId

    // On the player's own clock.
    var positionMs: Long? = startMs

    // The viewer's subtitle choice for this play, from the server's tracks: the track that shows, or Off. Neither until
    // the viewer chooses, when the player picks. Kept with the request, so Android rebuilding the app keeps it, and gone
    // with it as the viewer leaves the player or starts another Play.
    var subtitleTrackId: String? = subtitleTrackId
    var subtitlesOff: Boolean = subtitlesOff
}

// The request for what the library plays; none where it plays nothing, as a build with neither a test film nor a
// server to ask.
internal fun PlayAsk.request(plays: Plays): PlayRequest? = when (plays) {
    Plays.Nothing -> null
    Plays.TestFilm -> SampleFilms.film(title)?.let { film ->
        // The sample's place, as a share of the test film.
        val startMs = place?.let { (it * film.lengthMs).toLong() } ?: 0L
        PlayRequest(
            title,
            kind,
            PlaySource.Bundled(film),
            startMs,
            art = art,
            showName = showName,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            episodesWithoutPress = episodesWithoutPress,
        )
    }
    // The server keeps the viewer's place, which the page doesn't know: only Start over says where.
    is Plays.FromServer -> {
        val startMs = if (fromStart) 0L else null
        val server = PlaySource.Server(titleId, plays.signIns, versionId, versionPicked)
        PlayRequest(
            title,
            kind,
            server,
            startMs,
            art = art,
            showName = showName,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            showId = showId,
            triedVersionIds = triedVersionIds,
            readyVersionIds = readyVersionIds,
            versionChoiceOffered = versionChoiceOffered,
            listedSdr = listedSdr,
            episodesWithoutPress = episodesWithoutPress,
        )
    }
}

// Kept across Android rebuilding the screen. A film from the server starts again at the viewer's place, which leaving
// the player reported.
internal fun playRequestSaver(plays: Plays): Saver<PlayRequest?, Any> = Saver(
    save = { request ->
        request?.let {
            listOf(
                it.title,
                it.kind,
                titleIdOf(it.source),
                it.positionMs ?: NO_PLACE,
                it.art.poster.orEmpty(),
                it.art.wide.orEmpty(),
                it.showName.orEmpty(),
                (it.source as? PlaySource.Server)?.versionId.orEmpty(),
                it.seasonNumber ?: NO_NUMBER,
                it.episodeNumber ?: NO_NUMBER,
                it.subtitleTrackId.orEmpty(),
                it.subtitlesOff,
                it.showId.orEmpty(),
                ArrayList(it.triedVersionIds),
                it.versionChoiceOffered,
                (it.source as? PlaySource.Server)?.versionPicked == true,
                it.limitOff,
            )
        }
    },
    restore = { saved ->
        val fields = saved as List<*>
        // A screen Android saved before the art was kept has fewer fields: it plays on, in the neutral row.
        fun field(index: Int): String = fields.getOrNull(index) as? String ?: ""
        fun number(index: Int): Int? = (fields.getOrNull(index) as? Int)?.takeIf { it != NO_NUMBER }
        restored(
            plays = plays,
            title = fields[0] as String,
            kind = fields[1] as String,
            titleId = fields[2] as String,
            positionMs = fields[3] as Long,
            art = SampleArt(poster = field(4).ifEmpty { null }, wide = field(5).ifEmpty { null }),
            showName = field(6),
            versionId = field(7).ifEmpty { null },
            seasonNumber = number(8),
            episodeNumber = number(9),
            subtitleTrackId = field(10).ifEmpty { null },
            subtitlesOff = fields.getOrNull(11) as? Boolean ?: false,
            showId = field(12).ifEmpty { null },
            triedVersionIds = (fields.getOrNull(13) as? List<*>)?.filterIsInstance<String>().orEmpty(),
            versionChoiceOffered = fields.getOrNull(14) as? Boolean ?: true,
            versionPicked = fields.getOrNull(15) as? Boolean ?: false,
            limitOff = fields.getOrNull(16) as? Boolean ?: false,
        )
    },
)

private const val NO_PLACE = -1L
private const val NO_NUMBER = -1

private fun titleIdOf(source: PlaySource): String = when (source) {
    is PlaySource.Bundled -> ""
    is PlaySource.Server -> source.titleId
}

private fun restored(
    plays: Plays,
    title: String,
    kind: String,
    titleId: String,
    positionMs: Long,
    art: SampleArt,
    showName: String,
    versionId: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
    subtitleTrackId: String?,
    subtitlesOff: Boolean,
    showId: String?,
    triedVersionIds: List<String>,
    versionChoiceOffered: Boolean,
    versionPicked: Boolean,
    limitOff: Boolean,
): PlayRequest? =
    when (plays) {
        Plays.Nothing -> null
        Plays.TestFilm -> SampleFilms.film(title)?.let { film ->
            PlayRequest(
                title,
                kind,
                PlaySource.Bundled(film),
                positionMs.takeIf { it >= 0 },
                returning = true,
                art = art,
                showName = showName.ifEmpty { null },
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
            )
        }
        is Plays.FromServer -> PlayRequest(
            title,
            kind,
            PlaySource.Server(titleId, plays.signIns, versionId, versionPicked),
            startMs = null,
            returning = true,
            art = art,
            showName = showName.ifEmpty { null },
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            subtitleTrackId = subtitleTrackId,
            subtitlesOff = subtitlesOff,
            showId = showId,
            triedVersionIds = triedVersionIds,
            readyVersionIds = null,
            versionChoiceOffered = versionChoiceOffered,
            limitOff = limitOff,
        )
    }

// The player reads files only by their path, so the asset is copied out once. Call it off the main thread.
internal fun TestFilm.link(context: Context): String {
    val file = File(context.noBackupFilesDir, asset)
    if (!file.exists()) {
        file.parentFile?.mkdirs()
        val partial = File(file.path + ".part")
        context.assets.open(asset).use { input -> partial.outputStream().use(input::copyTo) }
        partial.renameTo(file)
    }
    return Uri.fromFile(file).toString()
}
