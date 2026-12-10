package dev.octave.tv.baselineprofile

import android.content.ComponentName
import android.content.Intent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

internal const val APP = "cloud.jellyscale.octave.dogfood"

// The focus harness stands in for Home until Home exists.
private const val HARNESS = "dev.octave.tv.harness.HarnessActivity"

internal fun MacrobenchmarkScope.startHarness() {
    startActivityAndWait(Intent().setComponent(ComponentName(APP, HARNESS)))
    check(device.wait(Until.hasObject(By.desc("row 0 card 0")), 5_000)) { "the first card never appeared" }
}

// Along the first rows and back to the top bar.
internal fun MacrobenchmarkScope.browse() {
    repeat(4) {
        repeat(8) { device.pressDPadRight() }
        repeat(4) { device.pressDPadLeft() }
        device.pressDPadDown()
    }
    repeat(5) { device.pressDPadUp() }
    device.waitForIdle()
}
