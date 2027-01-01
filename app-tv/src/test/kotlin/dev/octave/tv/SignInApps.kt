package dev.octave.tv

import dev.octave.session.TvSignIn
import dev.octave.session.ServerCheck
import dev.octave.session.SignInState
import android.app.Application
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.compose.ui.test.performTextReplacement
import dev.octave.session.ServerAddress
import dev.octave.tv.signin.HostLookup
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

// A sign-in the test drives: the server's check answers as set, and each state the test sends reaches whichever
// sign-in is under way. Nothing is sent anywhere.
internal class ScriptedSignIn(override val keepsSignIn: Boolean = false) : TvSignIn {
    @Volatile var answer: ServerCheck = ServerCheck.Ready

    // While it is set, a check waits on it, so Connecting can be read before the answer comes.
    @Volatile var hold: CompletableDeferred<Unit>? = null
    val checks = AtomicInteger()
    val starts = AtomicInteger()
    // Null ends the sign-in under way, as the library's does after a refusal before a code.
    private val states = Channel<SignInState?>(Channel.UNLIMITED)

    override suspend fun check(address: ServerAddress): ServerCheck {
        checks.incrementAndGet()
        hold?.await()
        return answer
    }

    override fun signIn(address: ServerAddress): Flow<SignInState> = flow {
        starts.incrementAndGet()
        for (state in states) emit(state ?: return@flow)
    }

    fun send(state: SignInState) {
        states.trySend(state)
    }

    fun end() {
        states.trySend(null)
    }
}

internal const val FIRST_CODE = "BDFG-HJKL"
internal const val SECOND_CODE = "MPRT-VWXZ"
internal const val APPROVAL_PAGE = "https://watch.example.com/tv"

internal fun waiting(code: String = FIRST_CODE, page: String = APPROVAL_PAGE) =
    SignInState.Waiting(code, System.currentTimeMillis() + 600_000, page)

internal fun busyFor(seconds: Long) = SignInState.Busy(System.currentTimeMillis() + seconds * 1_000)

// Octave opened to sign in first, in a build that can't keep a sign-in.
internal class SignInApp : Application(), SignInOwner {
    override val signIn = ScriptedSignIn()

    override fun onCreate() {
        super.onCreate()
        disableTouchMode()
    }
}

// The same, in a build that keeps the sign-in in the device's protected store.
internal class KeptSignInApp : Application(), SignInOwner {
    override val signIn = ScriptedSignIn(keepsSignIn = true)

    override fun onCreate() {
        super.onCreate()
        disableTouchMode()
    }
}

// The address step shows once Octave has read whether it keeps a server, which is not on the main thread.
internal fun AndroidComposeTestRule<*, MainActivity>.waitForTheAddress() {
    waitUntil(WAIT_MILLIS) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
    waitForIdle()
}

internal fun AndroidComposeTestRule<*, MainActivity>.typeAddress(address: String) {
    waitForTheAddress()
    onNode(hasSetTextAction()).performTextReplacement(address)
}

private const val WAIT_MILLIS = 5_000L

// Opens Octave holding one sign-in with one profile: Home opens for it by itself, on its lead's Play.
internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.openAsTheAccount() {
    openWithRemote(activityRule.scenario)
    waitForLead("The Quiet Coast")
}

// Opens Octave holding a sign-in with more than one profile: Who's watching? asks, its first profile focused, and
// Select opens Home for it.
internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.openAndChooseTheFirstProfile() {
    openWithRemote(activityRule.scenario)
    waitForWhosWatching()
    press(KEYCODE_DPAD_CENTER)
    waitForLead("The Quiet Coast")
}

// The first account's first profile, which takes focus as Who's watching? opens; with more accounts, the first one's
// label follows the name.
internal fun AndroidComposeTestRule<*, MainActivity>.waitForWhosWatching() {
    waitUntil(WAIT_MILLIS) { focusedNameOrNull()?.substringBefore(",") == "Maya" && hasWords("Who’s watching?") }
    waitForIdle()
}

// Whether a profile of this name shows, its account's label after the name.
internal fun AndroidComposeTestRule<*, *>.hasDisc(name: String): Boolean =
    onAllNodes(hasContentDescription("$name, ", substring = true)).fetchSemanticsNodes().isNotEmpty()

// Names resolve to these addresses, written as literals so nothing is looked up.
internal fun namesResolveTo(vararg addresses: String) {
    HostLookup.lookup = { addresses.map { InetAddress.getByName(it) } }
}

internal fun namesDontResolve() {
    HostLookup.lookup = { host -> throw UnknownHostException(host) }
}

internal val systemLookup = HostLookup.lookup

// Some judgements happen off the main thread, which waiting for idle doesn't cover.
internal fun AndroidComposeTestRule<*, MainActivity>.waitForFocusedName(name: String) {
    waitUntil(WAIT_MILLIS) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() && focusedName() == name }
}

internal fun AndroidComposeTestRule<*, MainActivity>.waitForText(text: String) {
    waitUntil(WAIT_MILLIS) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
}
