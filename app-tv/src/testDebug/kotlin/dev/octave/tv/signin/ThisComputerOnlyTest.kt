package dev.octave.tv.signin

import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.ServerCheck
import dev.octave.session.SignInState
import dev.octave.session.TvSignIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

// A debug build signs in to a development server on this computer only; any other server is never asked.
class ThisComputerOnlyTest {
    private val asked = mutableListOf<String>()

    private val server = object : TvSignIn {
        override val keepsSignIn = false

        override suspend fun check(address: ServerAddress): ServerCheck {
            asked += address.url.host
            return ServerCheck.Ready
        }

        override fun signIn(address: ServerAddress): Flow<SignInState> {
            asked += address.url.host
            return flowOf(SignInState.SignedIn)
        }
    }

    private val signIn = ThisComputerOnly(server)

    @Test
    fun aServerOnThisComputerIsAsked() = runBlocking {
        listOf("http://localhost:8420", "http://127.0.0.1:8420").forEach { typed ->
            assertEquals(ServerCheck.Ready, signIn.check(addressOf(typed)))
            assertEquals(listOf(SignInState.SignedIn), signIn.signIn(addressOf(typed)).toList())
        }
        assertEquals(listOf("localhost", "localhost", "127.0.0.1", "127.0.0.1"), asked)
    }

    @Test
    fun anyOtherServerIsNeverAsked() = runBlocking {
        listOf("https://media.example.com", "http://192.168.1.20:8420", "http://10.0.2.2:8420", "http://[::1]:8420").forEach { typed ->
            assertEquals(ServerCheck.NoAnswer, signIn.check(addressOf(typed)))
            assertEquals(listOf(SignInState.Refused("", "check-address")), signIn.signIn(addressOf(typed)).toList())
        }
        assertEquals(emptyList<String>(), asked)
    }

    private fun addressOf(typed: String): ServerAddress = when (val parsed = ServerAddress.parse(typed)) {
        is ParsedAddress.Ready -> parsed.address
        is ParsedAddress.NeedsWarning -> parsed.address
        else -> error("Not an address: $typed")
    }
}
