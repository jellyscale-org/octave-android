package dev.octave.tv.baselineprofile

import android.content.ComponentName
import android.content.Intent
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val profile = BaselineProfileRule()

    // The shipped app's own start. A TV app has no plain launcher intent, so the activity is named.
    @Test
    fun startUp() = profile.collect(packageName = APP, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait(Intent().setComponent(ComponentName(APP, "dev.octave.tv.MainActivity")))
    }

    // Lazy rows and focus moves. The harness's own classes are kept out of the profile: release has none of them.
    @Test
    fun browseRows() = profile.collect(
        packageName = APP,
        filterPredicate = { rule -> "dev/octave/tv/harness" !in rule },
    ) {
        pressHome()
        startHarness()
        browse()
    }
}
