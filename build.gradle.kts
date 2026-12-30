buildscript {
    dependencies {
        // AGP's built-in Kotlin is older than ours; this raises it.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
}

// The CI cache restores the build cache, and a green run must have run its tests, so no test task is replayed from it in CI.
if (providers.environmentVariable("CI").isPresent) {
    allprojects {
        tasks.withType<Test>().configureEach {
            outputs.doNotCacheIf("a green run must have run its tests") { true }
        }
    }
}
