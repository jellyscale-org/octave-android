package dev.octave.tv.accounts

import dev.octave.tv.Sent
import dev.octave.tv.answer
import dev.octave.tv.empty
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.MockResponse
import org.json.JSONArray
import org.json.JSONObject

private const val PROFILES = "/api/v1/profiles"
private const val SELECTED = "/api/v1/profiles/selected"
private const val NAME = "/name"
private const val ME = "/api/v1/me"
private const val NO_SUCH_PROFILE = """{"action":"update-app","reason":"invalid-request","service":"jellyscale"}"""

internal data class Served(val id: String, val name: String)

// The profiles of each sign-in on a fake jellyscale, the first selected until another is; one nobody named profiles
// for has Maya. As the contract says, a playback keeps the profile it started under, and its reports count only while
// the sign-in is still on that profile.
internal class ServedProfiles {
    private val kept = ConcurrentHashMap<String, List<Served>>()
    private val selected = ConcurrentHashMap<String, String>()
    private val startedUnder = ConcurrentHashMap<String, String>()

    @Volatile var accountName: String? = null

    // Each answers in the server's place; null leaves the server to answer.
    @Volatile var list: ((Sent) -> MockResponse?)? = null
    @Volatile var selection: ((Sent) -> MockResponse?)? = null
    @Volatile var naming: ((Sent) -> MockResponse?)? = null
    @Volatile var renaming: ((Sent) -> MockResponse?)? = null

    // The profile each report that counted was kept for, and how many counted for nobody.
    val reportsKept = CopyOnWriteArrayList<String>()
    val reportsDropped = CopyOnWriteArrayList<String>()

    fun has(credential: String, vararg profiles: Pair<String, String>) {
        kept["Bearer $credential"] = profiles.map { (id, name) -> Served(id, name) }
    }

    // The profile a request is answered for.
    fun actingAs(asked: Sent): String = of(asked).let { profiles ->
        selected[asked.authorization.orEmpty()].takeIf { id -> profiles.any { it.id == id } } ?: profiles.first().id
    }

    fun answerTo(asked: Sent): MockResponse? = when {
        asked.path == PROFILES && asked.method == "GET" -> list?.invoke(asked) ?: listed(asked)
        asked.path == SELECTED && asked.method == "PUT" -> selection?.invoke(asked) ?: select(asked)
        asked.path.endsWith(NAME) && asked.method == "PUT" -> renaming?.invoke(asked) ?: rename(asked)
        asked.path == ME && asked.method == "GET" -> naming?.invoke(asked) ?: answer(200, me())
        else -> null
    }

    // As the server lists them.
    fun listed(asked: Sent): MockResponse = answer(200, listFor(asked))

    // As the server makes a selection.
    fun select(asked: Sent): MockResponse {
        val id = asked.json.getString("profileId")
        if (of(asked).none { it.id == id }) return answer(400, NO_SUCH_PROFILE)
        selected[asked.authorization.orEmpty()] = id
        return empty(204)
    }

    // Kept without the spaces around it.
    private fun rename(asked: Sent): MockResponse {
        val id = asked.path.removeSuffix(NAME).substringAfterLast('/')
        val named = Served(id, asked.json.getString("name").trim())
        kept[asked.authorization.orEmpty()] = of(asked).map { if (it.id == id) named else it }
        return answer(200, profileJson(named, actingAs(asked)).toString())
    }

    fun started(playbackId: String, asked: Sent) {
        startedUnder[playbackId] = actingAs(asked)
    }

    fun reported(asked: Sent) {
        val profile = startedUnder[asked.path.removeSuffix("/reports").substringAfterLast('/')] ?: return
        (if (profile == actingAs(asked)) reportsKept else reportsDropped).add(profile)
    }

    private fun of(asked: Sent): List<Served> = kept[asked.authorization.orEmpty()] ?: listOf(Served(MAYA, "Maya"))

    private fun listFor(asked: Sent): String {
        val current = actingAs(asked)
        val profiles = of(asked).map { profileJson(it, current) }
        return JSONObject().put("profiles", JSONArray(profiles)).toString()
    }

    private fun profileJson(profile: Served, current: String): JSONObject =
        JSONObject().put("current", profile.id == current).put("id", profile.id).put("name", profile.name)

    private fun me(): String = JSONObject().put("isOperator", false).putOpt("accountName", accountName).toString()
}
