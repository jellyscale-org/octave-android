package dev.octave.tv

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = TV_1080P)
class LauncherAssetsTest {
    @Test
    fun theLauncherUsesTheBrandBannerAndIcon() {
        val application = RuntimeEnvironment.getApplication().applicationInfo

        assertEquals(R.mipmap.tv_banner, application.banner)
        assertEquals(R.mipmap.ic_launcher, application.icon)
    }
}
