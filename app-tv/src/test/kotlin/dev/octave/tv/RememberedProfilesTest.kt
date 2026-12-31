package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.RememberedAccount
import dev.octave.tv.accounts.RememberedProfile
import dev.octave.tv.accounts.RememberedProfiles
import dev.octave.tv.accounts.SAM
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val OPENING_MILLIS = 30_000L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TwoAccountsApp::class)
class RememberedProfilesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<TwoAccountsApp>()

    @Test
    fun rememberedProfilesAreStoredInNoBackupDirAndForgottenOnSignOut() = runBlocking {
        val store = RememberedProfiles.of(app)
        val firstKey = fingerprintOf(app.first)
        val secondKey = fingerprintOf(app.second)
        store.save(firstKey, RememberedAccount("The \u202EReyes\u0007", listOf(RememberedProfile(MAYA, "Maya"))))
        store.save(secondKey, RememberedAccount("The Okafors", listOf(RememberedProfile(SAM, "Sam"))))

        val noBackupFile = File(app.noBackupFilesDir, "remembered_profiles.preferences_pb")
        assertTrue("remembered profiles file must live in noBackupFilesDir", noBackupFile.isFile)
        val playbackFile = File(app.filesDir, "datastore/playback.preferences_pb")
        assertFalse(playbackFile.exists() && playbackFile.readText(Charsets.ISO_8859_1).contains("Maya"))

        val read = store.readAll()
        assertEquals("The Reyes", read[firstKey]?.accountName)
        assertEquals(listOf(RememberedProfile(MAYA, "Maya")), read[firstKey]?.profiles)

        store.forget(firstKey)
        assertNull(store.readAll()[firstKey])
        assertNotNull(store.readAll()[secondKey])

        store.keepOnly(emptySet())
        assertTrue(store.readAll().isEmpty())
    }

    @Test
    fun whosWatchingOpensImmediatelyWithRememberedDiscsAndSelectWorksWhileServerWaits() {
        val store = RememberedProfiles.of(app)
        runBlocking {
            store.save(
                fingerprintOf(app.first),
                RememberedAccount("The Reyes", listOf(RememberedProfile(MAYA, "Maya"), RememberedProfile(SAM, "Sam"))),
            )
            store.save(
                fingerprintOf(app.second),
                RememberedAccount("The Okafors", listOf(RememberedProfile("p3", "Noor"))),
            )
        }
        val hold = CompletableDeferred<Unit>()
        app.profileCalls.list = {
            hold.await()
            null
        }
        app.profileCalls.naming = { awaitCancellation() }

        val scenario = compose.activityRule.scenario
        compose.waitUntil(OPENING_MILLIS) { opened(scenario) }
        scenario.onActivity { ViewModelProvider(it)[KeptOpening::class.java].opening = null }
        compose.openAgain(scenario)

        compose.waitUntil(OPENING_MILLIS) {
            compose.onAllNodes(hasContentDescription("Maya, The Reyes")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasTestTag(LOADING_PICTURE_TAG)).assertCountEquals(0)
        compose.onNode(hasText("The Reyes")).assertExists()
        compose.onNode(hasText("The Okafors")).assertExists()
        assertEquals("Maya, The Reyes", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(OPENING_MILLIS) { app.profileCalls.asked.any { it.startsWith("select") } }
        hold.complete(Unit)
    }

    @Test
    fun rememberedDiscsStayWhenServerFailsAndUpdateWhenServerDiffers() = runBlocking {
        val store = RememberedProfiles.of(app)
        val key = fingerprintOf(app.first)
        store.save(key, RememberedAccount("The Reyes", listOf(RememberedProfile(MAYA, "Maya"))))
        val profiles = TvProfiles(app.signIns, app.profileCalls, store)
        profiles.loadRemembered()

        app.profileCalls.list = { Answered.NoAnswer }
        profiles.refresh(app.first)
        val afterFail = profiles.profilesOf(app.first) as dev.octave.tv.accounts.AccountProfiles.Ready
        assertEquals(listOf("Maya"), afterFail.profiles.map { it.name })

        app.profileCalls.list = {
            Answered.Ok(listOf(Profile(current = false, id = MAYA, name = "Maya"), Profile(current = true, id = SAM, name = "Sam")))
        }
        profiles.refresh(app.first)
        val afterRefresh = profiles.profilesOf(app.first) as dev.octave.tv.accounts.AccountProfiles.Ready
        assertEquals(listOf("Maya", "Sam"), afterRefresh.profiles.map { it.name })
        assertEquals(listOf(MAYA, SAM), store.readAll()[key]?.profiles?.map { it.id })

        profiles.signedOut(app.first, notice = false)
        // Wait for the background forget write to land.
        val deadline = System.currentTimeMillis() + 5_000L
        while (store.readAll().containsKey(key) && System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(10)
        }
        assertNull(store.readAll()[key])
    }
}
