package dev.octave.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.LEO
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import dev.octave.tv.accounts.ScriptedProfiles
import dev.octave.tv.accounts.discHue
import dev.octave.tv.accounts.signedInOn
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Library
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.fingerprintOf
import dev.octave.tv.signin.RememberedServer
import dev.octave.tv.ui.theme.BUTTON_LIFT
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal const val WHOS_WATCHING = "Who’s watching?"
internal const val ADD_A_PROFILE = "Add a profile"
private const val ADD_AN_ACCOUNT = "Add an account"
private const val FIRST_LEAD = "The Quiet Coast"
private const val SECOND_LEAD = "Borrowed Time"
private const val FIRST_LABEL = "media.example.com · signed in on December 3"
private const val SECOND_LABEL = "films.example.net · signed in on December 9"

// Who's watching? on a TV two approvals share: Maya and Sam on the first account's server, Leo on the second's.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TwoAccountsApp::class)
class WhosWatchingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<TwoAccountsApp>()

    private fun open() {
        compose.openAfterItsProcessEnded(compose.activityRule.scenario)
        compose.waitForWhosWatching()
    }

    // Every profile of both accounts shows, a row to an account, the first focused, and nothing of either library until
    // one is chosen.
    @Test
    fun everyProfileShowsUnderItsAccountWithTheFirstFocused() {
        open()

        compose.onNode(hasText(WHOS_WATCHING)).assertIsDisplayed()
        assertEquals("Maya, $FIRST_LABEL", compose.focusedName())
        compose.onNode(hasContentDescription("Sam, $FIRST_LABEL")).assertIsDisplayed()
        compose.onNode(hasContentDescription("Leo, $SECOND_LABEL")).assertIsDisplayed()
        compose.onNode(hasText(ADD_AN_ACCOUNT)).assertIsDisplayed()
        assertFalse(compose.hasWords(FIRST_LEAD))
        assertFalse(compose.hasWords(SECOND_LEAD))
        assertEquals(emptyList<String>(), app.profileCalls.asked.filter { it.startsWith("select") })
    }

    @Test
    fun theSecondAccountsProfileOpensItsLibraryAlone() {
        open()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Leo, $SECOND_LABEL", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForLead(SECOND_LEAD)
        assertFalse(compose.hasWords(FIRST_LEAD))
        assertEquals(TwoAccountsApp.SECOND, app.signIns.active.value?.server)
        assertEquals("select $LEO", app.profileCalls.asked.last { it.startsWith("select") })
    }

    @Test
    fun theFirstAccountsOtherProfileOpensItsLibraryAlone() {
        open()
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForLead(FIRST_LEAD)
        assertFalse(compose.hasWords(SECOND_LEAD))
        assertEquals(SAM, app.profileCalls.selected(app.first))
    }

    @Test
    fun addAnAccountComesLastAndOpensSignIn() {
        open()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals(ADD_AN_ACCOUNT, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(ADD_AN_ACCOUNT, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)

        // No server is kept in this build, so sign-in asks for one first.
        compose.waitForTheAddress()
        assertFalse(compose.hasWords(ADD_AN_ACCOUNT))
    }

    // Left and Right stay in an account's row, even where the next account's profiles reach further out.
    @Test
    fun leftAndRightStayInTheRow() {
        open()

        listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP).forEach { key ->
            compose.press(key)
            assertEquals("Maya, $FIRST_LABEL", compose.focusedName())
        }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertEquals("Sam, $FIRST_LABEL", compose.focusedName())
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertTrue(compose.focusedName().endsWith(FIRST_LABEL))
    }

    @Test
    fun aScreenReaderReadsTheHeadingThenEachAccountsProfilesThenTheTwoAdds() {
        open()

        assertEquals(
            listOf(
                WHOS_WATCHING,
                FIRST_LABEL, "Maya, $FIRST_LABEL", "Sam, $FIRST_LABEL",
                SECOND_LABEL, "Leo, $SECOND_LABEL", ADD_A_PROFILE,
                ADD_AN_ACCOUNT,
            ),
            compose.readingOrder().filter { it != "Octave" },
        )
    }

    @Test
    fun backLeavesOctave() {
        open()

        compose.press(KEYCODE_BACK)

        assertTrue(compose.activity.isFinishing)
    }

    // The profile opened last on this TV has focus the next time, wherever it is.
    @Test
    fun theProfileOpenedLastHasFocusTheNextTime() {
        open()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead(FIRST_LEAD)
        // The choice is written off the main thread, and only what is written outlasts the process.
        val sams = fingerprintOf(app.first, SAM)
        compose.waitUntil(TIMEOUT) { runBlocking { KeptSettings.of(app).choices.first() }.lastProfile == sams }

        compose.openAfterItsProcessEnded(compose.activityRule.scenario)

        compose.waitForFocusedName("Sam, $FIRST_LABEL")
    }

    // An account's own name is all its label needs; one without keeps its address and day.
    @Test
    fun anAccountsNameIsItsLabel() {
        app.profileCalls.named(app.first, "Beach house")
        open()

        compose.waitForFocusedName("Maya, Beach house")
        compose.onNode(hasText("Beach house")).assertIsDisplayed()
        compose.onNode(hasText(SECOND_LABEL)).assertIsDisplayed()
    }

    @Test
    fun accountsOfOneNameAreToldApartByTheirDay() {
        listOf(app.first, app.second).forEach { app.profileCalls.named(it, "Family") }
        open()

        compose.waitForFocusedName("Maya, Family · signed in on December 3")
        compose.onNode(hasContentDescription("Leo, Family · signed in on December 9")).assertIsDisplayed()
    }

    // A name too long for its line gives way, never the day that tells the two accounts apart.
    @Test
    fun theDayShowsWholeAfterALongName() {
        val name = List(6) { "Featherstonehaugh-Konstantinopoulou" }.joinToString(" ")
        listOf(app.first, app.second).forEach { app.profileCalls.named(it, name) }
        listOf(1f, 2f).forEach { textSize ->
            RuntimeEnvironment.setFontScale(textSize)
            open()
            compose.waitForFocusedName("Maya, $name · signed in on December 3")
            listOf("December 3", "December 9").forEach { day -> assertShowsWhole(" · signed in on $day") }
        }
    }

    private fun assertShowsWhole(words: String) {
        val drawn = mutableListOf<TextLayoutResult>()
        val node = compose.onNode(hasText(words), useUnmergedTree = true).assertIsDisplayed()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(drawn) }
        assertFalse(words, drawn.single().hasVisualOverflow || drawn.single().isLineEllipsized(0))
    }

    @Test
    fun aProfileWithNoNameGoesByItsAccounts() {
        app.profileCalls.named(app.second, "Beach house")
        app.profileCalls.has(app.second, LEO to "")
        open()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.waitForFocusedName("Beach house")
    }

    // The day is written the viewer's language's way, a day and a month, with no year.
    @Test
    fun theDayIsADayAndAMonth() {
        assertEquals("December 3", signedInOn(1_796_288_400_000L, Locale.US))
        assertEquals("3 December", signedInOn(1_796_288_400_000L, Locale.UK))
    }

    // A disc keeps its hue wherever its profile shows, and is never the red of an error or the rose of focus.
    @Test
    fun aDiscsHueIsNeverRedOrRose() {
        val ids = List(500) { UUID(it.toLong(), it.toLong() * 31).toString() } + listOf(MAYA, SAM, LEO)
        ids.forEach { id -> assertTrue("$id: ${discHue(id)}", discHue(id) in 60..269) }
        assertTrue(ids.map(::discHue).toSet().size > 100)
    }
}

