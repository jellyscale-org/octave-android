package dev.octave.tv.library

import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.contract.Action
import dev.octave.contract.decodeRefusal
import dev.octave.contract.nextAction
import dev.octave.session.ServerReply
import dev.octave.session.SignIns

// What the server says once a sign-in has ended, given here when this TV holds none.
internal const val NOT_SIGNED_IN_ANSWER = """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}"""
internal const val UNAUTHORIZED = 401

// The Catalog library's requests, sent through the one signed-in client Session gives: the TV's latest sign-in.
// Paths go on as the Catalog library encoded them. The calls block, as the Catalog library's do.
internal class SignedInCall(private val signIns: SignIns) : ServerCall {
    override fun get(path: String, query: Map<String, String>): ServerAnswer {
        // None is held once the sign-in has been forgotten, or when the kept one couldn't be read back.
        val server = signIns.signedIn.value.lastOrNull()
            ?: return ServerAnswer.Answer(UNAUTHORIZED, NOT_SIGNED_IN_ANSWER)
        val reply = server.get(path, query)
        if (reply !is ServerReply.Answer) return ServerAnswer.NoAnswer
        // The server says this TV must sign in again, so the screen asks for it: forget this sign-in, and only this
        // one, so nothing more is sent with it.
        if (asksToSignIn(reply)) server.signOut()
        return ServerAnswer.Answer(reply.status, reply.body)
    }
}

// As the Catalog library reads an answer: any status but 200 may carry a refusal, and its action is what the screen
// follows.
internal fun asksToSignIn(reply: ServerReply.Answer): Boolean {
    if (reply.status == 200) return false
    return runCatching { decodeRefusal(reply.body).nextAction() == Action.SIGN_IN }.getOrDefault(false)
}
