import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "dev.octave.tv"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "cloud.jellyscale.octave.dogfood"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Release only, so debug builds still install on x86 emulators.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
    }

    buildFeatures { compose = true }

    // Robolectric renders with the app's resources.
    testOptions { unitTests.isIncludeAndroidResources = true }

    // The ring reader the Robolectric tests and the focus gate both check the drawn focus ring with.
    sourceSets {
        getByName("test").kotlin.srcDir("src/sharedTest/kotlin")
        getByName("androidTest").kotlin.srcDir("src/sharedTest/kotlin")
    }

    // Coroutines' debugger hook; no debug tooling ships.
    packaging { resources { excludes += "DebugProbesKt.bin" } }
}

// The focus harness: in debug for the focus test, and in the two build types the benchmark module measures.
// Never in release.
val harnessBuildTypes = setOf("debug", "nonMinifiedRelease", "benchmarkRelease")

androidComponents.onVariants { variant ->
    if (variant.buildType !in harnessBuildTypes) return@onVariants
    variant.sources.kotlin?.addStaticSourceDirectory("src/harness/kotlin")
    variant.sources.manifests.addStaticManifestFile("src/harness/AndroidManifest.xml")
}

// Sample features (README) are in debug's own source set; every other build type gets the file that holds none.
androidComponents.onVariants { variant ->
    if (variant.buildType == "debug") return@onVariants
    variant.sources.kotlin?.addStaticSourceDirectory("src/withoutSampleFeatures/kotlin")
}

// The sample, the stand-in sign-in and the sign-in to a development server (README, Signing in) are in debug's own
// source set; every other build type gets the file that signs in to the viewer's own server.
androidComponents.onVariants { variant ->
    if (variant.buildType == "debug") return@onVariants
    variant.sources.kotlin?.addStaticSourceDirectory("src/signsIn/kotlin")
}

// The pinned contract, whose example answers a debug build can show (README, Server titles). Never in release.
androidComponents.onVariants { variant ->
    if (variant.buildType != "debug") return@onVariants
    variant.sources.assets?.addStaticSourceDirectory("../spec/contract")
}

// The tests read the shared cases and the pinned contract's example answers, so a change to either must run them again.
tasks.withType<Test>().configureEach {
    // The Robolectric tests are most of the check's time; a GitHub-hosted runner for a public repository has four cores.
    maxParallelForks = 4
    inputs.dir(rootDir.resolve("spec/cases")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootDir.resolve("spec/contract")).withPathSensitivity(PathSensitivity.RELATIVE)
}

// -PtestShard=1/3 runs the second of three slices of the unit-test classes, so that three runners share them: a class
// is in the slice its file path hashes to.
providers.gradleProperty("testShard").orNull?.let { shard ->
    val (index, count) = shard.split("/").map(String::toInt)
    tasks.withType<Test>().configureEach {
        include(Spec<FileTreeElement> { it.isDirectory || it.relativePath.pathString.hashCode().mod(count) == index })
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(project(":catalog"))
    implementation(project(":design"))
    implementation(project(":playback"))
    implementation(project(":player"))
    implementation(project(":session"))
    implementation(libs.zxing.core)
    implementation(libs.activity.compose)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.datastore.preferences)
    implementation(libs.profileinstaller)
    implementation(libs.exifinterface)
    // The system's playback controls: Google Assistant and media keys.
    implementation(libs.media3.session)
    baselineProfile(project(":app-tv:baselineprofile"))

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}

// The format lab (README): a developer tool with its own build type, source set and application id, never in release.

interface LabBuildServices {
    @get:Inject val features: BuildFeatures
}

// Gradle's configuration cache, inside the checkout, would hold the passwords of any signing config it saw.
val configurationCacheOn = objects.newInstance<LabBuildServices>().features.configurationCache.active.get()

/** Null when no key is named. A key that cannot be used fails, naming why, never a value or a path. */
fun readLabSigning(): Map<String, String>? {
    fun inCheckout(file: File) =
        generateSequence(file.canonicalFile.parentFile) { it.parentFile }.any { it.resolve(".git").exists() }

    val variable = "OCTAVE_SIGNING_PROPERTIES"
    val path = providers.environmentVariable(variable).orNull
    if (path.isNullOrEmpty()) return null
    require(!configurationCacheOn) { "pass --no-configuration-cache, so that the passwords are not stored" }
    val file = File(path)
    require(file.isAbsolute && file.isFile && file.canRead()) { "$variable is not the absolute path of a readable file" }
    require(!inCheckout(file)) { "$variable names a file inside a checkout" }

    val properties = Properties().apply { file.inputStream().use(::load) }
    val values = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
        .associateWith { properties.getProperty(it)?.trim().orEmpty() }
    val missing = values.filterValues { it.isEmpty() }.keys
    require(missing.isEmpty()) { "the properties file has no ${missing.joinToString()}" }

    // Relative to the properties file, unless absolute.
    val store = file.resolveSibling(values.getValue("storeFile"))
    require(store.isFile && store.canRead()) { "storeFile does not exist or cannot be read" }
    require(!inCheckout(store)) { "storeFile is inside a checkout" }
    return values + ("storeFile" to store.path)
}

val labSigning = runCatching { readLabSigning() }

android {
    val labKey = labSigning.getOrNull()?.let { values ->
        signingConfigs.create("lab") {
            storeFile = File(values.getValue("storeFile"))
            storePassword = values.getValue("storePassword")
            keyAlias = values.getValue("keyAlias")
            keyPassword = values.getValue("keyPassword")
        }
    }
    buildTypes.create("lab") {
        // Only until finalizeDsl below: the lab is not debuggable, so it installs on a physical TV.
        isDebuggable = true
        applicationIdSuffix = ".lab"
        matchingFallbacks += "release"
        signingConfig = labKey
    }
}

// A named key that cannot be used stops the lab's signing tasks only, even when their output is up to date.
// With no key named the APK is unsigned.
val labSigningProblem = labSigning.exceptionOrNull()?.message
tasks.matching { it.name == "packageLab" || it.name == "signLabBundle" }.configureEach {
    val problem = labSigningProblem
    outputs.upToDateWhen { problem == null }
    doFirst { check(problem == null) { "The lab cannot be signed: $problem" } }
}

// It writes the passwords to a file under build/, for test and feature modules; the lab has neither.
tasks.matching { it.name == "signingConfigWriterLab" }.configureEach { enabled = false }

// The baseline profile plugin derives build types and generate tasks from every build type that is not debuggable
// when its own finalizeDsl runs. This one runs after it, so the plugin never takes the lab for one to measure.
androidComponents.finalizeDsl { it.buildTypes.getByName("lab").isDebuggable = false }
