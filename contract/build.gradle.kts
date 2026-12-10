plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.octave.contract"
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

// The tests read the pin and the shared cases, so a change must run them again.
tasks.withType<Test>().configureEach {
    inputs.dir(rootDir.resolve("spec/contract")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootDir.resolve("spec/cases")).withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
