package dev.octave.session

import dev.octave.contract.LanguagePreferences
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

private const val CREDENTIAL = "language-test-credential"
private val ENGLISH_WHEN_NEEDED = LanguagePreferences("preferred", "eng", "eng", "when-needed")

// The languages a profile keeps, and the profiles to know whose they are.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LanguageCallsTest {
    private val server = MockWebServer()

    @Before
    fun start() = server.start(InetAddress.getByName("127.0.0.1"), 0)

    @After
    fun stop() = server.close()

    @Test
    fun theProfilesAreAskedForWithTheCredential(): Unit = runBlocking {
        server.enqueue(json(200, ContractExamples.answer("listProfiles", 200)))

        val answered = signedIn().listProfiles() as Answered.Ok
        assertEquals(Profile(current = true, id = "1f8f7c2a-4a63-4b8e-9fd4-6b7f9b4e2a10", name = "Ada"), answered.value.first())
        assertAsked("GET", "/api/v1/profiles")
    }

    @Test
    fun theLanguagesAreAskedForWithTheCredential(): Unit = runBlocking {
        server.enqueue(json(200, ContractExamples.answer("getLanguagePreferences", 200)))

        assertEquals(Answered.Ok(LanguagePreferences("original", null, null, "off")), signedIn().languagePreferences())
        assertAsked("GET", "/api/v1/preferences/languages")
    }

    @Test
    fun aSaveSendsTheWholeSetAndAnswersWhatWasKept(): Unit = runBlocking {
        server.enqueue(json(200, ContractExamples.answer("setLanguagePreferences", 200)))

        assertEquals(Answered.Ok(ENGLISH_WHEN_NEEDED), signedIn().keepLanguagePreferences(ENGLISH_WHEN_NEEDED))
        val sent = JSONObject(assertAsked("PUT", "/api/v1/preferences/languages"))
        assertEquals("preferred", sent.getString("audioMode"))
        assertEquals("eng", sent.getString("preferredAudioLanguage"))
        assertEquals("eng", sent.getString("preferredSubtitleLanguage"))
        assertEquals("when-needed", sent.getString("subtitleMode"))
    }

    @Test
    fun aRefusalARedirectAndAMalformedAnswerAreReported(): Unit = runBlocking {
        val redirect = MockResponse.Builder().code(302).addHeader("Location", server.url("/other")).build()
        val calls = listOf<suspend () -> Answered<*>>(
            { signedIn().listProfiles() },
            { signedIn().languagePreferences() },
            { signedIn().keepLanguagePreferences(ENGLISH_WHEN_NEEDED) },
        )
        for (call in calls) {
            server.enqueue(ContractExamples.refusal("not-signed-in"))
            server.enqueue(redirect)
            server.enqueue(json(200, "{not json"))

            assertEquals(Answered.Refused("not-signed-in", "sign-in"), call())
            assertEquals(Answered.Failed, call())
            assertEquals(Answered.Failed, call())
        }
        assertEquals("A redirect must not be followed", calls.size * 3, server.requestCount)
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
