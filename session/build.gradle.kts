plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.octave.session"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        // The Android Keystore exists only on a device: connectedDebugAndroidTest runs those tests there.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions { targetSdk = libs.versions.targetSdk.get().toInt() }
}

// The tests read the shared cases and the pin's example answers, so a change to either must run them again.
tasks.withType<Test>().configureEach {
    maxParallelForks = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    inputs.dir(rootDir.resolve("spec/cases")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootDir.resolve("spec/contract")).withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    // The app takes the client from here, so its type is part of this library's interface.
    api(libs.okhttp)
    // Sign-in answers in the contract's models and flows.
    api(project(":contract"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)

    // The test libraries ask for an older version than the one the build already verifies and uses at run time.
    androidTestImplementation(libs.androidx.annotation)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
