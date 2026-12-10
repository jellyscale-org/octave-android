package dev.octave.tv.library

import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import org.json.JSONObject

private const val VERSION_PREFIX = "/api/v1/"
private const val TITLES = "titles/"
private const val JSON = "application/json"

// The server as the pinned contract's example answers describe it, for debug builds and tests only: it sends
// nothing anywhere. Built from the text of `spec/contract/contract.json`.
// A title's id arrives already percent-encoded in the path, and is matched as it is, never decoded.
internal class ContractExamples(contract: String) : ServerCall {
    private val paths = JSONObject(contract).getJSONObject("paths")

    override fun get(path: String, query: Map<String, String>): ServerAnswer {
        if (!path.startsWith(VERSION_PREFIX)) return ServerAnswer.NoAnswer
        val rest = path.removePrefix(VERSION_PREFIX)
        if (rest.startsWith(TITLES)) return title(rest.removePrefix(TITLES))
        val operation = operation("/api/{version}/$rest") ?: return ServerAnswer.NoAnswer
        return ServerAnswer.Answer(200, examples(operation, "200").first())
    }

    // The example whose id is the one asked for, or the contract's answer for a title that isn't there.
    private fun title(id: String): ServerAnswer {
        val operation = operation("/api/{version}/titles/{titleId}") ?: return ServerAnswer.NoAnswer
        val found = examples(operation, "200").firstOrNull { JSONObject(it).optString("id") == id }
        if (found != null) return ServerAnswer.Answer(200, found)
        val notFound = examples(operation, "404").first { JSONObject(it).optString("reason") == TITLE_NOT_FOUND }
        return ServerAnswer.Answer(404, notFound)
    }

    private fun operation(template: String): JSONObject? = paths.optJSONObject(template)?.optJSONObject("get")

    // Each example answer for a status, as the server would send it.
    private fun examples(operation: JSONObject, status: String): List<String> {
        val content = operation.getJSONObject("responses").getJSONObject(status)
            .getJSONObject("content").getJSONObject(JSON)
        content.optJSONObject("example")?.let { return listOf(it.toString()) }
        val named = content.getJSONObject("examples")
        return named.keys().asSequence().map { named.getJSONObject(it).getJSONObject("value").toString() }.toList()
    }
}
