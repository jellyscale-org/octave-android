package dev.octave.tv

import androidx.test.core.app.ApplicationProvider
import dev.octave.session.Answered
import dev.octave.tv.settings.DevicesState
import dev.octave.tv.settings.LanguageRow
import dev.octave.tv.settings.ProfileLanguages
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// What was read is read again quietly. These answers show nothing new when they land, so no screen can be waited on.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = SignOutApp::class)
class SettingsReReadTest {
    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()
    private val signedIn get() = requireNotNull(app.signIns.active.value)

    @After
    fun stop() = app.server.close()

    private suspend fun CoroutineScope.settle() = coroutineContext.job.children.toList().joinAll()

    @Test
    fun aDevicesReadThatFailsAfterOneThatWorkedKeepsTheRows() = runBlocking {
        val devices = DevicesState(this) {}
        devices.bind(signedIn)
        devices.read()
        settle()

        app.jellyscale.deviceListAnswer = { answer(500, """{"action":"retry","reason":"failed"}""") }
        devices.read()
        settle()

        assertEquals(1, devices.rows.size)
        assertFalse(devices.failed)
    }

    // The list on its way may have been asked for long ago: it must not stand in for the one asked for now.
    @Test
    fun aDevicesReadAsksAfreshWhileOneIsStillOnItsWay() = runBlocking {
        val asks = AtomicInteger()
        val release = CountDownLatch(1)
        app.jellyscale.deviceListAnswer = {
            if (asks.getAndIncrement() > 0) {
                answer(200, deviceListJson(emptyList()))
            } else {
                release.await(TIMEOUT, TimeUnit.MILLISECONDS)
                answer(200, deviceListJson(listOf(deviceJson(DEVICE_CHROME_ID, "Chrome"))))
            }
        }
        val devices = DevicesState(this) {}
        devices.bind(signedIn)
        devices.read()
        withTimeout(TIMEOUT) { while (asks.get() == 0) yield() }

        devices.read()
        release.countDown()
        settle()

        assertEquals(emptyList<String>(), devices.rows.map { it.name })
        assertFalse(devices.loading)
    }

    @Test
    fun aLanguagesReadSentBeforeAChoiceDoesNotUndoIt() = runBlocking {
        val languages = ProfileLanguages(signedIn, this, { Answered.Ok(emptyList()) }) { _, _ -> }
        languages.load()
        settle()
        val release = CountDownLatch(1)
        app.jellyscale.languagesAnswer = {
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            answer(200, NO_LANGUAGES_SET)
        }

        languages.load()
        languages.choose(LanguageRow.Audio, "eng", "en")
        release.countDown()
        settle()

        assertEquals("eng", languages.shown?.preferredAudioLanguage)
    }

    // A Play asks for the languages too, and waits with its thread: a read must not need the screen's thread to finish.
    @Test
    fun aLanguagesReadNeverHoldsUpTheOneAPlayAsksFor() = runBlocking {
        val languages = ProfileLanguages(signedIn, this, { Answered.Ok(emptyList()) }) { _, _ -> }
        languages.load()
        yield()
        val play = Executors.newSingleThreadExecutor()

        val asked = play.submit<Any> { runBlocking { signedIn.languagePreferences() } }.get(TIMEOUT, TimeUnit.MILLISECONDS)

        assertTrue(asked is Answered.Ok<*>)
        play.shutdown()
        settle()
    }
}