// Who's watching? with one account: no label, as there is nothing to tell apart.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestSignInOctaveApp::class)
class WhosWatchingOneAccountTest {
    private val app = HeldSignInFixture()
    private val answered = CompletableDeferred<Unit>()

    // The server answers only once the test has pressed: an only profile would otherwise open Home by itself.
    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        app.profileCalls.list = { answered.await(); null }
        app.install()
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun open() {
        compose.openAfterItsProcessEnded(compose.activityRule.scenario)
        // Up, which leaves focus on the first profile.
        compose.press(KEYCODE_DPAD_UP)
        answered.complete(Unit)
    }

    @Test
    fun oneProfileIsOneDiscThatOneSelectOpens() {
        open()
        compose.waitForFocusedName("Maya")
        assertEquals(
            listOf(WHOS_WATCHING, "Maya", ADD_A_PROFILE, ADD_AN_ACCOUNT),
            compose.readingOrder().filter { it != "Octave" },
        )

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForLead(FIRST_LEAD)
        compose.waitForFocus("Play")
    }

    // Far more profiles than fit: each is reached with Right, whole on the screen, with Add a profile after the last.
    @Test
    fun everyOneOfManyProfilesIsReachedWhole() {
        val many = List(30) { index -> UUID(0, index.toLong()).toString() to "Profile ${index + 1}" }
        app.profileCalls.has(app.signIns.signedIn.value.single(), *many.toTypedArray())
        open()

        compose.waitForFocusedName("Profile 1")
        many.forEach { (_, name) ->
            assertEquals(name, compose.focusedName())
            val bounds = compose.focusedBounds()
            assertTrue("$name: $bounds", bounds.left >= 0 && bounds.right <= compose.screen().width)
            compose.press(KEYCODE_DPAD_RIGHT)
        }
        assertEquals(ADD_A_PROFILE, compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ADD_A_PROFILE, compose.focusedName())
    }

