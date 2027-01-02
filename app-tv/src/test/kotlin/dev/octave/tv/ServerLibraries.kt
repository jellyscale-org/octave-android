package dev.octave.tv

import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import dev.octave.tv.accounts.ScriptedProfiles
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.ContractExamples
import dev.octave.tv.library.Library
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleTitle
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import org.json.JSONObject

// Octave as a server would fill it: the Catalog library, asking a server made of the pinned contract's example
// answers, changed where a test needs another answer. Nothing is sent anywhere.

private val contractExamples by lazy { ContractExamples(File("../spec/contract/contract.json").readText()) }

// The examples with nothing to continue, so Home is the one the server tests look at; Continue watching's own tests
// serve the contract's example of it.
internal val examples = ServerCall { path, query ->
    if (path == CONTINUE_WATCHING) ServerAnswer.Answer(200, NOTHING_TO_CONTINUE) else contractExamples.get(path, query)
}

private const val UNAVAILABLE = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""
private const val NOT_FOUND = """{"action":"reload","reason":"title-not-found","service":"jellyscale"}"""

private fun libraryOf(server: ServerCall): Library = CatalogLibrary(Catalog(server))

private fun isTitle(path: String) = path.startsWith("/api/v1/titles/")

// The example show with a named season, an empty and a whitespace-only name, and its specials after them.
internal fun namedSeasonsLibrary(): Library = libraryOf { path, query ->
    val answer = examples.get(path, query)
    if (!isTitle(path) || answer !is ServerAnswer.Answer) return@libraryOf answer
    ServerAnswer.Answer(answer.status, withNamedSeasons(answer.body))
}

private fun withNamedSeasons(body: String): String {
    val title = JSONObject(body)
    if (title.getString("kind") != "show") return body
    val seasons = title.getJSONArray("seasons")
    val first = seasons.getJSONObject(0).toString()
    seasons.put(JSONObject(first).put("id", "named-season").put("number", 2).put("name", "The Last Winter"))
    seasons.put(JSONObject(first).put("id", "empty-name").put("number", 3).put("name", ""))
    seasons.put(JSONObject(first).put("id", "blank-name").put("number", 4).put("name", "  "))
    seasons.put(JSONObject(first).put("id", "specials").put("number", 0).put("specials", true))
    return title.toString()
}

// The contract's films and shows, as its examples give them.
internal fun examplesLibrary(): Library = CatalogLibrary(Catalog(examples))

// The address the TVs in these tests are signed in to, which the title pages name as their facts' source.
internal const val FACTS_ADDRESS = "media.example.com"

// The contract's films and shows from a server signed in to at an address, so a film's page shows the facts it
// reports.
internal fun factsLibrary(): Library = CatalogLibrary(Catalog(examples), address = { FACTS_ADDRESS })

// As factsLibrary, but the studio's name carries a control and a direction mark, and the director is blank.
internal fun markedFactsLibrary(): Library = CatalogLibrary(
    Catalog { path, query ->
        val answer = examples.get(path, query)
        if (!isTitle(path) || answer !is ServerAnswer.Answer) return@Catalog answer
        val marked = answer.body
            .replace("\"Studio One\"", "\"Studio\\u202E One\\u0007\"")
            .replace("\"Director A\"", "\"   \"")
        ServerAnswer.Answer(answer.status, marked)
    },
    address = { FACTS_ADDRESS },
)

// As factsLibrary, but the film's description, director, studio and cast are blank: only its genres and rating show.
internal fun ratedOnlyLibrary(): Library = CatalogLibrary(
    Catalog { path, query ->
        val answer = examples.get(path, query)
        if (!isTitle(path) || answer !is ServerAnswer.Answer) return@Catalog answer
        val blank = listOf("A keeper returns to a coast lashed by storms.", "Director A", "Studio One", "Performer A", "Performer B")
            .fold(answer.body) { body, words -> body.replace("\"$words\"", "\"   \"") }
        ServerAnswer.Answer(answer.status, blank)
    },
    address = { FACTS_ADDRESS },
)

// The server refuses the lists until the test lets it answer. Counting requests would not do: Robolectric may open
// Octave twice, and the first may ask too.
internal class RefusesListsFixture {
    @Volatile var answering = false

    val library: Library = libraryOf { path, query ->
        if (answering) examples.get(path, query) else ServerAnswer.Answer(503, UNAVAILABLE)
    }

    fun install() = TestOctaveApp.configure(library = { library })
}

// The server holds every list until the test lets it answer, so each screen shows its titles loading.
internal class SlowListsFixture {
    val answer = CountDownLatch(1)

