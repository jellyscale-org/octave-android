package dev.octave.tv.player

import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.ServerAnswer
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.Track
import dev.octave.contract.baseLanguage
import dev.octave.playback.StartedPlayback
import dev.octave.playback.ViewerLanguages
import dev.octave.session.Answered
import dev.octave.session.ServerReply
import dev.octave.session.SignedInServer
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

// How long a film waits for the answers about languages, all together, before it plays without them.
private val WAIT = 3.seconds

// The languages of the profile a viewing started under, asked through that sign-in: an account chosen since never
// lends its own.
internal class ServerLanguages(private val signedIn: SignedInServer, private val titleId: String) : ViewerLanguages {
    private var audio: VersionTracks? = null
    private var waitLeft = WAIT
    private val viewing = Job()

    // Asked first as a film starts, so the wait for both begins here.
    override fun preferences(): LanguagePreferences? {
        waitLeft = WAIT
        return soon { (signedIn.languagePreferences() as? Answered.Ok)?.value }
    }

    // Asked last, so a later Play, as for another audio track, has a wait of its own.
    override fun audioTracks(versionId: String): List<Track>? {
        audio = audio ?: titleAudio()
        waitLeft = WAIT
        return audio?.get(versionId)
    }

    // The viewer left: a wait going on ends at once, and no other begins. Heard from any thread.
    fun leave() = viewing.cancel()

    private fun titleAudio(): VersionTracks? {
        val catalog = Catalog { path, _ -> soon { answerTo(path) } ?: ServerAnswer.NoAnswer }
        val title = (catalog.getTitle(titleId) as? CatalogResult.Ok)?.value ?: return null
        return versionsOf(title).tracksOf("audio")
    }

    private suspend fun answerTo(path: String): ServerAnswer {
        val reply = signedIn.ask(path) as? ServerReply.Answer ?: return ServerAnswer.NoAnswer
        return ServerAnswer.Answer(reply.status, reply.body)
    }

    private fun <T> soon(ask: suspend () -> T?): T? {
        val began = TimeSource.Monotonic.markNow()
        return try {
            runBlocking(viewing) { withTimeoutOrNull(waitLeft) { ask() } }
        } catch (_: CancellationException) {
            null
        } finally {
            waitLeft -= began.elapsedNow()
        }
    }
}

// The profile's languages the film or episode playing, `kind`, has nothing in: no audio track, no subtitle track this TV
// can show.
internal data class UnmetLanguages(val audio: String? = null, val subtitles: String? = null, val kind: String = KIND_FILM)

// `audio` and `subtitles`: the languages asked for. Only a language the film doesn't have at all is unmet: where it has
// a track the server didn't choose, the list shows it, and a line that said there was none would be wrong. People
// talking over the film in a language is not the film in it.
internal fun unmetLanguages(playback: StartedPlayback, tracks: TitleTracks, audio: String?, subtitles: String?): UnmetLanguages {
    val sounds = tracks.allAudio[playback.versionId]?.filterNot { it.commentary } ?: return UnmetLanguages()
    val shown = tracks.allSubtitles[playback.versionId].orEmpty().filterNot { it.beside || cannotShow(it, playback) }
    return UnmetLanguages(audio?.takeUnless(sounds::hasLanguage), subtitles?.takeUnless(shown::hasLanguage))
}

private fun List<Track>.hasLanguage(language: String): Boolean =
    any { track -> track.language?.let(::baseLanguage) == baseLanguage(language) }
