package dev.octave.tv

import android.app.Application
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.ContractExamples
import dev.octave.tv.library.Library
import dev.octave.tv.library.SignedInCall
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.Dns

// Octave as a server would fill it: the Catalog library, asking a server made of the pinned contract's example
// answers, changed where a test needs another answer. Nothing is sent anywhere.

private val examples by lazy { ContractExamples(File("../spec/contract/contract.json").readText()) }

private const val UNAVAILABLE = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""
private const val NOT_FOUND = """{"action":"reload","reason":"title-not-found","service":"jellyscale"}"""

private const val NOTHING_TO_CONTINUE = """{"entries":[],"next":null}"""

// With nothing to continue, Home opens on Recently added, where these tests start.
private fun libraryOf(server: ServerCall): Library = CatalogLibrary(Catalog { path, query ->
    if (path == "/api/v1/continue-watching") ServerAnswer.Answer(200, NOTHING_TO_CONTINUE) else server.get(path, query)
})

private fun isTitle(path: String) = path.startsWith("/api/v1/titles/")

// The contract's films and shows, and what the viewer can carry on with, as its examples give them.
internal class ExamplesApp : Application(), LibraryOwner {
    override val library: Library = CatalogLibrary(Catalog(examples))
}

// The server refuses the lists until the test lets it answer. Counting requests would not do: Robolectric opens
// Octave twice, and the first may ask too.
internal class RefusesListsApp : Application(), LibraryOwner {
    @Volatile var answering = false

    override val library = libraryOf { path, query ->
        if (answering) examples.get(path, query) else ServerAnswer.Answer(503, UNAVAILABLE)
    }
}

// The server holds every list until the test lets it answer, so each screen shows its titles loading.
internal class SlowListsApp : Application(), LibraryOwner {
    val answer = CountDownLatch(1)

    override val library = libraryOf { path, query ->
        if (!isTitle(path)) answer.await(TITLE_WAIT_SECONDS, TimeUnit.SECONDS)
        examples.get(path, query)
    }
}

// The server refuses Shows' whole list, and answers everything else, Recently added's few newest shows included.
internal class RefusesShowsApp : Application(), LibraryOwner {
    override val library = libraryOf { path, query ->
        val wholeList = path.startsWith("/api/v1/shows") && "limit" !in query
        if (wholeList) ServerAnswer.Answer(503, UNAVAILABLE) else examples.get(path, query)
    }
}

// A library with no films and no shows yet.
internal class EmptyApp : Application(), LibraryOwner {
    override val library = libraryOf { path, _ ->
        val body = if (path.startsWith("/api/v1/films")) """{"films":[],"next":null}""" else """{"next":null,"shows":[]}"""
        ServerAnswer.Answer(200, body)
    }
}

// Every title has gone from the server since its list was read.
internal class TitleGoneApp : Application(), LibraryOwner {
    override val library = libraryOf { path, query ->
        if (isTitle(path)) ServerAnswer.Answer(404, NOT_FOUND) else examples.get(path, query)
    }
}

// The film is on the server but can't play yet.
internal class NotReadyApp : Application(), LibraryOwner {
    override val library = libraryOf { path, query ->
        val answer = examples.get(path, query)
        if (!isTitle(path) || answer !is ServerAnswer.Answer) return@libraryOf answer
        ServerAnswer.Answer(answer.status, answer.body.replaceFirst("\"ready\":true", "\"ready\":false"))
    }
}

private const val ASK_OPERATOR = """{"action":"ask-operator","reason":"version-not-served","service":"jellyscale"}"""

// The server refuses the lists, and says only whoever runs it can help.
internal class ListsAskOperatorApp : Application(), LibraryOwner {
    override val library = libraryOf { path, query ->
        if (isTitle(path)) examples.get(path, query) else ServerAnswer.Answer(404, ASK_OPERATOR)
    }
}

// The server refuses every title the same way.
internal class TitleAskOperatorApp : Application(), LibraryOwner {
    override val library = libraryOf { path, query ->
        if (isTitle(path)) ServerAnswer.Answer(404, ASK_OPERATOR) else examples.get(path, query)
    }
}