    val library: Library = libraryOf { path, query ->
        if (!isTitle(path)) answer.await(TITLE_WAIT_SECONDS, TimeUnit.SECONDS)
        examples.get(path, query)
    }

    fun install() = TestOctaveApp.configure(library = { library })
}

// The server refuses Shows' whole list, and answers everything else, Recently added's few newest shows included.
internal fun refusesShowsLibrary(): Library = libraryOf { path, query ->
    val wholeList = path.startsWith("/api/v1/shows") && "limit" !in query
    if (wholeList) ServerAnswer.Answer(503, UNAVAILABLE) else examples.get(path, query)
}

// The server refuses Home's few newest titles until the test lets it answer, and answers the whole lists.
internal class RefusesHomeFixture {
    @Volatile var answering = false

    val library: Library = libraryOf { path, query ->
        val homeList = "limit" in query
        if (homeList && !answering) ServerAnswer.Answer(503, UNAVAILABLE) else examples.get(path, query)
    }

    fun install() = TestOctaveApp.configure(library = { library })
}

// The server holds every list until the test lets it answer, then refuses them all, or, once `empty`, answers that
// there are none; `served` says it has answered.
internal class HeldListsFixture {
    val answer = CountDownLatch(1)
    @Volatile var empty = false
    @Volatile var served = false

    val library: Library = libraryOf { path, query ->
        if (isTitle(path)) return@libraryOf examples.get(path, query)
        answer.await(LIST_WAIT_SECONDS, TimeUnit.SECONDS)
        served = true
        if (empty) emptyServer.get(path, query) else ServerAnswer.Answer(503, UNAVAILABLE)
    }

    fun install() = TestOctaveApp.configure(library = { library })
}

private const val EMPTY_FILMS = """{"films":[],"next":null}"""
private const val EMPTY_SHOWS = """{"next":null,"shows":[]}"""

// A server with nothing on it.
internal val emptyServer = ServerCall { path, _ ->
    val body = when {
        path.startsWith("/api/v1/shows") -> EMPTY_SHOWS
        path == CONTINUE_WATCHING -> NOTHING_TO_CONTINUE
        else -> EMPTY_FILMS
    }
    ServerAnswer.Answer(200, body)
}

// A library with no films and no shows yet.
internal fun emptyLibrary(): Library = libraryOf(emptyServer)

// Octave opens holding a sign-in to a server with nothing on it: the empty states name that server.
internal fun configureEmptyHeldSignIn() = TestOctaveApp.configure(
    library = { emptyLibrary() },
    signIn = { ScriptedSignIn(keepsSignIn = true) },
    signIns = { SignIns().apply { add(HELD_ACCOUNT, "held-credential", Dns.SYSTEM, HELD_SIGNED_IN_ON) } },
    profileCalls = { ScriptedProfiles() },
)

private const val FAILED = """{"action":"retry","reason":"failed","service":"jellyscale"}"""

// Octave opens holding a sign-in to a server that refuses every list, so a list's failure names the address it asked.
internal fun configureFailedListsHeldSignIn() = TestOctaveApp.configure(
    library = {
        libraryOf { path, query ->
            if (isTitle(path)) examples.get(path, query) else ServerAnswer.Answer(503, FAILED)
        }
    },
    signIn = { ScriptedSignIn(keepsSignIn = true) },
    signIns = { SignIns().apply { add(HELD_ACCOUNT, "held-credential", Dns.SYSTEM, HELD_SIGNED_IN_ON) } },
    profileCalls = { ScriptedProfiles() },
)

// Every title has gone from the server since its list was read.
internal fun titleGoneLibrary(): Library = libraryOf { path, query ->
    if (isTitle(path)) ServerAnswer.Answer(404, NOT_FOUND) else examples.get(path, query)
}

// The film is on the server but can't play yet.
internal fun notReadyLibrary(): Library = libraryOf { path, query ->
    val answer = examples.get(path, query)
    if (!isTitle(path) || answer !is ServerAnswer.Answer) return@libraryOf answer
    ServerAnswer.Answer(answer.status, answer.body.replaceFirst("\"ready\":true", "\"ready\":false"))
}

private const val ASK_OPERATOR = """{"action":"ask-operator","reason":"version-not-served","service":"jellyscale"}"""

// The server refuses the lists, and says only whoever runs it can help.
internal fun listsAskOperatorLibrary(): Library = libraryOf { path, query ->
    if (isTitle(path)) examples.get(path, query) else ServerAnswer.Answer(404, ASK_OPERATOR)
}

