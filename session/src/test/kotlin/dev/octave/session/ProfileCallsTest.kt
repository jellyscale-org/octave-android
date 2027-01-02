package dev.octave.session

import dev.octave.contract.Profile
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Dns
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress

private const val CREDENTIAL = "profile-test-credential"
private const val GUEST = "8c2d5e31-7b9a-4c6d-8e2f-1a3b5c7d9e02"

// The profiles of an account, the one this TV acts as, and the account's own name.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProfileCallsTest {
    private val server = MockWebServer()

    @Before
    fun start() = server.start(InetAddress.getByName("127.0.0.1"), 0)

    @After
    fun stop() = server.close()

    @Test
    fun theProfilesComeInTheServersOrderWithTheOneInUseMarked(): Unit = runBlocking {
        server.enqueue(json(200, ContractExamples.answer("listProfiles", 200)))

        val expected = listOf(
            Profile(
                current = true,
                id = "1f8f7c2a-4a63-4b8e-9fd4-6b7f9b4e2a10",
                name = "Ada",
                limited = false,
                pinRequired = false,
                protected = false,
            ),
            Profile(
                current = false,
                id = GUEST,
                name = "Guest",
                limited = true,
                pinRequired = false,
                protected = false,
            ),
        )
        assertEquals(Answered.Ok(expected), signedIn().listProfiles())
        assertAsked("GET", "/api/v1/profiles")
    }

    // The id goes back exactly as the server gave it, and the same credential goes on being used.
    @Test
    fun selectingAProfileSendsItsIdAsGivenAndKeepsTheCredential(): Unit = runBlocking {
        val given = "8C2D5E31-7b9a-4c6d-8e2f-1a3b5c7d9e02"
        server.enqueue(MockResponse.Builder().code(204).build())
        server.enqueue(json(200, ContractExamples.answer("listProfiles", 200)))
        val signedIn = signedIn()

        assertEquals(Answered.Ok(Unit), signedIn.selectProfile(given))
        val sent = JSONObject(assertAsked("PUT", "/api/v1/profiles/selected"))
        assertEquals(given, sent.getString("profileId"))
        assertEquals(1, sent.length())

        signedIn.listProfiles()
        assertAsked("GET", "/api/v1/profiles")
    }

    // Only a 204 says the profile was selected.
    @Test
    fun aSelectionTheServerDidNotMakeIsReported(): Unit = runBlocking {
        server.enqueue(ContractExamples.refusal("invalid-request"))
        server.enqueue(ContractExamples.refusal("not-signed-in"))
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", server.url("/other")).build())
        server.enqueue(json(200, "{}"))
        val signedIn = signedIn()

        assertEquals(Answered.Refused("invalid-request", "update-app"), signedIn.selectProfile(GUEST))
        assertEquals(Answered.Refused("not-signed-in", "sign-in"), signedIn.selectProfile(GUEST))
        assertEquals(Answered.Failed, signedIn.selectProfile(GUEST))
        assertEquals(Answered.Failed, signedIn.selectProfile(GUEST))
        assertEquals("A redirect must not be followed", 4, server.requestCount)
    }

    // The name shown from then on is the one the server kept, not the one sent.
    @Test
    fun aProfileAddedComesBackWithItsNameAsKept(): Unit = runBlocking {
        server.enqueue(json(201, ContractExamples.answer("createProfile", 201)))

        val added = signedIn().createProfile(" Kids ") as Answered.Ok

        assertEquals("Kids", added.value.name)
        val sent = JSONObject(assertAsked("POST", "/api/v1/profiles"))
        assertEquals(" Kids ", sent.getString("name"))
        assertEquals(1, sent.length())
    }

    // The id goes back exactly as the server gave it.
    @Test
    fun aProfileRenamedComesBackWithItsNameAsKept(): Unit = runBlocking {
        val given = "8C2D5E31-7b9a-4c6d-8e2f-1a3b5c7d9e02"
        server.enqueue(json(200, ContractExamples.answer("renameProfile", 200)))

        val renamed = signedIn().renameProfile(given, " Kids ") as Answered.Ok

        assertEquals("Kids", renamed.value.name)
        val sent = JSONObject(assertAsked("PUT", "/api/v1/profiles/$given/name"))
        assertEquals(" Kids ", sent.getString("name"))
        assertEquals(1, sent.length())
    }

    // Only a 201 says a profile was added, and only a 200 that one was renamed.
    @Test
    fun aNameTheServerDidNotKeepIsReported(): Unit = runBlocking {
        server.enqueue(ContractExamples.refusal("name-taken"))
        server.enqueue(json(200, ContractExamples.answer("renameProfile", 200)))
        server.enqueue(ContractExamples.refusal("name-taken"))
        server.enqueue(json(201, ContractExamples.answer("createProfile", 201)))
        val signedIn = signedIn()

        assertEquals("name-taken", (signedIn.createProfile("Kids") as Answered.Refused).reason)
        assertEquals(Answered.Failed, signedIn.createProfile("Kids"))
        assertEquals("name-taken", (signedIn.renameProfile(GUEST, "Kids") as Answered.Refused).reason)
        assertEquals(Answered.Failed, signedIn.renameProfile(GUEST, "Kids"))
        assertEquals("An id that is no path segment is not sent", Answered.Failed, signedIn.renameProfile("..", "Kids"))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun aListTheServerDidNotGiveIsReported(): Unit = runBlocking {
        server.enqueue(ContractExamples.refusal("not-signed-in"))
        server.enqueue(ContractExamples.refusal("unavailable"))
        server.enqueue(json(200, "{not json"))
        val signedIn = signedIn()

        assertEquals(Answered.Refused("not-signed-in", "sign-in"), signedIn.listProfiles())
        assertEquals(Answered.Refused("unavailable", "retry"), signedIn.listProfiles())
        assertEquals(Answered.Failed, signedIn.listProfiles())
    }

    // A server that can't be reached is told apart from one that answered as something else.
    @Test
    fun aServerThatCannotBeReachedGivesNoAnswer(): Unit = runBlocking {
        val signedIn = signedIn()
        server.close()

        assertEquals(Answered.NoAnswer, signedIn.listProfiles())
        assertEquals(Answered.NoAnswer, signedIn.selectProfile(GUEST))
        assertEquals(Answered.NoAnswer, signedIn.me())
    }

    // An account the sign-in provider gave no name leaves it out.
    @Test
    fun theAccountsNameIsTheServersOrNone(): Unit = runBlocking {
        server.enqueue(json(200, ContractExamples.answer("me", 200)))
        server.enqueue(json(200, """{"isOperator":false}"""))
        server.enqueue(ContractExamples.refusal("unavailable"))
        val signedIn = signedIn()

        assertEquals("Ada", (signedIn.me() as Answered.Ok).value.accountName)
        assertAsked("GET", "/api/v1/me")
        assertEquals(null, (signedIn.me() as Answered.Ok).value.accountName)
        assertEquals(Answered.Refused("unavailable", "retry"), signedIn.me())
    }

    private fun assertAsked(method: String, path: String): String {
        val asked = server.takeRequest()
        assertEquals(method, asked.method)
        assertEquals(path, asked.url.encodedPath)
        assertEquals("Bearer $CREDENTIAL", asked.headers["Authorization"])
        return asked.body?.utf8().orEmpty()
    }

    private fun signedIn(): SignedInServer {
        val address = (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address
        return SignIns().add(address, CREDENTIAL, Dns.SYSTEM)
    }
}
