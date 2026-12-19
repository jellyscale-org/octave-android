package dev.octave.tv.library

import android.content.Context
import android.content.Intent
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.contract.Action
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleHomeData

// Opened with this extra set to "examples", a debug build shows the server the pinned contract's example answers
// describe, through the Catalog library. Otherwise, the sample (README, Server titles). "empty" shows a server with
// nothing on it, "refused" one that refuses, and "slow" one that answers after a wait long enough to photograph what a
// list shows while it loads.
internal const val LIBRARY_EXTRA = "dev.octave.tv.library"
private const val EXAMPLES = "examples"
private const val EMPTY = "empty"
private const val REFUSED = "refused"
private const val SLOW = "slow"

// Opened with this extra set to "continue", the sample's Home has titles to continue; set to "empty", a server's Home
// has nothing to continue; set to "failed", Continue watching doesn't load: for looking at and photographing each.
// Without it the sample has nothing to continue, and a server what its examples give.
internal const val HOME_EXTRA = "dev.octave.tv.home"
private const val EMPTY_HOME = "empty"
private const val CONTINUE_HOME = "continue"
private const val FAILED_HOME = "failed"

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
    return when (intent?.getStringExtra(HOME_EXTRA)) {
        EMPTY_HOME -> NoContinue(library)
        CONTINUE_HOME -> SampleContinue(library)
        FAILED_HOME -> FailedContinue(library)
        else -> library
    }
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

// The same library with nothing to continue, as a server with nothing to continue answers.
private class NoContinue(library: Library) : Library by library {
    override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(emptyList())
}

// The same library with the sample's titles to continue.
private class SampleContinue(library: Library) : Library by library {
    override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(SampleHomeData.continuing)
}

// The same library, whose Continue watching doesn't load as Octave opens, then brings the sample's titles on Try
// again.
private class FailedContinue(library: Library) : Library by library {
    private var asked = false

    override fun continueWatching(): Loaded<List<SampleCard>> {
        if (asked) return Loaded.Ready(SampleHomeData.continuing)
        asked = true
        return Loaded.Problem(GENERAL_REASON, Action.RETRY)
    }
}