// The server refuses every title the same way.
internal fun titleAskOperatorLibrary(): Library = libraryOf { path, query ->
    if (isTitle(path)) ServerAnswer.Answer(404, ASK_OPERATOR) else examples.get(path, query)
}

// The server refuses titles until the test lets it answer.
internal class RefusesTitlesFixture {
    @Volatile var answering = false

    val library: Library = libraryOf { path, query ->
        if (!isTitle(path) || answering) examples.get(path, query) else ServerAnswer.Answer(503, UNAVAILABLE)
    }

    fun install() = TestOctaveApp.configure(library = { library })
}

// A title's answer waits until the test lets it through, once the test says it holds: Home asks for its lead's page
// before it shows, and that answer comes at once.
internal open class SlowTitleFixture(
    address: String? = null,
    private val edit: (String) -> String = { it },
) {
    @Volatile var holds = false

    // Counted down once the title's request has reached the server. Octave asks from a background thread, which a
    // busy machine may not have started yet when the test's next press arrives.
    val titleAsked = CountDownLatch(1)

    val answerTitle = CountDownLatch(1)

    // Counted down once the title's answer has left the server.
    val titleAnswered = CountDownLatch(1)

    val library: Library = CatalogLibrary(
        Catalog { path, query ->
            if (!isTitle(path) || !holds) return@Catalog examples.get(path, query)
            titleAsked.countDown()
            answerTitle.await(TITLE_WAIT_SECONDS, TimeUnit.SECONDS)
            val answer = examples.get(path, query)
            titleAnswered.countDown()
            if (answer !is ServerAnswer.Answer) return@Catalog answer
            ServerAnswer.Answer(answer.status, edit(answer.body))
        },
        address = { address },
    )

    fun install() = TestOctaveApp.configure(library = { library })
}

// As SlowTitleFixture, with the facts TMDB gives: a film's page fills in with its description, two lines long as most are.
internal fun slowFactsFixture(): SlowTitleFixture =
    SlowTitleFixture(FACTS_ADDRESS) { it.replace(SHORT_SYNOPSIS, LONG_SYNOPSIS) }

private const val SHORT_SYNOPSIS = "A keeper returns to a coast lashed by storms."
private const val LONG_SYNOPSIS = "A lighthouse keeper returns to the coast he left as a boy, where the storms that " +
    "took his father have begun again, and the village below the light has stopped answering its radio."

private const val TITLE_WAIT_SECONDS = 10L

// A show on the server with no episode yet.
internal fun noEpisodesLibrary(): Library = libraryOf { path, query ->
    val answer = examples.get(path, query)
    if (!isTitle(path) || answer !is ServerAnswer.Answer) return@libraryOf answer
    ServerAnswer.Answer(answer.status, answer.body.replace(Regex("\"seasons\":\\[.*]"), "\"seasons\":[]"))
}

// The server knows no year for the film and gives no facts from TMDB: its page has no meta line and no description.
internal fun noYearLibrary(): Library = libraryOf { path, query ->
    val answer = examples.get(path, query)
    if (!isTitle(path) || answer !is ServerAnswer.Answer) return@libraryOf answer
    ServerAnswer.Answer(answer.status, answer.body.replace(Regex("\"year\":\\d+"), "\"year\":null"))
}

// The server doesn't know how long the film is.
internal fun noRunningTimeLibrary(): Library = libraryOf { path, query ->
    val answer = examples.get(path, query)
    if (!isTitle(path) || answer !is ServerAnswer.Answer) return@libraryOf answer
    ServerAnswer.Answer(answer.status, answer.body.replace(Regex("\"lengthMs\":\\d+"), "\"lengthMs\":null"))
}

private const val NOT_SIGNED_IN = """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}"""

// Octave signs in first, then shows the server's titles until the test has the server end the TV's sign-in.
internal class SignedOutFixture {
    @Volatile var signedIn = true

    val signIn = ScriptedSignIn()

    val library: Library = libraryOf { path, query ->
        if (signedIn) examples.get(path, query) else ServerAnswer.Answer(401, NOT_SIGNED_IN)
    }

    fun install() = TestOctaveApp.configure(library = { library }, signIn = { signIn })
}

// Octave signs in, but holds no sign-in to send with its requests, as after Android ended it and brought its screen
// back.
internal class NoSignInHeldFixture {
    val signIn = ScriptedSignIn()
    val library: Library = libraryOf(SignedInCall(SignIns()))

    fun install() = TestOctaveApp.configure(library = { library }, signIn = { signIn })
}

