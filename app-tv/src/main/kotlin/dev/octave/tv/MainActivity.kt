package dev.octave.tv

import dev.octave.session.SignIns
import dev.octave.session.TvSignIn
import dev.octave.tv.signin.keepsAServer
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.octave.playback.PictureLimit
import dev.octave.tv.accounts.ProfileCalls
import dev.octave.tv.accounts.RememberedProfiles
import dev.octave.tv.accounts.ServerProfileCalls
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.home.HeldDirectionKeys
import dev.octave.tv.home.LocalHeldDirectionKeys
import dev.octave.tv.library.Library
import dev.octave.tv.library.LocalPictureMarksProvider
import dev.octave.tv.library.PictureMarks
import dev.octave.tv.settings.LocalSettingsReadsProvider
import dev.octave.tv.settings.SettingsReads
import dev.octave.tv.settings.openingWithKeptChoices
import dev.octave.tv.ui.theme.DeviceOctaveTheme

class MainActivity : ComponentActivity() {
    internal val keyGate = KeyGate()
    internal val heldDirectionKeys = HeldDirectionKeys()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The system keyboard's height reaches the page as an inset, which the sign-in address step lifts clear of;
        // the window must not shrink under the keyboard instead.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val kept: KeptOpening by viewModels()
        val content = ComposeView(this).apply {
            setContent {
                CompositionLocalProvider(
                    LocalKeyGate provides keyGate,
                    LocalHeldDirectionKeys provides heldDirectionKeys,
                    LocalPictureMarksProvider provides kept::pictureMarks,
                    LocalSettingsReadsProvider provides kept::settingsReads,
                ) {
                    DeviceOctaveTheme { Octave(kept.opening) { open().also { kept.opening = it } } }
                }
            }
        }
        setContentView(content)
    }

    override fun onPause() {
        heldDirectionKeys.clear()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) heldDirectionKeys.clear()
        super.onWindowFocusChanged(hasFocus)
    }

    // Presses wait while one screen replaces another (see KeyGate). They are caught here, not in a view: no view
    // gets one while none has focus, as between the focused one's removal and the next focus.
    // Lint reads this as androidx core's library-only override; it is Android's own public Activity method.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        heldDirectionKeys.onAndroidKey(event)
        if (keyGate.holds(event)) return true
        return super.dispatchKeyEvent(event)
    }

    // What the build opens on, unless the application names the library or the sign-in, as the tests' do; with the
    // choices this TV keeps, and straight to the account in use where Settings chose that.
    private suspend fun open(): Opening = openingWithKeptChoices(applicationContext, openAsBuilt())

    private suspend fun openAsBuilt(): Opening {
        val built = buildOpening(applicationContext, intent)
        val library = (application as? LibraryOwner)?.library ?: built.library
        val owner = application as? SignInOwner ?: return built.copy(library = library)
        val profiles = owner.signIns?.let {
            TvProfiles(it, owner.profileCalls, RememberedProfiles.of(applicationContext)).also { loaded ->
                loaded.loadRemembered()
            }
        }
        return Opening(library, owner.signIn, owner.signIns, owner.account, profiles, keepsServer = keepsAServer(this))
    }
}

// What Octave opened on, kept while Android rebuilds the activity, so the rebuilt one opens at once: a press made as
// it is rebuilt then reaches its screen. Also keeps the per-profile picture marks cache and in-flight requests alive
// across activity recreation.
internal class KeptOpening : ViewModel() {
    var opening: Opening? = null
    private var marksKey: Pair<Library, String>? = null
    private var heldMarks: PictureMarks? = null
    private var currentLimit: () -> PictureLimit? = { null }
    private var reads: Pair<String, SettingsReads>? = null

    fun settingsReads(profileKey: String): SettingsReads {
        reads?.let { (key, held) -> if (key == profileKey) return held else held.dispose() }
        return SettingsReads(viewModelScope).also { reads = profileKey to it }
    }

    fun pictureMarks(library: Library, profileKey: String, pictureLimit: () -> PictureLimit?): PictureMarks {
        currentLimit = pictureLimit
        val key = library to profileKey
        val existing = heldMarks
        if (existing != null && marksKey == key) return existing
        return PictureMarks(library, { currentLimit() }, scope = viewModelScope).also {
            marksKey = key
            heldMarks = it
        }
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
