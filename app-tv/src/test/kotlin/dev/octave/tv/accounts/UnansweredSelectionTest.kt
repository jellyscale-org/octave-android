package dev.octave.tv.accounts

import dev.octave.session.Answered
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import okhttp3.Dns
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

// Nothing answers here.
private const val SERVER = "http://127.0.0.1:1"

// The server's refusals that select nothing, and the answers after which it may still.
private val SELECTS_NOTHING = listOf(
    Answered.Refused("invalid-request", "update-app"),
    Answered.Refused("wrong-origin", "ask-operator"),
    Answered.Refused("version-not-served", "ask-operator"),
    Answered.Refused("request-timed-out", "retry"),
)
private val MAY_STILL_SELECT = listOf(
    Answered.NoAnswer,
    Answered.Failed,
    BUSY,
    Answered.Refused("failed", "retry"),
    Answered.Refused("a-later-reason", "ask-operator"),
)

// Whether what depends on the profile may be asked ahead of a choice, after a choice that didn't open.
class UnansweredSelectionTest {
    private class Tv {
        val signIns = SignIns()
        val account: SignedInServer = signIns.run {
            val server = (ServerAddress.parse(SERVER) as ParsedAddress.NeedsWarning).address
            add(server, "credential", Dns.SYSTEM, 1)
            signedIn.value.last()
        }
        val server = ScriptedProfiles().apply { has(account, MAYA to "Maya", SAM to "Sam") }
        val profiles = TvProfiles(signIns, server)

        fun choice(id: String): AccountProfile {
            val known = profiles.profilesOf(account) as AccountProfiles.Ready
            return AccountProfile(account, known.profiles.first { it.id == id })
        }

        suspend fun chooseSam(answer: Answered<Unit>) {
            profiles.refreshAll()
            server.selection = { _, _ -> answer }
            profiles.open(choice(SAM))
        }
    }

    private fun mayaIsSelectedAfter(answer: Answered<Unit>): Boolean = runBlocking {
        val tv = Tv()
        tv.chooseSam(answer)
        tv.profiles.isSelected(tv.choice(MAYA))
    }

    @Test
    fun aChoiceRefusedOutrightHoldsNothingBack() {
        assertEquals(SELECTS_NOTHING.map { it to true }, SELECTS_NOTHING.map { it to mayaIsSelectedAfter(it) })
    }

    @Test
    fun aChoiceThatMayStillBeMadeHoldsItBack() {
        assertEquals(MAY_STILL_SELECT.map { it to false }, MAY_STILL_SELECT.map { it to mayaIsSelectedAfter(it) })
    }

    // A refusal of a later choice says nothing of the one still on its way; a choice the server made does.
    @Test
    fun onlyAChoiceTheServerMakesEndsTheHold() = runBlocking {
        val tv = Tv()
        tv.chooseSam(Answered.NoAnswer)
        tv.server.selection = { _, _ -> SELECTS_NOTHING.first() }
        tv.profiles.open(tv.choice(SAM))
        assertEquals(false, tv.profiles.isSelected(tv.choice(MAYA)))

        tv.server.selection = { _, _ -> null }
        tv.profiles.open(tv.choice(MAYA))

        assertEquals(true, tv.profiles.isSelected(tv.choice(MAYA)))
    }
}
