package dev.octave.tv

import dev.octave.session.SignIns
import dev.octave.session.TvSignIn
import dev.octave.tv.signin.keepsAServer
import android.content.Context
import android.os.Bundle
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.ViewModel
import dev.octave.tv.accounts.ProfileCalls
import dev.octave.tv.accounts.ServerProfileCalls
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.library.Library
import dev.octave.tv.settings.openingWithKeptChoices
import dev.octave.tv.ui.theme.DeviceOctaveTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The system keyboard's height reaches the page as an inset, which the sign-in address step lifts clear of;
        // the window must not shrink under the keyboard instead.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val keyGate = KeyGate()
        val kept: KeptOpening by viewModels()
        val content = ComposeView(this).apply {
            setContent {
                CompositionLocalProvider(LocalKeyGate provides keyGate) {
                    DeviceOctaveTheme { Octave(kept.opening) { open().also { kept.opening = it } } }
                }
            }
        }
        setContentView(KeyGateLayout(this).apply {
            gate = keyGate
            addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
    }

    // What the build opens on, unless the application names the library or the sign-in, as the tests' do; with the
    // choices this TV keeps, and straight to the account in use where Settings chose that.
    private suspend fun open(): Opening = openingWithKeptChoices(applicationContext, openAsBuilt())

    private suspend fun openAsBuilt(): Opening {
        val built = buildOpening(applicationContext, intent)
        val library = (application as? LibraryOwner)?.library ?: built.library
        val owner = application as? SignInOwner ?: return built.copy(library = library)
        val profiles = owner.signIns?.let { TvProfiles(it, owner.profileCalls) }
        return Opening(library, owner.signIn, owner.signIns, owner.account, profiles, keepsServer = keepsAServer(this))
    }
}

// What Octave opened on, kept while Android rebuilds the activity, so the rebuilt one opens at once: a press made as
// it is rebuilt then reaches its screen.
internal class KeptOpening : ViewModel() {
    var opening: Opening? = null
}

// The activity's content. Every key press passes the gate on its way in: presses wait while one screen replaces
// another (see KeyGate).
internal class KeyGateLayout @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) :
    FrameLayout(context, attributes) {
    var gate: KeyGate? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (gate?.holds(event) == true) return true
        return super.dispatchKeyEvent(event)
    }
}

// An application that names the library, as the tests' does. Otherwise the build chooses (BuildOpening).
internal interface LibraryOwner {
    val library: Library
}

// An application that names the sign-in, as the tests' does. Otherwise the build chooses (BuildOpening).
internal interface SignInOwner {
    val signIn: TvSignIn

    // The sign-ins this application holds, for Who's watching?; none when it holds nothing.
    val signIns: SignIns? get() = null

    // The account Settings can sign out; none where the tests' sign-in holds nothing to end.
    val account: Account? get() = null

    // What is asked of each account's server about its profiles.
    val profileCalls: ProfileCalls get() = ServerProfileCalls
}
