package dev.octave.tv.player

import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogResult
import dev.octave.session.SignIns
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.library.readyVersionIds

internal const val MACHINES_TOO_SLOW = "machines-too-slow"

// The versions tried in this play: those tried before it, then the one asked for, or else the one the title's page
// shows first, which stands for the server's own choice.
internal fun triedVersions(ready: List<String>, asked: String?, before: List<String>): List<String> {
    val now = asked ?: ready.firstOrNull()
    if (now == null || before.contains(now)) return before.toList()
    return before + now
}

// The first ready version this play hasn't tried, if any.
internal fun untriedVersion(ready: List<String>, tried: List<String>): String? =
    ready.firstOrNull { it !in tried }

// The ready versions the title's page offers for Version, read from the signed-in server; none where it can't answer.
internal fun titleReadyVersionIds(signIns: SignIns, titleId: String): List<String>? {
    val title = (Catalog(SignedInCall(signIns)).getTitle(titleId) as? CatalogResult.Ok)?.value ?: return null
    return readyVersionIds(title)
}
