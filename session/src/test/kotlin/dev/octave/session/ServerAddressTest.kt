package dev.octave.session

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServerAddressTest {
    @Test
    fun plainHttpIsOfferedOnlyAtHomeAndOnlyWithAWarning() {
        val vectors = cases("host-classes.json").objects("vectors")
        assertTrue(vectors.size >= 94)

        vectors.forEach { vector ->
            val typed = vector.getString("url")
            val parsed = ServerAddress.parse(typed)
            if (vector.getString("class") == "public") {
                assertTrue(typed, parsed == ParsedAddress.PublicPlainHttp || parsed == ParsedAddress.Invalid)
                return@forEach
            }
            assertTrue(typed, parsed is ParsedAddress.NeedsWarning)
        }
    }

    @Test
    fun anHttpsAddressWithLookAlikeOrEncodedCharactersIsRefused() {
        cases("https-hosts.json").objects("refused").forEach { vector ->
            val typed = vector.getString("address")
            assertEquals(typed, ParsedAddress.Invalid, ServerAddress.parse(typed))
        }
    }

    @Test
    fun anHttpsAddressReachesTheHostAsWritten() {
        cases("https-hosts.json").objects("accepted").forEach { vector ->
            val expected = URI(vector.getString("serverUrl"))
            listOf(vector.getString("address"), vector.getString("serverUrl")).forEach { typed ->
                val url = (ServerAddress.parse(typed) as ParsedAddress.Ready).address.url
                assertEquals(typed, expected.host, url.host)
                assertEquals(typed, expected.path.ifEmpty { "/" }, url.encodedPath)
            }
        }
    }

    @Test
    fun anInvalidPunycodeHostIsRefusedOrKeptAsWritten() {
        cases("https-hosts.json").objects("invalidPunycode").forEach { vector ->
            val typed = vector.getString("address")
            val parsed = ServerAddress.parse(typed) as? ParsedAddress.Ready ?: return@forEach
            // The authority, because URI reads no host from some of these.
            assertEquals(typed, URI(typed).authority.lowercase(), parsed.address.url.host)
        }
    }

    @Test
    fun whatIsNotAWebAddressIsRefused() {
        listOf("", "media.local", "ftp://media.local", "https://name@media.example", "https://media.example?key=1", "https://media.example/#part")
            .forEach { typed -> assertEquals(typed, ParsedAddress.Invalid, ServerAddress.parse(typed)) }
    }

    @Test
    fun spacesAroundATypedAddressAreIgnored() {
        assertTrue(ServerAddress.parse("  https://media.example  ") is ParsedAddress.Ready)
    }

    private fun cases(name: String) = JSONObject(File("../spec/cases/$name").readText())

    private fun JSONObject.objects(name: String): List<JSONObject> {
        val array = getJSONArray(name)
        return List(array.length()) { array.getJSONObject(it) }
    }
}
