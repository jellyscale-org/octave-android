package dev.octave.tv

import android.app.Application
import android.content.Context
import androidx.media3.session.MediaSession
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.contract.DeviceStatement
import dev.octave.playback.CallWait
import dev.octave.playback.Clock
import dev.octave.player.VideoPlayer
import dev.octave.session.SignIns
import dev.octave.session.TvSignIn
import dev.octave.tv.accounts.ProfileCalls
import dev.octave.tv.accounts.ServerProfileCalls
import dev.octave.tv.library.Library
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import dev.octave.tv.settings.KeptSettings
import kotlin.coroutines.CoroutineContext
import okhttp3.OkHttpClient
import org.junit.rules.TestWatcher
import org.junit.runner.Description

// Turns off Robolectric's default touch mode before MainActivity opens, so openWithRemote skips recreating it.
internal fun disableTouchMode() {
    try {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    } catch (_: IllegalStateException) {
        // No instrumentation is registered for plain unit tests without an activity harness.
    }
}

// One configurable test Application shared across Robolectric tests that only need a LibraryOwner.
internal open class TestOctaveApp : Application(), LibraryOwner {
    @Volatile
    private var cachedLibrary: Library? = null

    override fun onCreate() {
        super.onCreate()
        disableTouchMode()
        Pictures.forgetAll()
        KeptColours.forgetAll()
    }

    override val library: Library
        get() = cachedLibrary ?: synchronized(this) {
            cachedLibrary ?: (libraryProvider?.invoke() ?: SampleLibrary).also { cachedLibrary = it }
        }

    companion object {
        @Volatile
        private var libraryProvider: (() -> Library)? = null

        @Volatile
        internal var signInProvider: (() -> TvSignIn)? = null

        @Volatile
        internal var signInsProvider: (() -> SignIns?)? = null

        @Volatile
        internal var accountProvider: (() -> Account?)? = null

        @Volatile
        internal var profileCallsProvider: (() -> ProfileCalls)? = null

        fun configure(
            library: (() -> Library)? = null,
            signIn: (() -> TvSignIn)? = null,
            signIns: (() -> SignIns?)? = null,
            account: (() -> Account?)? = null,
            profileCalls: (() -> ProfileCalls)? = null,
        ) {
            libraryProvider = library
            signInProvider = signIn
            signInsProvider = signIns
            accountProvider = account
            profileCallsProvider = profileCalls
        }

        fun reset() {
            libraryProvider = null
            signInProvider = null
            signInsProvider = null
            accountProvider = null
            profileCallsProvider = null
        }
    }
}

// One configurable test Application shared across Robolectric tests that need both SignInOwner and LibraryOwner.
internal class TestSignInOctaveApp : TestOctaveApp(), SignInOwner {
    @Volatile
    private var cachedSignIn: TvSignIn? = null

    @Volatile
    private var cachedSignIns: SignIns? = null

    @Volatile
    private var signInsLoaded = false

    @Volatile
    private var cachedAccount: Account? = null

    @Volatile
    private var accountLoaded = false

    @Volatile
    private var cachedProfileCalls: ProfileCalls? = null

    override val signIn: TvSignIn
        get() = cachedSignIn ?: synchronized(this) {
            cachedSignIn ?: (signInProvider?.invoke() ?: ScriptedSignIn()).also { cachedSignIn = it }
        }

    override val signIns: SignIns?
        get() = if (signInsLoaded) cachedSignIns else synchronized(this) {
            if (signInsLoaded) cachedSignIns
            else (signInsProvider?.invoke()).also {
                cachedSignIns = it
                signInsLoaded = true
            }
        }

    override val account: Account?
        get() = if (accountLoaded) cachedAccount else synchronized(this) {
            if (accountLoaded) cachedAccount
            else (accountProvider?.invoke()).also {
                cachedAccount = it
                accountLoaded = true
            }
        }

    override val profileCalls: ProfileCalls
        get() = cachedProfileCalls ?: synchronized(this) {
            cachedProfileCalls ?: (profileCallsProvider?.invoke() ?: ServerProfileCalls).also { cachedProfileCalls = it }
        }
}

// Snapshots and restores shared test seams around each test and resets TestOctaveApp providers.
// Wire with @get:Rule(order = 0) before createAndroidComposeRule (order = 1) so setup runs before MainActivity opens.
class OctaveTestRule(private val setup: () -> Unit = {}) : TestWatcher() {
    private lateinit var madeBefore: (Context, OkHttpClient) -> VideoPlayer
    private lateinit var showsHdrBefore: (Context) -> Boolean
    private lateinit var linkContextBefore: CoroutineContext
    private var sessionBefore: MediaSession? = null
    private lateinit var clockBefore: Clock
    private lateinit var callWaitBefore: CallWait
    private lateinit var deviceBefore: (Context) -> DeviceStatement
    private lateinit var failedBefore: FailedPaths
    private lateinit var tvSoundBefore: (Context) -> TvSound
    private lateinit var storeContextBefore: CoroutineContext
    private lateinit var decodeContextBefore: CoroutineContext

    override fun starting(description: Description) {
        madeBefore = Players.make
        showsHdrBefore = Players.showsHdr
        linkContextBefore = Players.linkContext
        sessionBefore = Players.session
        clockBefore = ServerPlaying.clock
        callWaitBefore = ServerPlaying.callWait
        deviceBefore = ServerPlaying.device
        failedBefore = ServerPlaying.failed
        tvSoundBefore = ServerPlaying.tvSound
        storeContextBefore = KeptSettings.storeContext
        decodeContextBefore = Pictures.decodeContext
        TestOctaveApp.reset()
        setup()
    }

    override fun finished(description: Description) {
        Players.make = madeBefore
        Players.showsHdr = showsHdrBefore
        Players.linkContext = linkContextBefore
        Players.session = sessionBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.callWait = callWaitBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.failed = failedBefore
        ServerPlaying.tvSound = tvSoundBefore
        KeptSettings.storeContext = storeContextBefore
        Pictures.decodeContext = decodeContextBefore
        TestOctaveApp.reset()
    }
}