    @Test
    fun aLongNameIsReadWhole() {
        val name = "Maximiliana Konstantinopoulou-Featherstonehaugh the Younger of Upper Harbour"
        app.profileCalls.has(app.signIns.signedIn.value.single(), MAYA to name, SAM to "Sam")
        open()

        compose.waitForFocusedName(name)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Sam", compose.focusedName())
    }

    @Test
    fun everyControlIsReachedAtTwiceTheTextSize() {
        RuntimeEnvironment.setFontScale(2f)
        open()

        compose.waitForFocusedName("Maya")
        compose.assertFocusedInsideTheSafeArea("Maya")
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(ADD_AN_ACCOUNT, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(ADD_AN_ACCOUNT)
    }
}

// With no sign-in held and a server kept, Who's watching? holds only Add an account, focused.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = KeptSignInApp::class)
class WhosWatchingWithNoSignInTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun onlyAddAnAccountShowsAndTakesFocus() {
        runBlocking {
            val address = (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address
            RememberedServer.of(ApplicationProvider.getApplicationContext()).keep(address)
        }
        compose.openWithRemote(compose.activityRule.scenario)

        compose.waitForFocus(ADD_AN_ACCOUNT)
        compose.onNode(hasText(WHOS_WATCHING)).assertIsDisplayed()
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }
}

// Two sign-ins, each to its own server: the first answers with the contract's examples, the second with one film of its
// own, so each Home shows only that account's library.
internal open class TwoAccountsApp : Application(), SignInOwner, LibraryOwner {
    override val signIns = SignIns()
    val first: SignedInServer = signIns.add(FIRST, "first-credential", Dns.SYSTEM, FIRST_SIGNED_IN_ON)
    val second: SignedInServer = signIns.add(SECOND, "second-credential", Dns.SYSTEM, SECOND_SIGNED_IN_ON)

    override val profileCalls = ScriptedProfiles().apply {
        has(first, MAYA to "Maya", SAM to "Sam")
        has(second, LEO to "Leo")
    }

    override val signIn = ScriptedSignIn(keepsSignIn = true)
    override val account = Account(signIns)

    override val library: Library = CatalogLibrary(Catalog { path, query ->
        when (signIns.active.value?.server) {
            FIRST -> examples.get(path, query)
            SECOND -> secondServer(examples).get(path, query)
            else -> ServerAnswer.Answer(401, NOT_SIGNED_IN_REFUSAL)
        }
    })

    companion object {
        val FIRST: ServerAddress = (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address
        val SECOND: ServerAddress = (ServerAddress.parse("https://films.example.net") as ParsedAddress.Ready).address

        // 3 and 9 December 2026, 09:00 UTC.
        const val FIRST_SIGNED_IN_ON = 1_796_288_400_000L
        const val SECOND_SIGNED_IN_ON = 1_796_806_800_000L
    }
}

// The second account's server: the same answers, with its own film's name.
private fun secondServer(examples: ServerCall) = object : ServerCall {
    override fun get(path: String, query: Map<String, String>): ServerAnswer {
        val answer = examples.get(path, query)
        if (answer !is ServerAnswer.Answer) return answer
        return ServerAnswer.Answer(answer.status, answer.body.replace(FIRST_LEAD, SECOND_LEAD))
    }
}