// Octave opens holding a sign-in, as after a restart in a build that keeps it, with the server's titles.
internal class HeldSignInFixture {
    val signIn = ScriptedSignIn(keepsSignIn = true)
    val signIns = SignIns().apply { add(HELD_ACCOUNT, "held-credential", Dns.SYSTEM, HELD_SIGNED_IN_ON) }
    val profileCalls = ScriptedProfiles()
    val library: Library = libraryOf(examples)

    fun install() = TestOctaveApp.configure(
        library = { library },
        signIn = { signIn },
        signIns = { signIns },
        profileCalls = { profileCalls },
    )
}

// The account a test TV holds as it opens, on a server this computer may reach.
internal val HELD_ACCOUNT: ServerAddress =
    (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address

// 3 December 2026, 9:00 UTC: the day the held sign-in was approved.
internal const val HELD_SIGNED_IN_ON = 1_796_298_000_000L

// The lists' answers wait until the test lets them through, so that a test can see what a list shows meanwhile. Home's
// lead, the newest film, leads a row of posters, as the state boards draw it; a title's own page and the filters answer
// at once.
internal class SlowLeadListsFixture {
    // Counted down once a list's request has reached the server.
    val listsAsked = CountDownLatch(1)

    val answerLists = CountDownLatch(1)

    val library: Library = CatalogLibrary(Catalog { path, query ->
        if (isTitle(path) || path.endsWith("/filters")) return@Catalog examples.get(path, query)
        listsAsked.countDown()
        answerLists.await(LIST_WAIT_SECONDS, TimeUnit.SECONDS)
        examples.get(path, query)
    })

    fun install() = TestOctaveApp.configure(library = { library })
}

// Home as the sample draws it, answered after the test lets it through: the lead, and Recently added under it.
internal class SlowSampleFixture {
    val listsAsked = CountDownLatch(1)

    val answerLists = CountDownLatch(1)

    val library: Library = object : Library by SampleLibrary {
        override val atHand = false

        override fun home(): Loaded<List<SampleRow>> {
            listsAsked.countDown()
            answerLists.await(LIST_WAIT_SECONDS, TimeUnit.SECONDS)
            return SampleLibrary.home()
        }
    }

    fun install() = TestOctaveApp.configure(library = { library })
}

private const val LIST_WAIT_SECONDS = 30L

// Every list waits, each time it is asked, until the test says what the server answers; a title's own page answers at
// once.
internal open class AnswersWhenToldFixture {
    @Volatile private var told = CountDownLatch(1)
    @Volatile private var server: ServerCall = examples

    private val filmsLock = Object()
    private var filmsOwed = 0

    private val held = libraryOf { path, query ->
        if (isTitle(path)) return@libraryOf examples.get(path, query)
        told.await(LIST_WAIT_SECONDS, TimeUnit.SECONDS)
        server.get(path, query)
    }

    val library: Library = object : Library by held {
        override fun films(filters: ListFilters): Loaded<List<SampleTitle>> {
            synchronized(filmsLock) { filmsOwed++ }
            return try {
                held.films(filters)
            } finally {
                synchronized(filmsLock) {
                    filmsOwed--
                    if (filmsOwed == 0) filmsLock.notifyAll()
                }
            }
        }
    }

    open fun install() = TestOctaveApp.configure(library = { library })

    fun answer(with: ServerCall = examples) {
        server = with
        told.countDown()
    }

    // Holds the calling thread, so no frame is drawn, until every ask for films has its decoded answer.
    fun awaitFilms() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(LIST_WAIT_SECONDS)
        synchronized(filmsLock) {
            while (filmsOwed > 0) {
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
                check(remainingMs > 0) { "the films never came" }
                filmsLock.wait(remainingMs)
            }
        }
    }

    // The next lists asked for wait again.
    fun holdAgain() {
        told = CountDownLatch(1)
    }
}

// As AnswersWhenToldFixture, holding a sign-in with two profiles, so Octave opens on Who's watching?.
internal class AnswersWhenToldSignedInFixture : AnswersWhenToldFixture() {
    val signIn = ScriptedSignIn(keepsSignIn = true)
    val signIns = SignIns()
    val account = Account(signIns)

    val profileCalls = ScriptedProfiles().apply {
        has(signIns.add(HELD_ACCOUNT, "held-credential", Dns.SYSTEM, HELD_SIGNED_IN_ON), MAYA to "Maya", SAM to "Sam")
    }

    override fun install() = TestOctaveApp.configure(
        library = { library },
        signIn = { signIn },
        signIns = { signIns },
        account = { account },
        profileCalls = { profileCalls },
    )
}

// A server that refuses everything for now.
internal val refusingServer = ServerCall { _, _ -> ServerAnswer.Answer(503, UNAVAILABLE) }
