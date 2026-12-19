package dev.octave.tv.title

import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import dev.octave.tv.KeyGate
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TitleData
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleTitle

// Whether a title is a film or a show, as the card or row that opens its page knows before the server answers.
internal enum class TitleKind { Film, Show }

// A card's kind as its page's: an episode's card opens its show's page.
internal fun SampleKind.titleKind(): TitleKind = when (this) {
    is SampleKind.Film -> TitleKind.Film
    is SampleKind.Show, is SampleKind.Episode -> TitleKind.Show
}

internal fun SampleTitle.titleKind(): TitleKind = when (this) {
    is SampleTitle.Film -> TitleKind.Film
    is SampleTitle.Show -> TitleKind.Show
}

// An open film's or show's page: what has focus there, and how the remote moves it.
internal sealed interface TitlePageState {
    // The server's id for the title, and its name, as the card that opened it gave them.
    val id: String
    val name: String

    // A film or a show; none where nothing that opened the page said which.
    val kind: TitleKind?

    // The page's opening focus: its primary action.
    fun focusOpening()

    // Where focus was on the page when it left for the rail or the player: the page's opening focus unless the page
    // keeps its place.
    fun focusLast() = focusOpening()

    // A direction pressed on the page. Answers whether the page took it: every direction stays on the page but Left
    // from its leftmost item, which the rail takes.
    fun press(key: Key): Boolean

    // Back: answers whether the page kept it, stepping out a part at a time, or whether the page should close.
    fun back(): Boolean

    // Any key before it reaches what has focus, such as a held Select. Answers whether the page took it.
    fun key(event: KeyEvent): Boolean = false

    // Choose another version: Version opens at the first version this play hasn't tried, and its tried versions go
    // on with its next Play. Answers whether this page took the choice; otherwise the page is opened afresh.
    fun openVersionChoice(choice: VersionChoice): Boolean = false
}

// While the server is asked: the title, from the card, and Play's place, focused and doing nothing, so focus doesn't
// jump when the page fills in. Left reaches the rail and Back closes the page. A version choice waits for the loaded
// page.
internal class LoadingPage(
    override val id: String,
    override val name: String,
    override val kind: TitleKind?,
    val versionChoice: VersionChoice? = null,
) : TitlePageState {
    val play = FocusRequester()

    override fun focusOpening() {
        play.requestFocus()
    }

    override fun press(key: Key) = key != Key.DirectionLeft

    override fun back() = false
}

// The reason's words in place of the page, with its button focused. Back leaves.
internal class MessagePage(
    override val id: String,
    override val name: String,
    override val kind: TitleKind?,
    val problem: Loaded.Problem,
) : TitlePageState {
    val button = FocusRequester()

    override fun focusOpening() {
        button.requestFocus()
    }

    override fun press(key: Key) = true

    override fun back() = false
}

// The page for a title: at once where the library has it at hand, else the waiting page, which the app shell fills.
internal fun openingPage(
    id: String,
    name: String,
    kind: TitleKind?,
    library: Library,
    gate: KeyGate,
    play: (PlayAsk) -> Unit,
    versionChoice: VersionChoice? = null,
    continuing: (String) -> SampleCard? = { null },
): TitlePageState {
    if (!library.atHand) return LoadingPage(id, name, kind, versionChoice)
    return loadedPage(id, name, kind, library.title(id), gate, play, versionChoice, continuing)
}

internal fun loadedPage(
    id: String,
    name: String,
    kind: TitleKind?,
    loaded: Loaded<TitleData>,
    gate: KeyGate,
    play: (PlayAsk) -> Unit,
    versionChoice: VersionChoice? = null,
    // The title's card in Continue watching, by its id: a page shows Resume where there is one.
    continuing: (String) -> SampleCard? = { null },
): TitlePageState = when (loaded) {
    Loaded.Loading -> LoadingPage(id, name, kind, versionChoice)
    is Loaded.Problem -> problemPage(id, name, kind, loaded)
    is Loaded.Ready -> when (val title = loaded.value) {
        is TitleData.Film -> FilmPageState(title.page, gate, play, versionChoice, continuing)
        is TitleData.Show -> ShowPageState(title.page, gate, play, versionChoice, continuing)
    }
}

// shortcut: a title gone stays in the lists until Octave opens again, where the reason's words ask that it leave them
// until they refresh; remove it once lists refresh while Octave is open.
private fun problemPage(id: String, name: String, kind: TitleKind?, problem: Loaded.Problem): TitlePageState =
    MessagePage(id, name, kind, problem)

// Kept across Android rebuilding the screen: which title is open, and whether a film or a show. The page opens again
// on its opening focus.
internal fun titlePageSaver(
    library: Library,
    gate: KeyGate,
    play: (PlayAsk) -> Unit,
    continuing: (String) -> SampleCard? = { null },
): Saver<TitlePageState?, List<String>> = Saver(
    save = { page -> page?.let { listOf(it.id, it.name, it.kind?.name.orEmpty()) } },
    restore = { (id, name, kind) ->
        val opened = TitleKind.entries.firstOrNull { it.name == kind }
        openingPage(id, name, opened, library, gate, play, continuing = continuing)
    },
)
