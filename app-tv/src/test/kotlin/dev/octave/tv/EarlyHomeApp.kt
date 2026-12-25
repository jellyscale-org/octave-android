package dev.octave.tv

import android.app.Application
import android.graphics.Bitmap
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.LEO
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import dev.octave.tv.accounts.ScriptedProfiles
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.ContractExamples
import dev.octave.tv.library.Library
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import okhttp3.Dns

internal const val RECENT_FILMS = "recent films"
internal const val RECENT_SHOWS = "recent shows"
internal const val CONTINUE_WATCHING_ASK = "continue watching"
internal const val TITLE_ASK = "title "

private const val HELD_SECONDS = 20L
private const val FIRST_LEAD = "The Quiet Coast"
private const val MANY = 8

// Two accounts on two servers, as [TwoAccountsApp]'s, with every request and picture written down, and each server
// answering Continue watching for whichever profile it has selected: "Maya's film", "Sam's film".
internal class EarlyHomeApp : Application(), SignInOwner, LibraryOwner {
    override val signIns = SignIns()
    val first: SignedInServer =
        signIns.add(TwoAccountsApp.FIRST, "first-credential", Dns.SYSTEM, TwoAccountsApp.FIRST_SIGNED_IN_ON)
    val second: SignedInServer =
        signIns.add(TwoAccountsApp.SECOND, "second-credential", Dns.SYSTEM, TwoAccountsApp.SECOND_SIGNED_IN_ON)

    override val profileCalls = ScriptedProfiles().apply {
        has(first, MAYA to "Maya", SAM to "Sam")
        has(second, LEO to "Leo")
    }

    override val signIn = ScriptedSignIn(keepsSignIn = true)
    override val account = Account(signIns)

    // Each request, as "first recent films", in the order the servers had them.
    val asked = CopyOnWriteArrayList<String>()

    // The pictures asked for by the library the app draws from, and by the ones for loading ahead of a choice.
    val drawn = CopyOnWriteArrayList<String>()
    val loadedAhead = CopyOnWriteArrayList<String>()

    // The pictures loaded ahead that have arrived, which wait here while a test holds them.
    val arrivedAhead = CopyOnWriteArrayList<String>()
    @Volatile var holdPictures: CompletableDeferred<Unit>? = null

    @Volatile var nothingToContinue = false

    // More films to carry on with than Home's first row shows at once, each with pictures of its own.
    @Volatile var manyToContinue = false

    // A request waits on its latch; a refusal answers in the server's place, once.
    val held = ConcurrentHashMap<String, CountDownLatch>()
    val refusals = ConcurrentHashMap<String, String>()

    private val examples by lazy { ContractExamples(File("../spec/contract/contract.json").readText()) }

    override val library: Library by lazy {
        CatalogLibrary(
            Catalog { path, query -> answer(signIns.active.value, path, query) },
            posters = pictures(drawn) {},
            accounts = { account ->
                val own = Catalog { path, query -> answer(account, path, query) }
                val ahead = pictures(loadedAhead) { name ->
                    holdPictures?.await()
                    arrivedAhead += name
                }
                CatalogLibrary(own, posters = ahead)
            },
        )
    }

    private fun answer(account: SignedInServer?, path: String, query: Map<String, String>): ServerAnswer {
        if (account == null) return ServerAnswer.Answer(401, NOT_SIGNED_IN_REFUSAL)
        val name = named(path, query)
        asked += "${if (account === first) "first" else "second"} $name"
        held[name]?.await(HELD_SECONDS, TimeUnit.SECONDS)
        refusals.remove(name)?.let { return ServerAnswer.Answer(503, it) }
        if (name != CONTINUE_WATCHING_ASK) return examples.get(path, query)
        if (nothingToContinue) return ServerAnswer.Answer(200, NOTHING_TO_CONTINUE)
        val selected = profileCalls.of(account).first { it.current }.name
        val answer = continuing(path, query)
        return ServerAnswer.Answer(answer.status, answer.body.replace(FIRST_LEAD, "$selected's film"))
    }

    private fun continuing(path: String, query: Map<String, String>): ServerAnswer.Answer {
        if (manyToContinue) return ServerAnswer.Answer(200, manyFilms())
        return examples.get(path, query) as ServerAnswer.Answer
    }

    private fun manyFilms(): String {
        val entries = (0 until MANY).joinToString(",") { number ->
            val name = if (number == 0) FIRST_LEAD else "Film $number"
            """{"film":{"id":"film-$number","label":null,"name":"$name","year":1961,"poster":"poster-$number",""" +
                """"widePicture":{"link":"wide-$number","width":1920,"height":1080,"lettering":false}},""" +
                """"positionMs":1000,"lengthMs":2000}"""
        }
        return """{"entries":[$entries],"next":null}"""
    }

    private fun named(path: String, query: Map<String, String>): String {
        val asked = path.substringAfter("/api/v1/")
        if (asked == "continue-watching") return CONTINUE_WATCHING_ASK
        if (asked.startsWith("titles/")) return TITLE_ASK + asked.substringAfter("titles/")
        return if (query["limit"] == "12") "recent $asked" else "all $asked"
    }

    private fun pictures(into: MutableList<String>, arrive: suspend (String) -> Unit): PictureSource = object : PictureSource {
        override val server = "https://media.example.com/"

        override suspend fun fetch(name: String): Fetched {
            into += name
            arrive(name)
            return Fetched.Bytes(picture)
        }
    }

    private val picture: ByteArray by lazy {
        val bytes = ByteArrayOutputStream()
        Bitmap.createBitmap(2, 3, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, bytes)
        bytes.toByteArray()
    }
}
