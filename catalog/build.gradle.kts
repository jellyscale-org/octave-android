plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.octave.catalog"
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
    // The catalog answers in the contract's models, so callers see them.
    api(project(":contract"))
    // A poster's path is resolved against the server's address, given as OkHttp's URL.
    api(libs.okhttp)
    // The title's answer names its own kind, and the catalog reads it to know the shape.
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
