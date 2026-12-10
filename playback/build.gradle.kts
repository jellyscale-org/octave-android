plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.octave.playback"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    testOptions { targetSdk = libs.versions.targetSdk.get().toInt() }
}

// The tests read the pin, so a changed contract must run them again.
tasks.withType<Test>().configureEach {
    inputs.dir(rootDir.resolve("spec/contract")).withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    // A viewing answers in the contract's models and takes the device statement in them.
    api(project(":contract"))
    // The media link is resolved against the signed-in server's address.
    api(project(":session"))
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
