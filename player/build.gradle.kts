import com.android.build.api.dsl.ManagedVirtualDevice
import java.io.File
import java.util.Locale
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.library)
}

abstract class BuildOctaveDoviTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustDir: DirectoryProperty

    @get:Input
    abstract val ndkDir: Property<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Input
    abstract val abis: ListProperty<String>

    @get:OutputDirectory
    abstract val outputJniLibsDir: DirectoryProperty

    @get:OutputDirectory
    abstract val cargoTargetDir: DirectoryProperty

    @TaskAction
    fun build() {
        val manifest = rustDir.file("Cargo.toml").get().asFile.absolutePath
        val targetDir = cargoTargetDir.get().asFile.absolutePath
        val osName = System.getProperty("os.name").lowercase(Locale.ROOT)
        val hostTag = when {
            "mac" in osName || "darwin" in osName -> "darwin-x86_64"
            "win" in osName -> "windows-x86_64"
            else -> "linux-x86_64"
        }
        val toolchainBin = File("${ndkDir.get()}/toolchains/llvm/prebuilt/$hostTag/bin")
        val api = minSdk.get()
        val abiMap = mapOf(
            "arm64-v8a" to ("aarch64-linux-android" to "aarch64-linux-android$api-clang"),
            "armeabi-v7a" to ("armv7-linux-androideabi" to "armv7a-linux-androideabi$api-clang"),
            "x86_64" to ("x86_64-linux-android" to "x86_64-linux-android$api-clang"),
        )
        val outRoot = outputJniLibsDir.get().asFile
        outRoot.deleteRecursively()
        outRoot.mkdirs()
        for (abi in abis.get()) {
            val (triple, clangName) = abiMap[abi] ?: error("Unsupported ABI for octave_dovi: $abi")
            val envKey = "CARGO_TARGET_${triple.uppercase(Locale.ROOT).replace('-', '_')}_LINKER"
            val linker = toolchainBin.resolve(clangName).absolutePath
            execOperations.exec {
                commandLine(
                    "cargo", "build", "--release", "--locked",
                    "--manifest-path", manifest,
                    "--target-dir", targetDir,
                    "--target", triple,
                )
                environment(envKey, linker)
                environment("RUSTFLAGS", "-C link-arg=-Wl,-z,max-page-size=16384")
            }
            val built = File("$targetDir/$triple/release/liboctave_dovi.so")
            val dest = outRoot.resolve("$abi/liboctave_dovi.so")
            dest.parentFile.mkdirs()
            built.copyTo(dest, overwrite = true)
        }
    }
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

androidComponents.onVariants { variant ->
    val variantCap = variant.name.replaceFirstChar { it.uppercase(Locale.ROOT) }
    val variantAbis = if (variant.buildType == "release") {
        listOf("arm64-v8a", "armeabi-v7a")
    } else {
        listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }
    val buildOctaveDovi = tasks.register<BuildOctaveDoviTask>("buildOctaveDovi$variantCap") {
        rustDir.set(layout.projectDirectory.dir("src/main/rust/octave_dovi"))
        ndkDir.set(androidComponents.sdkComponents.ndkDirectory.map { it.asFile.absolutePath })
        minSdk.set(libs.versions.minSdk.map(String::toInt))
        abis.set(variantAbis)
        outputJniLibsDir.set(layout.buildDirectory.dir("generated/octaveDoviJniLibs/${variant.name}"))
        cargoTargetDir.set(layout.buildDirectory.dir("rust-target/octave_dovi_${variant.name}"))
    }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(buildOctaveDovi, BuildOctaveDoviTask::outputJniLibsDir)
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
