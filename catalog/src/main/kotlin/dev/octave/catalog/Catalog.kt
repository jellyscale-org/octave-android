package dev.octave.catalog

import dev.octave.contract.Action
import dev.octave.contract.Film
import dev.octave.contract.FilmList
import dev.octave.contract.LetterListLetter
import dev.octave.contract.Refusal
import dev.octave.contract.SearchResults
import dev.octave.contract.Show
import dev.octave.contract.ShowList
import dev.octave.contract.decodeFilmList
import dev.octave.contract.decodeLetterList
import dev.octave.contract.decodeRefusal
import dev.octave.contract.decodeSearchResults
import dev.octave.contract.decodeShowList
import dev.octave.contract.nextAction

// The films and shows the signed-in viewer may see, and where their letters begin.
// The server's own paths, as the contract names them.
private const val filmsPath = "/api/v1/films"
private const val showsPath = "/api/v1/shows"
private const val filmLettersPath = "/api/v1/films/letters"
private const val showLettersPath = "/api/v1/shows/letters"
private const val titlesPath = "/api/v1/titles"
private const val continueWatchingPath = "/api/v1/continue-watching"
private const val searchPath = "/api/v1/search"

/** How a list is ordered. */
enum class CatalogSort(val wire: String) {
    NAME("name"),
    YEAR("year"),
    ADDED("added"),
}

/** Which way a list runs. */
enum class CatalogOrder(val wire: String) {
    ASC("asc"),
    DESC("desc"),
}

/** What one list request asks for. */
data class CatalogRequest(
    val sort: CatalogSort? = null,
    val order: CatalogOrder? = null,
    /** The server's own cursor: the page starts at it, inclusive. */
    val from: String? = null,
    /** How many entries a page holds at most. */
    val limit: Int? = null,
)

/** What the server answered. */
sealed interface CatalogResult<out T> {
    data class Ok<T>(val value: T) : CatalogResult<T>

    /** The server refused, and says what this app may do about it. */
    data class Refused(val reason: String, val action: Action) : CatalogResult<Nothing>

    /** The server answered as something else, or not at all. */
    data object Failed : CatalogResult<Nothing>
}

/** One answer from the server: its status and its body, or that there was none. */
sealed interface ServerAnswer {
    data class Answer(val status: Int, val body: String) : ServerAnswer
    data object NoAnswer : ServerAnswer
}

/**
 * The one authenticated client: every request to the server goes through one of these.
 *
 * The app shell wires this to the client Session gives, which holds the credential and the
 * server's address. This library sends no request of its own and knows no credential.
 */
fun interface ServerCall {
    /**
     * Sends one GET to the signed-in server and gives the status and body back. The path arrives
     * already percent-encoded: use it as it is, never encoding it again. The query values are not encoded.
     */
    fun get(path: String, query: Map<String, String>): ServerAnswer
}

/**
 * The films and shows the signed-in viewer may see, and where their letters begin.
 *
 * Every request goes through the [ServerCall] the app shell gives. The calls block, so they
 * belong on a background thread.
 */
class Catalog(private val server: ServerCall) {
    /** One page of films. */
    fun filmPage(request: CatalogRequest = CatalogRequest()): CatalogResult<FilmList> =
        decoded(server.get(filmsPath, listQuery(request)), ::decodeFilmList)

    /** One page of shows. */
    fun showPage(request: CatalogRequest = CatalogRequest()): CatalogResult<ShowList> =
        decoded(server.get(showsPath, listQuery(request)), ::decodeShowList)

    /** One page of what the viewer can carry on with, newest first; [from] is the page before's cursor. */
    fun continueWatchingPage(from: String? = null, limit: Int? = null): CatalogResult<ContinuePage> {
        val query = listQuery(CatalogRequest(from = from, limit = limit))
        return decoded(server.get(continueWatchingPath, query), ::decodeContinuePage)
    }

    /**
     * One page of the films and shows [query] finds, best match first; [from] is the page before's cursor. The query
     * goes as it is: the caller keeps it to 1 to 100 characters, as the server takes it.
     */
    fun searchPage(query: String, from: String? = null, limit: Int? = null): CatalogResult<SearchResults> {
        val asked = linkedMapOf("q" to query)
        asked.putAll(listQuery(CatalogRequest(from = from, limit = limit)))
        return decoded(server.get(searchPath, asked), ::decodeSearchResults)
    }

    /** Every film, page by page: the server's cursor goes back as from until the list ends. */
    fun allFilms(request: CatalogRequest = CatalogRequest()): CatalogResult<List<Film>> {
        val films = mutableListOf<Film>()
        val asked = mutableSetOf<String>()
        var from = request.from
        while (true) {
            if (from != null) asked.add(from)
            val page = filmPage(request.copy(from = from))
            val filmsPage = when (page) {
                is CatalogResult.Ok -> page.value
                is CatalogResult.Refused -> return page
                CatalogResult.Failed -> return CatalogResult.Failed
            }
            films.addAll(filmsPage.films)
            val next = filmsPage.next ?: return CatalogResult.Ok(films)
            // A cursor already asked for would go round the same pages for ever.
            if (!asked.add(next)) return CatalogResult.Ok(films)
            from = next
        }
    }

