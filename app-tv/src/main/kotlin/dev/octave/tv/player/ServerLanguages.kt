package dev.octave.tv.player

import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.TitleDetails
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.Track
import dev.octave.contract.baseLanguage
import dev.octave.playback.StartedPlayback
import dev.octave.playback.ViewerLanguages
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import dev.octave.tv.library.SignedInCall
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

// How long a film waits for the answers about languages before it plays without them.
private val WAIT = 3.seconds

// The languages of the profile a viewing started under, asked through that sign-in: an account chosen since never
// lends its own. And the title, for its tracks.
internal class ServerLanguages(
    private val signedIn: SignedInServer,
    private val titleId: String,
) : ViewerLanguages {
    private val viewing = Job()
    private var asked: Deferred<TitleDetails?>? = null

    // Asked first as a film starts; the title is asked beside the first Play.
    override fun preferences(): LanguagePreferences? =
        soon(WAIT) { (signedIn.languagePreferences() as? Answered.Ok)?.value }.also { title() }

    // Asked once a viewing, for the Play and the columns alike, and again only once it has failed.
    // `again`: the viewer asked to try again, so the server is asked afresh.
    @Synchronized
    fun title(again: Boolean = false): Deferred<TitleDetails?> =
        asked?.takeUnless { again }
            ?: CoroutineScope(viewing + Dispatchers.IO).async { askForTitle(coroutineContext.job) }.also { asked = it }

    private fun askForTitle(request: Job): TitleDetails? {
        val title = (Catalog(SignedInCall { signedIn }).getTitle(titleId) as? CatalogResult.Ok)?.value
        if (title == null) forgetTitle(request)
        return title
    }

    // Only the request that failed: a newer one, asked at Try again, stands.
    @Synchronized
    private fun forgetTitle(failed: Job) {
        if (asked === failed) asked = null
    }

    // The viewer left: a wait going on ends at once, and no other begins. Heard from any thread.
    fun leave() = viewing.cancel()

    private fun <T> soon(wait: Duration, ask: suspend () -> T?): T? = try {
        runBlocking(viewing) { withTimeoutOrNull(wait) { ask() } }
    } catch (_: CancellationException) {
        null
    }
}

// The profile's languages the film or episode playing, `kind`, has nothing in: no audio track, no subtitle track this TV
// can show.
internal data class UnmetLanguages(val audio: String? = null, val subtitles: String? = null, val kind: String = KIND_FILM)

// `audio` and `subtitles`: the languages asked for. Only a language the film doesn't have at all is unmet: where it has
// a track the server didn't choose (including a text subtitle file beside the film), the list shows it, and a line
// that said there was none would be wrong. People talking over the film in a language is not the film in it.
internal fun unmetLanguages(
    playback: StartedPlayback,
    tracks: TitleTracks,
    audio: String?,
    subtitles: String?,
    subtitleNotNeeded: Boolean = false,
): UnmetLanguages {
    val sounds = tracks.allAudio[playback.versionId]?.filterNot { it.commentary } ?: return UnmetLanguages()
    val shown = tracks.allSubtitles[playback.versionId].orEmpty().filterNot { (it.beside && !it.text) || cannotShow(it, playback) }
    val missingSubtitles = subtitles?.takeUnless { subtitleNotNeeded || shown.hasLanguage(it) }
    return UnmetLanguages(audio?.takeUnless(sounds::hasLanguage), missingSubtitles)
}

private fun List<Track>.hasLanguage(language: String): Boolean =
    any { track -> track.language?.let(::baseLanguage) == baseLanguage(language) }
