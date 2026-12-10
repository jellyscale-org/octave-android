package dev.octave.tv.library

import android.content.Context
import android.content.Intent
import dev.octave.catalog.Catalog
import dev.octave.tv.sample.SampleRow
import dev.octave.design.R as SharedR

// Opened with this extra set to "examples", a debug build shows the server the pinned contract's example answers
// describe, through the Catalog library. Otherwise, the sample (README, Server titles).
internal const val LIBRARY_EXTRA = "dev.octave.tv.library"
private const val EXAMPLES = "examples"

// Opened with this extra set to "empty", a debug build's Home has nothing to continue, for looking at and
// photographing that screen.
internal const val HOME_EXTRA = "dev.octave.tv.home"
private const val EMPTY = "empty"

// The contract, copied into the debug build's assets from `spec/contract/`.
private const val CONTRACT_ASSET = "contract.json"

internal fun buildLibrary(context: Context, intent: Intent?): Library {
    val library = if (intent?.getStringExtra(LIBRARY_EXTRA) != EXAMPLES) {
        SampleLibrary
    } else {
        val contract = context.assets.open(CONTRACT_ASSET).bufferedReader().use { it.readText() }
        CatalogLibrary(Catalog(ContractExamples(contract)))
    }
    if (intent?.getStringExtra(HOME_EXTRA) != EMPTY) return library
    return NoContinue(library)
}

// The same library with Continue watching taken out, as a server with nothing to continue answers.
private class NoContinue(private val library: Library) : Library by library {
    override fun home(): Loaded<List<SampleRow>> {
        val rows = library.home()
        if (rows !is Loaded.Ready) return rows
        return Loaded.Ready(rows.value.filterNot { it.heading == SharedR.string.heading_continue_watching })
    }
}
