package dev.octave.tv.library

import android.content.Context
import android.content.Intent
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.tv.sample.SampleRow
import dev.octave.design.R as SharedR

// Opened with this extra set to "examples", a debug build shows the server the pinned contract's example answers
// describe, through the Catalog library. Otherwise, the sample (README, Server titles). "empty" shows a server with
// nothing on it, "refused" one that refuses, and "slow" one that answers after a wait long enough to photograph what a
// list shows while it loads.
internal const val LIBRARY_EXTRA = "dev.octave.tv.library"
private const val EXAMPLES = "examples"
private const val EMPTY = "empty"
private const val REFUSED = "refused"
private const val SLOW = "slow"

// Opened with this extra set to "empty", a debug build's Home has nothing to continue, for looking at and
// photographing that screen.
internal const val HOME_EXTRA = "dev.octave.tv.home"
private const val EMPTY_HOME = "empty"

// The address the examples' facts are said to come from: the design's example, never a real server.
private const val EXAMPLE_ADDRESS = "media.example.com"

// The contract, copied into the debug build's assets from `spec/contract/`.
private const val CONTRACT_ASSET = "contract.json"

// Long enough to look at what a list shows while it loads, and to photograph it.
private const val SLOW_MILLIS = 20_000L

private const val REFUSED_BODY = """{"action":"retry","reason":"failed","service":"jellyscale"}"""

internal fun buildLibrary(context: Context, intent: Intent?): Library {
    val wanted = intent?.getStringExtra(LIBRARY_EXTRA)
    val library = when (wanted) {
        EXAMPLES, EMPTY, REFUSED, SLOW -> CatalogLibrary(Catalog(answering(context, wanted)), address = { EXAMPLE_ADDRESS })
        else -> SampleLibrary
    }
    if (intent?.getStringExtra(HOME_EXTRA) != EMPTY_HOME) return library
    return NoContinue(library)
}

// What the server does with a request: answers as the contract's examples describe, answers with nothing, refuses, or
// answers after a wait.
private fun answering(context: Context, wanted: String): ServerCall {
    val contract = context.assets.open(CONTRACT_ASSET).bufferedReader().use { it.readText() }
    val examples = ContractExamples(contract)
    return ServerCall { path, query ->
        when (wanted) {
            EMPTY -> ServerAnswer.Answer(200, nothingOf(path))
            REFUSED -> ServerAnswer.Answer(503, REFUSED_BODY)
            SLOW -> {
                Thread.sleep(SLOW_MILLIS)
                examples.get(path, query)
            }
            else -> examples.get(path, query)
        }
    }
}

private const val EMPTY_FILMS = """{"films":[],"next":null}"""
private const val EMPTY_SHOWS = """{"next":null,"shows":[]}"""
private const val EMPTY_CONTINUE = """{"entries":[],"next":null}"""

private fun nothingOf(path: String): String = when {
    path.startsWith("/api/v1/films") -> EMPTY_FILMS
    path.startsWith("/api/v1/shows") -> EMPTY_SHOWS
    else -> EMPTY_CONTINUE
}

// The same library with Continue watching taken out, as a server with nothing to continue answers.
private class NoContinue(private val library: Library) : Library by library {
    override fun home(): Loaded<List<SampleRow>> {
        val rows = library.home()
        if (rows !is Loaded.Ready) return rows
        return Loaded.Ready(rows.value.filterNot { it.heading == SharedR.string.heading_continue_watching })
    }
}
