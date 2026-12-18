package dev.octave.tv.settings

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// What opens when a viewer selects a format their TV doesn't report: the TV's sound settings, or where it has no page
// for them or the page can't be loaded, its settings.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TvSoundSettingsTest {
    private class TvWithPages(private val pages: Set<String>) :
        ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        val opened = mutableListOf<String?>()

        // The Settings app's code is the test's own, so a class the app doesn't have is one that can't be loaded.
        override fun createPackageContext(packageName: String, flags: Int): Context =
            object : ContextWrapper(this) {
                override fun getClassLoader(): ClassLoader = this@TvWithPages.javaClass.classLoader!!
            }

        override fun startActivity(intent: Intent) {
            if (intent.action !in pages) throw ActivityNotFoundException()
            opened += intent.action
        }
    }

    // A TV whose Settings app answers each page with an activity: one the TV can load, or a class missing from the app,
    // as on a Shield whose sound page crashes Settings as it starts, and Android closes the activity beneath it.
    private fun settingsAppAnswering(pages: Map<String, Boolean>): TvWithPages {
        val tv = TvWithPages(pages.keys)
        val packages = shadowOf(tv.packageManager)
        pages.forEach { (action, loads) ->
            val className = if (loads) MainActivity::class.java.name else "com.tv.settings.$action"
            val page = ComponentName("com.tv.settings", className)
            packages.addActivityIfNotPresent(page)
            packages.addIntentFilterForActivity(page, IntentFilter(action).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        }
        return tv
    }

    @Test
    fun opensTheTvSettingsWhereTheSoundPageCannotBeLoaded() {
        val tv = settingsAppAnswering(mapOf(Settings.ACTION_SOUND_SETTINGS to false, Settings.ACTION_SETTINGS to true))
        openTvSoundSettings(tv)
        assertEquals(listOf<String?>(Settings.ACTION_SETTINGS), tv.opened)
    }

    @Test
    fun opensNothingWhereNoPageCanBeLoaded() {
        val tv = settingsAppAnswering(mapOf(Settings.ACTION_SOUND_SETTINGS to false, Settings.ACTION_SETTINGS to false))
        openTvSoundSettings(tv)
        assertEquals(emptyList<String?>(), tv.opened)
    }

    @Test
    fun opensTheTvSoundSettingsWhereItsPageCanBeLoaded() {
        val tv = settingsAppAnswering(mapOf(Settings.ACTION_SOUND_SETTINGS to true, Settings.ACTION_SETTINGS to true))
        openTvSoundSettings(tv)
        assertEquals(listOf<String?>(Settings.ACTION_SOUND_SETTINGS), tv.opened)
    }

    @Test
    fun opensTheTvSoundSettings() {
        val tv = TvWithPages(setOf(Settings.ACTION_SOUND_SETTINGS, Settings.ACTION_SETTINGS))
        openTvSoundSettings(tv)
        assertEquals(listOf<String?>(Settings.ACTION_SOUND_SETTINGS), tv.opened)
    }

    @Test
    fun opensTheTvSettingsWhereItHasNoSoundPage() {
        val tv = TvWithPages(setOf(Settings.ACTION_SETTINGS))
        openTvSoundSettings(tv)
        assertEquals(listOf<String?>(Settings.ACTION_SETTINGS), tv.opened)
    }

    @Test
    fun opensNothingWhereTheTvHasNeither() {
        val tv = TvWithPages(emptySet())
        openTvSoundSettings(tv)
        assertEquals(emptyList<String?>(), tv.opened)
    }
}
