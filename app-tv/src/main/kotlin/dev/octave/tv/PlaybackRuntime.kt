package dev.octave.tv

import dev.octave.contract.CannotPlay
import dev.octave.contract.DeviceStatement
import dev.octave.contract.FailedTransformation
import dev.octave.contract.VideoCapability
import okhttp3.HttpUrl
import java.util.concurrent.Executor
import java.util.concurrent.Executors

internal const val PICTURE_AS_IT_IS = "as-it-is"
internal const val PICTURE_RE_ENCODED = "re-encoded"

// What this TV confirmed it cannot play, kept for the contract's `cannotPlay` list: the app keeps it, the server stores
// none of it. An entry is held for one server, and until the capability it was learned under changes. Memory only: it
// is forgotten when the app is.
// shortcut: only the picture's decoders are kept, so `video` is the capability basis; a failed sound track would add its
// own entries (a track id) and compare `audio` too.
internal class FailedPaths {
    private class Failed(val server: HttpUrl, val entry: CannotPlay, val video: List<VideoCapability>?)
    private class FailedTransform(val server: HttpUrl, val entry: FailedTransformation, val video: List<VideoCapability>?)

    private val kept = mutableListOf<Failed>()
    private val keptTransforms = mutableListOf<FailedTransform>()

    // The statement with what failed on [server] added to its lists. What this TV's decoders or display report now
    // differing from what they reported at the failure forgets the entry, since a decoder, driver or display change may
    // have mended it.
    @Synchronized
    fun stated(server: HttpUrl?, statement: DeviceStatement): DeviceStatement {
        kept.removeAll { it.video != statement.video }
        keptTransforms.removeAll { it.video != statement.video }
        val entries = kept.filter { it.server == server }.map { it.entry }
        val transforms = keptTransforms.filter { it.server == server }.map { it.entry }
        if (entries.isEmpty() && transforms.isEmpty()) return statement
        return statement.copy(
            cannotPlay = if (entries.isEmpty()) statement.cannotPlay else statement.cannotPlay.orEmpty() + entries,
            failedTransformations = if (transforms.isEmpty()) {
                statement.failedTransformations
            } else {
                statement.failedTransformations.orEmpty() + transforms
            },
        )
    }

    // A confirmed failure, learned under the capability [statement] states.
    @Synchronized
    fun failed(server: HttpUrl, entry: CannotPlay, statement: DeviceStatement) {
        if (kept.any { it.server == server && it.entry == entry }) return
        kept += Failed(server, entry, statement.video)
    }

    // A confirmed picture decoder failure on a client-side Dolby Vision transformation route.
    @Synchronized
    fun failedTransformation(server: HttpUrl, entry: FailedTransformation, statement: DeviceStatement) {
        if (keptTransforms.any { it.server == server && sameTransformation(it.entry, entry) }) return
        keptTransforms += FailedTransform(server, entry, statement.video)
    }

    // A playback of [versionId], its picture sent as [sent], showed its first frame: that path works now.
    @Synchronized
    fun played(server: HttpUrl, versionId: String, sent: String) {
        kept.removeAll {
            it.server == server &&
                it.entry.versionId == versionId &&
                it.entry.trackId == null &&
                (it.entry.picture ?: PICTURE_AS_IT_IS) == sent
        }
    }

    // A playback using [entry]'s client-side Dolby Vision transformation showed its first frame: that route works now.
    @Synchronized
    fun transformationPlayed(server: HttpUrl, entry: FailedTransformation) {
        keptTransforms.removeAll { it.server == server && sameTransformation(it.entry, entry) }
    }

    private fun sameTransformation(first: FailedTransformation, second: FailedTransformation): Boolean =
        first.versionId == second.versionId && first.from == second.from && first.to == second.to
}

// Shared playback executor and confirmed-failure ledger used by library, accounts, and player packages alike.
internal object PlaybackRuntime {
    // What this TV confirmed it cannot play, for the statement of every Play and playability request.
    var failed = FailedPaths()

    // One thread for every viewing, so a viewing's end is sent after whatever it sent before, even once its screen
    // has gone, and before the next viewing's Play.
    val reports: Executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "octave-playback").apply { isDaemon = true }
    }

    // Saves the viewer's picks, in the order made. A thread of its own, so a slow save holds back no report and no Play.
    val saves: Executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "octave-saves").apply { isDaemon = true }
    }
}
