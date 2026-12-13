package dev.octave.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.tv.accounts.accountHue
import dev.octave.tv.accounts.signedInOn
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.ContractExamples
import dev.octave.tv.library.Library
import dev.octave.tv.signin.RememberedServer
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.ui.theme.BUTTON_LIFT
import java.io.File
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val CHOOSE = "Choose an account"
private const val ADD_AN_ACCOUNT = "Add an account"
private const val FIRST_CARD = "The Quiet Coast"
private const val SECOND_CARD = "Borrowed Time"

// Two sign-ins on this TV, as a shared TV holds after two approvals: each its own server, each its own library.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TwoAccountsApp::class)
class ChooseAccountTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<TwoAccountsApp>()

    private fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForAnAccountRow()
    }

    // Both sign-ins show as their server's address and the day each was signed in, the first focused, and nothing of
    // either library shows until one is chosen.
    @Test
    fun bothSignInsShowByAddressAndDayWithTheFirstFocused() {
        open()

        compose.onNode(hasText(CHOOSE)).assertIsDisplayed()
        assertEquals("media.example.com, Signed in on December 3", compose.focusedName())
        compose.onNode(hasContentDescription("films.example.net, Signed in on December 9")).assertIsDisplayed()
        compose.onNode(hasContentDescription(ADD_AN_ACCOUNT)).assertIsDisplayed()
        assertFalse(compose.hasWords(FIRST_CARD))
        assertFalse(compose.hasWords(SECOND_CARD))
        assertEquals(0, app.signIn.starts.get())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }

    // The second account's Home shows its library, and only its library.
    @Test
    fun choosingTheSecondShowsOnlyItsLibrary() {
        open()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("films.example.net, Signed in on December 9", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForCard(SECOND_CARD)
        assertFalse(compose.hasWords(FIRST_CARD))
        assertEquals(TwoAccountsApp.SECOND, app.signIns.active.value?.server)
    }

    @Test
    fun choosingTheFirstShowsOnlyItsLibrary() {
        open()

        compose.press(KEYCODE_DPAD_CENTER)


        compose.waitForCard(FIRST_CARD)
        assertFalse(compose.hasWords(SECOND_CARD))
        assertEquals(TwoAccountsApp.FIRST, app.signIns.active.value?.server)
    }

    // Add an account is the last row, and the only way to add one: Home holds no such row.
    @Test
    fun addAnAccountIsLastAndOpensSignIn() {
        open()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals(ADD_AN_ACCOUNT, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)

        // No server is kept in this build, so sign-in asks for one first.
        compose.waitForTheAddress()
        assertFalse(compose.hasWords(ADD_AN_ACCOUNT))
    }

    @Test
    fun noArrowLeavesTheRowsButDown() {
        open()

        listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP).forEach { key ->
            compose.press(key)
            assertEquals("media.example.com, Signed in on December 3", compose.focusedName())
        }
    }

    // A screen reader reads the heading, then each account by its address and the day it was signed in, then Add an
    // account.
    @Test
    fun aScreenReaderReadsTheHeadingThenEachAccountThenAdd() {
        open()

        assertEquals(
            listOf(CHOOSE, "media.example.com, Signed in on December 3", "films.example.net, Signed in on December 9", ADD_AN_ACCOUNT),
            compose.readingOrder().filter { it != "Octave" },
        )
    }

    @Test
    fun backLeavesOctave() {
        open()

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    // The disc's hue comes from the address and the day, and is never red or rose.
    @Test
    fun theDiscsHueIsNeverRedOrRose() {
        listOf("media.example.com", "films.example.net", "192.168.1.20:8096", "a.example").forEach { address ->
            listOf(1_796_288_400_000L, 1_796_806_800_000L, 1_796_893_200_000L).forEach { day ->
                val hue = accountHue(address, day)
                assertTrue("$address on $day: $hue", hue in 60 until 270)
            }
        }
        // The day is part of the hue, so the same server signed in twice tells its two rows apart.
        val days = listOf(1_796_288_400_000L, 1_796_806_800_000L, 1_796_893_200_000L).map { accountHue("media.example.com", it) }
        assertTrue("$days", days.toSet().size > 1)
    }

    // The day is written the viewer's language's way, a day and a month, with no year.
    @Test
    fun theDayIsADayAndAMonth() {
        assertEquals("December 3", signedInOn(1_796_288_400_000L, Locale.US))
        assertEquals("3 December", signedInOn(1_796_288_400_000L, Locale.UK))
    }
}

// With no sign-in held and a server kept, Choose an account holds only Add an account, focused.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = KeptSignInApp::class)
class ChooseAnAccountWithNoSignInTest {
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
        compose.onNode(hasText(CHOOSE)).assertIsDisplayed()
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }
}

// Every sign-in the TV holds: the first account's server answers with the contract's examples, the second's with one
// film of its own, so each Home shows only that account's library.
internal class TwoAccountsApp : Application(), SignInOwner, LibraryOwner {
    override val signIns = SignIns().apply {
        add(FIRST, "first-credential", Dns.SYSTEM, FIRST_SIGNED_IN_ON)
        add(SECOND, "second-credential", Dns.SYSTEM, SECOND_SIGNED_IN_ON)
    }

    override val signIn = ScriptedSignIn(keepsSignIn = true)

    override val library: Library = CatalogLibrary(Catalog { path, query ->
        // Neither server has anything to continue, as the contract's examples leave it out.
        if (path == "/api/v1/continue-watching") return@Catalog ServerAnswer.Answer(200, NOTHING_TO_CONTINUE)
        when (signIns.active.value?.server) {
            FIRST -> examples.get(path, query)
            SECOND -> secondServer(examples).get(path, query)
            else -> ServerAnswer.Answer(401, NOT_SIGNED_IN)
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

private const val NOTHING_TO_CONTINUE = """{"entries":[],"next":null}"""
private const val NOT_SIGNED_IN = """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}"""

private val examples by lazy { ContractExamples(File("../spec/contract/contract.json").readText()) }

// The second account's server: the same answers, with its own film's name.
private fun secondServer(examples: ContractExamples) = object : ServerCall {
    override fun get(path: String, query: Map<String, String>): ServerAnswer {
        val answer = examples.get(path, query)
        if (answer !is ServerAnswer.Answer) return answer
        return ServerAnswer.Answer(answer.status, answer.body.replace(FIRST_CARD, SECOND_CARD))
    }
}
