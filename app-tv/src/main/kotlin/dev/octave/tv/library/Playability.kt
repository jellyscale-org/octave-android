package dev.octave.tv.library

import dev.octave.catalog.titlePath
import dev.octave.contract.DeviceStatement
import dev.octave.contract.PlayabilityRequest
import dev.octave.contract.decodeIdentity
import dev.octave.contract.decodePlayabilityAnswer
import dev.octave.contract.encodePlayabilityRequest
import dev.octave.session.ServerReply
import dev.octave.session.SignedInServer
import dev.octave.tv.player.ServerPlaying
import kotlinx.coroutines.withTimeoutOrNull

private const val IDENTITY_PATH = "/api"
private const val CONTRACT_VERSION = "v1"
private const val PLAYABILITY_OPERATION = "getTitlePlayability"

// The page shows once the title and this answer are both in, so the answer gets only this long.
private const val ANSWER_LIMIT_MS = 5_000L

// A film's page with its versions marked as the server says they play on this TV. A server that doesn't list the
// question, any other answer, or none soon leaves the page as it was; what Play says stands either way.
internal suspend fun Loaded<TitleData>.markedPlayableHere(
    plays: Plays,
    device: () -> DeviceStatement,
): Loaded<TitleData> {
    val page = (readyValue() as? TitleData.Film)?.page ?: return this
    val signedIn = (plays as? Plays.FromServer)?.signIns?.active?.value ?: return this
    val answer = withTimeoutOrNull(ANSWER_LIMIT_MS) { signedIn.playsHere(page.film.id, device) } ?: return this
    val versions = page.versions.map { it.copy(playsHere = answer[it.id]) }
    return Loaded.Ready(TitleData.Film(page.copy(versions = versions)))
}

// Whether each version the server answers for plays on this TV, by the version's id; null where it gives no answer.
private suspend fun SignedInServer.playsHere(titleId: String, device: () -> DeviceStatement): Map<String, Boolean>? {
    if (!answersPlayability()) return null
    val statement = ServerPlaying.failed.stated(server.url, device())
    val body = encodePlayabilityRequest(PlayabilityRequest(statement))
    val reply = ask("${titlePath(titleId)}/playability", body) as? ServerReply.Answer ?: return null
    if (reply.status != 200) return null
    val answer = runCatching { decodePlayabilityAnswer(reply.body) }.getOrNull() ?: return null
    return answer.versions.associate { it.id to it.playableHere.playable }
}

private suspend fun SignedInServer.answersPlayability(): Boolean {
    val reply = ask(IDENTITY_PATH) as? ServerReply.Answer ?: return false
    if (reply.status != 200) return false
    val identity = runCatching { decodeIdentity(reply.body) }.getOrNull() ?: return false
    return identity.versions.any { it.version == CONTRACT_VERSION && PLAYABILITY_OPERATION in it.operations }
}