    /** Every show, page by page: the server's cursor goes back as from until the list ends. */
    fun allShows(request: CatalogRequest = CatalogRequest()): CatalogResult<List<Show>> {
        val shows = mutableListOf<Show>()
        val asked = mutableSetOf<String>()
        var from = request.from
        while (true) {
            if (from != null) asked.add(from)
            val page = showPage(request.copy(from = from))
            val showsPage = when (page) {
                is CatalogResult.Ok -> page.value
                is CatalogResult.Refused -> return page
                CatalogResult.Failed -> return CatalogResult.Failed
            }
            shows.addAll(showsPage.shows)
            val next = showsPage.next ?: return CatalogResult.Ok(shows)
            // A cursor already asked for would go round the same pages for ever.
            if (!asked.add(next)) return CatalogResult.Ok(shows)
            from = next
        }
    }

    /** Where each first letter begins, for a jump into the list in name order. */
    fun filmLetters(order: CatalogOrder = CatalogOrder.ASC): CatalogResult<List<LetterListLetter>> {
        val letters = decoded(server.get(filmLettersPath, mapOf("order" to order.wire)), ::decodeLetterList)
        return when (letters) {
            is CatalogResult.Ok -> CatalogResult.Ok(letters.value.letters)
            is CatalogResult.Refused -> letters
            CatalogResult.Failed -> CatalogResult.Failed
        }
    }

    /** Where each first letter begins, for a jump into the list in name order. */
    fun showLetters(order: CatalogOrder = CatalogOrder.ASC): CatalogResult<List<LetterListLetter>> {
        val letters = decoded(server.get(showLettersPath, mapOf("order" to order.wire)), ::decodeLetterList)
        return when (letters) {
            is CatalogResult.Ok -> CatalogResult.Ok(letters.value.letters)
            is CatalogResult.Refused -> letters
            CatalogResult.Failed -> CatalogResult.Failed
        }
    }

    /** One title's details: the answer names its kind, and the details follow that kind. */
    fun getTitle(titleId: String): CatalogResult<TitleDetails> {
        // A URL reads these as "this folder" or "the folder above", however they are escaped.
        if (titleId in unaskableIds) return CatalogResult.Failed
        return decoded(server.get(titlePath(titleId), emptyMap()), ::decodeTitleDetails)
    }
}

private val unaskableIds = setOf("", ".", "..")

// The title's id goes into the path as one segment: every other byte is escaped, so it cannot change the path.
private fun titlePath(titleId: String): String {
    val segment = buildString {
        for (byte in titleId.toByteArray(Charsets.UTF_8)) {
            val value = byte.toInt() and 0xFF
            val character = value.toChar()
            if (character in 'A'..'Z' || character in 'a'..'z' || character in '0'..'9' ||
                character == '-' || character == '_'
            ) {
                append(character)
            } else {
                append('%')
                append(hexDigits[value shr 4])
                append(hexDigits[value and 0x0F])
            }
        }
    }
    return "$titlesPath/$segment"
}

private const val hexDigits = "0123456789ABCDEF"

// The contract asks for one of each name, exactly as it names it.
private fun listQuery(request: CatalogRequest): Map<String, String> {
    val query = linkedMapOf<String, String>()
    request.sort?.let { query["sort"] = it.wire }
    request.order?.let { query["order"] = it.wire }
    request.from?.let { query["from"] = it }
    // A page holds 1 to 200 entries; any other number is an invalid request, so the server's own default stands.
    val limit = request.limit
    if (limit != null && limit in 1..200) query["limit"] = limit.toString()
    return query
}

// An answer the contract does not describe is not a crash: it is a failure to show anything.
private fun <T> decoded(answer: ServerAnswer, decode: (String) -> T): CatalogResult<T> = when (answer) {
    is ServerAnswer.NoAnswer -> CatalogResult.Failed
    is ServerAnswer.Answer -> decodedAnswer(answer, decode)
}

private fun <T> decodedAnswer(answer: ServerAnswer.Answer, decode: (String) -> T): CatalogResult<T> {
    if (answer.status == 200) {
        return try {
            CatalogResult.Ok(decode(answer.body))
        } catch (error: IllegalArgumentException) {
            CatalogResult.Failed
        }
    }
    val refusal = refusalOf(answer.body)
    if (refusal == null) return CatalogResult.Failed
    return CatalogResult.Refused(refusal.reason, refusal.nextAction())
}

// Only jellyscale may refuse this app's requests.
private fun refusalOf(body: String): Refusal? = try {
    decodeRefusal(body)
} catch (error: IllegalArgumentException) {
    null
}
