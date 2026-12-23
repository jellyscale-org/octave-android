package dev.octave.tv.library

import dev.octave.catalog.titlePath
import dev.octave.contract.DeviceStatement
import dev.octave.contract.PlayabilityRequest
import dev.octave.contract.decodePlayabilityAnswer
import dev.octave.contract.encodePlayabilityRequest
import dev.octave.session.ServerReply
import dev.octave.session.SignedInServer
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.title.TitleKind
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

// Once the title is in, the page waits only this long more for the answer.
private const val ANSWER_GRACE_MS = 1_000L

// The title, and for a film its versions marked as the server says they play on this TV. The two are asked for
// together, and a show is not asked about. Any other answer, or none soon after the title, leaves the page as it was;
// what Play says stands either way.
internal suspend fun Library.titlePlayableHere(
    id: String,
    kind: TitleKind?,
    device: () -> DeviceStatement,
): Loaded<TitleData> {
    val signedIn = (plays as? Plays.FromServer)?.signIns?.active?.value ?: return title(id)
    return coroutineScope {
        val asked = if (kind == TitleKind.Show) null else async { signedIn.playsHere(id, device) }
        val loaded = title(id)
        val page = (loaded.readyValue() as? TitleData.Film)?.page
        val answer = if (page == null) null else withTimeoutOrNull(ANSWER_GRACE_MS) { asked?.await() }
        asked?.cancel()
        if (page == null || answer == null) return@coroutineScope loaded
        val versions = page.versions.map { it.copy(playsHere = answer[it.id]) }
        Loaded.Ready(TitleData.Film(page.copy(versions = versions)))
    }
}

// Whether each version the server answers for plays on this TV, by the version's id; null where it gives no answer,
// or one that names a version twice.
private suspend fun SignedInServer.playsHere(titleId: String, device: () -> DeviceStatement): Map<String, Boolean>? {
    val statement = ServerPlaying.failed.stated(server.url, device())
    val body = encodePlayabilityRequest(PlayabilityRequest(statement))
    val reply = ask("${titlePath(titleId)}/playability", body) as? ServerReply.Answer ?: return null
    if (reply.status != 200) return null
    val answer = runCatching { decodePlayabilityAnswer(reply.body) }.getOrNull() ?: return null
    val playable = answer.versions.associate { it.id to it.playableHere.playable }
    return playable.takeIf { it.size == answer.versions.size }
}
