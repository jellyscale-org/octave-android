package dev.octave.tv.player

import dev.octave.playback.PlaybackCalls
import dev.octave.playback.ServerAnswer
import dev.octave.session.ServerReply
import dev.octave.session.SignedInServer
import dev.octave.tv.library.NOT_SIGNED_IN_ANSWER
import dev.octave.tv.library.UNAUTHORIZED
import dev.octave.tv.library.asksToSignIn

// The Playback library's requests, sent through one sign-in: the account the viewing started under, as `ServerViewing`
// took it then. A report waiting on the reporting thread, or the stop after the player leaves, still reaches that
// account's server with its credential, whatever account is in use by the time it runs, and nothing once that sign-in
// has been given up. The calls block.
internal class SignedInPlayback(private val signedIn: SignedInServer?) : PlaybackCalls {
    override fun post(path: String, body: String): ServerAnswer = sent { it.post(path, body) }

    override fun report(path: String, body: String, limitMs: Long): ServerAnswer =
        sent { it.postReport(path, body, limitMs) }

    override fun put(path: String, body: String): ServerAnswer = sent { it.put(path, body) }

    override fun delete(path: String): ServerAnswer = sent { it.delete(path) }

    override fun get(path: String): ServerAnswer = sent { it.get(path) }

    override fun get(path: String, limitMs: Long): ServerAnswer = sent { it.get(path, limitMs) }

    private fun sent(request: (SignedInServer) -> ServerReply): ServerAnswer {
        // None is held after Android ended Octave and brought its screen back: the sign-in lived in memory only.
        val server = signedIn ?: return ServerAnswer.Answer(UNAUTHORIZED, NOT_SIGNED_IN_ANSWER)
        val reply = request(server)
        if (reply !is ServerReply.Answer) return ServerAnswer.NoAnswer
        // The server says this TV must sign in again: forget this sign-in, and only this one, so nothing more is sent
        // with it.
        if (asksToSignIn(reply)) server.signOut()
        return ServerAnswer.Answer(reply.status, reply.body, reply.endsSoon, reply.deliveryRevision)
    }
}
