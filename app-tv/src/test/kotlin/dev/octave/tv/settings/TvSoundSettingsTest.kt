package dev.octave.tv.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// What opens when a viewer selects a format their TV doesn't report: the TV's settings.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TvSoundSettingsTest {
    private class TvWithPages(private val pages: Set<String>) :
        ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        val opened = mutableListOf<String?>()

        override fun startActivity(intent: Intent) {
            if (intent.action !in pages) throw ActivityNotFoundException()
            opened += intent.action
        }
    }

    // The TV's sound page is never started, even where the TV has one: on a Shield its Settings app crashes as it opens
    // that page, and Android closes Octave with it.
    @Test
    fun opensTheTvSettingsAndNeverItsSoundPage() {
        val tv = TvWithPages(setOf(Settings.ACTION_SOUND_SETTINGS, Settings.ACTION_SETTINGS))
        openTvSoundSettings(tv)
        assertEquals(listOf<String?>(Settings.ACTION_SETTINGS), tv.opened)
    }

    @Test
    fun opensNothingWhereTheTvHasNoSettings() {
        val tv = TvWithPages(emptySet())
        openTvSoundSettings(tv)
        assertEquals(emptyList<String?>(), tv.opened)
    }
}
