import com.android.build.api.dsl.ManagedVirtualDevice

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.octave.player"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Both ARM architectures for TVs; x86_64 for emulators.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        }
        release {
            // Release builds ship only ARM architectures.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
    }

    // The bundled sound decoder: see src/main/cpp/CMakeLists.txt.
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }

    testOptions {
        targetSdk = libs.versions.targetSdk.get().toInt()
        // Its own emulator, which has no Dolby or DTS decoder: `./gradlew :player:emulatorDebugAndroidTest`.
        managedDevices {
            allDevices {
                create<ManagedVirtualDevice>("emulator") {
                    device = "Pixel 6"
                    apiLevel = 36
                    systemImageSource = "google_apis_playstore"
                }
            }
        }
    }
}

// The tests read the published subtitle pictures, so a changed contract must run them again.
tasks.withType<Test>().configureEach {
    maxParallelForks = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    inputs.dir(rootDir.resolve("spec/contract")).withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    // The app hands in the client, so its type is part of this library's interface.
    api(libs.okhttp)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    // The bundled sound decoder's base classes and annotations.
    implementation(libs.media3.decoder)
    implementation(libs.androidx.annotation)
    compileOnly(libs.checker.qual)
    // Only its subtitle view.
    implementation(libs.media3.ui)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
