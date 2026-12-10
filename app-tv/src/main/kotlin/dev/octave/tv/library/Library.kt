package dev.octave.tv.library

import android.content.res.AssetManager
import dev.octave.contract.Action
import dev.octave.session.SignIns
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle

// What the library gave for one request.
internal sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>

    data class Ready<T>(val value: T) : Loaded<T>

    // The server's reason and what the viewer may do about it; GENERAL_REASON where it answered as something else,
    // or not at all.
    data class Problem(val reason: String, val action: Action) : Loaded<Nothing>
}

// Not a server reason: it selects the general words.
internal const val GENERAL_REASON = "octave.unknown-reason"

internal const val TITLE_NOT_FOUND = "title-not-found"

internal fun <T> Loaded<T>.readyValue(): T? = (this as? Loaded.Ready)?.value

// One title's page, as its kind needs.
internal sealed interface TitleData {
    data class Film(val page: SampleFilmPage) : TitleData

    data class Show(val page: SampleShowPage) : TitleData
}

// What Play on one of the library's titles plays.
internal sealed interface Plays {
    // The debug build's test film, for every sample title; nothing in a build without it.
    data object TestFilm : Plays

    // Nothing: plays nothing, as a library with no film to send and no server to ask.
    data object Nothing : Plays

    // The title's own film, from the server the TV is signed in to, so a viewer never sees the test film in place of
    // the title they chose.
    class FromServer(val signIns: SignIns) : Plays
}

// Where Home, Films, Shows and the title pages get their titles. A call blocks while a server answers, so it belongs
// off the main thread unless the library is `atHand`.
internal interface Library {
    // Every answer is already at hand: screens open on it with no wait, as they always have on the sample.
    val atHand: Boolean

    val plays: Plays

    // The initial on the account button; none where the account has no name, as a server's has none yet.
    val accountInitial: String?

    fun home(): Loaded<List<SampleRow>>

    // Newest added first, as the grids expect.
    fun films(): Loaded<List<SampleTitle>>

    fun shows(): Loaded<List<SampleTitle>>

    fun title(id: String): Loaded<TitleData>

    // Where the pictures its titles name come from.
    fun pictures(assets: AssetManager): PictureSource
}