// The server refuses titles until the test lets it answer.
internal class RefusesTitlesApp : Application(), LibraryOwner {
    @Volatile var answering = false

    override val library = libraryOf { path, query ->
        if (!isTitle(path) || answering) examples.get(path, query) else ServerAnswer.Answer(503, UNAVAILABLE)
    }
}

// A title's answer waits until the test lets it through.
internal class SlowTitleApp : Application(), LibraryOwner {
    // Counted down once the title's request has reached the server. Octave asks from a background thread, which a
    // busy machine may not have started yet when the test's next press arrives.
    val titleAsked = CountDownLatch(1)

    val answerTitle = CountDownLatch(1)

    // Counted down once the title's answer has left the server.
    val titleAnswered = CountDownLatch(1)

    override val library = libraryOf { path, query ->
        if (!isTitle(path)) return@libraryOf examples.get(path, query)
        titleAsked.countDown()
        answerTitle.await(TITLE_WAIT_SECONDS, TimeUnit.SECONDS)
        examples.get(path, query).also { titleAnswered.countDown() }
    }
}

private const val TITLE_WAIT_SECONDS = 10L

// A show on the server with no episode yet.
internal class NoEpisodesApp : Application(), LibraryOwner {
    override val library = libraryOf { path, query ->
        val answer = examples.get(path, query)
        if (!isTitle(path) || answer !is ServerAnswer.Answer) return@libraryOf answer
        ServerAnswer.Answer(answer.status, answer.body.replace(Regex("\"seasons\":\\[.*]"), "\"seasons\":[]"))
    }
}

// The server doesn't know how long the film is.
internal class NoRunningTimeApp : Application(), LibraryOwner {
    override val library = libraryOf { path, query ->
        val answer = examples.get(path, query)
        if (!isTitle(path) || answer !is ServerAnswer.Answer) return@libraryOf answer
        ServerAnswer.Answer(answer.status, answer.body.replace(Regex("\"lengthMs\":\\d+"), "\"lengthMs\":null"))
    }
}

private const val NOT_SIGNED_IN = """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}"""

// Octave signs in first, then shows the server's titles until the test has the server end the TV's sign-in.
internal class SignedOutApp : Application(), SignInOwner, LibraryOwner {
    @Volatile var signedIn = true

    override val signIn = ScriptedSignIn()

    override val library = libraryOf { path, query ->
        if (signedIn) examples.get(path, query) else ServerAnswer.Answer(401, NOT_SIGNED_IN)
    }
}

// Octave signs in, but holds no sign-in to send with its requests, as after Android ended it and brought its screen
// back.
internal class NoSignInHeldApp : Application(), SignInOwner, LibraryOwner {
    override val signIn = ScriptedSignIn()

    override val library = libraryOf(SignedInCall(SignIns()))
}

// Octave opens holding a sign-in, as after a restart in a build that keeps it, with the server's titles.
internal class HeldSignInApp : Application(), SignInOwner, LibraryOwner {
    override val signIn = ScriptedSignIn(keepsSignIn = true)

    override val signIns = SignIns().apply { add(HELD_ACCOUNT, "held-credential", Dns.SYSTEM, HELD_SIGNED_IN_ON) }

    override val library = libraryOf(examples)
}

// The account a test TV holds as it opens, on a server this computer may reach.
internal val HELD_ACCOUNT: ServerAddress =
    (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address

// 3 December 2026, 9:00 UTC: the day the held sign-in was approved.
internal const val HELD_SIGNED_IN_ON = 1_796_298_000_000L

// The server's titles, with nothing to continue.
internal class NothingToContinueApp : Application(), LibraryOwner {
    override val library = libraryOf(examples)
}

private const val CONTINUE_WATCHING = "/api/v1/continue-watching"

// Continue watching is unavailable until the test lets it answer; the lists answer as the examples give them.
internal class ContinueWatchingFailsApp : Application(), LibraryOwner {
    @Volatile var answering = false

    override val library: Library = CatalogLibrary(Catalog { path, query ->
        if (path != CONTINUE_WATCHING || answering) examples.get(path, query) else ServerAnswer.Answer(503, UNAVAILABLE)
    })
}
