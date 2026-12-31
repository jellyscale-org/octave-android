import java.security.KeyStore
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
        // Release overrides this (below), so a build type is the dogfood app unless it is release.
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

// Google Play takes a version code once only; app-tv/scripts/build-play-bundle.sh decides it.
val versionCodeGiven = providers.gradleProperty("octaveVersionCode")

// Only release is Octave under its own ID, and only it takes the upload key and the version code given for Google Play.
androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    variant.applicationId.set("cloud.jellyscale.octave")
    android.signingConfigs.findByName("upload")?.let(variant.signingConfig::setConfig)
    versionCodeGiven.orNull?.let { code -> variant.outputs.forEach { it.versionCode.set(code.toInt()) } }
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

// The tests read the shared cases, the pinned contract's example answers, and FFmpeg's build and notice files, so a
// change to any of them must run them again.
tasks.withType<Test>().configureEach {
    // The Robolectric tests are most of the check's time; cap at four forks to match GitHub-hosted runners.
    maxParallelForks = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    inputs.dir(rootDir.resolve("spec/cases")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootDir.resolve("spec/contract")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(rootDir.resolve("player/src/main/cpp/CMakeLists.txt")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(rootDir.resolve("player/src/main/assets/ffmpeg/NOTICE.txt")).withPathSensitivity(PathSensitivity.RELATIVE)
}

// -PtestShard=1/4 runs the second of four slices of the unit-test classes, so runners share them. Known heaviest
// suites are distributed round-robin across shards; all other classes are hashed deterministically by file path.
providers.gradleProperty("testShard").orNull?.let { shard ->
    val (index, count) = shard.split("/").map(String::toInt)
    val heavyIndexByName = listOf(
        "HeldKeyTest",
        "HomeEdgeCaptionTest",
        "HomeSidewaysQuickPressTest",
        "PageTextSizeTest",
        "ServerPicturesTest",
        "HomeShowOnScreenTest",
        "ReducedMotionTest",
        "HomeNavigationTest",
        "ServerPlaybackTest",
        "PlayerTest",
        "HowItPlaysTest",
        "HdrBlackStartTest",
    ).withIndex().associate { (position, name) -> name to position }
    tasks.withType<Test>().configureEach {
        include(
            Spec<FileTreeElement> { element ->
                if (element.isDirectory) return@Spec true
                val className = element.name.removeSuffix(".class").substringBefore('$')
                val heavyIndex = heavyIndexByName[className]
                if (heavyIndex != null) {
                    heavyIndex % count == index
                } else {
                    element.relativePath.pathString.hashCode().mod(count) == index
                }
            },
        )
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
// The dogfood build (README): what the owner's TV runs from main, beside the install from Google Play; release under
// the dogfood ID and name.

// A signing key is named by an environment variable holding the path of a properties file outside every checkout: one
// variable for the upload key to Google Play, which signs release only, and one for the lab's key.

interface LabBuildServices {
    @get:Inject val features: BuildFeatures
}

// Gradle's configuration cache, inside the checkout, would hold the passwords of any signing config it saw.
val configurationCacheOn = objects.newInstance<LabBuildServices>().features.configurationCache.active.get()

/** Null when no key is named. A key that cannot be used fails, naming why, never a value or a path. */
fun readSigning(variable: String): Map<String, String>? {
    fun inCheckout(file: File) =
        generateSequence(file.canonicalFile.parentFile) { it.parentFile }.any { it.resolve(".git").exists() }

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

/** The build would fail on a wrong password or alias too, but in a message that names the key file. */
fun requireKeyOpens(key: Map<String, String>) {
    val store = runCatching {
        KeyStore.getInstance(File(key.getValue("storeFile")), key.getValue("storePassword").toCharArray())
    }.getOrNull()
    requireNotNull(store) { "storePassword does not open storeFile" }
    val alias = key.getValue("keyAlias")
    require(store.isKeyEntry(alias)) { "keyAlias names no key in storeFile" }
    val opened = runCatching { store.getKey(alias, key.getValue("keyPassword").toCharArray()) }
    require(opened.isSuccess) { "keyPassword does not open the key" }
}

val labSigning = runCatching { readSigning("OCTAVE_SIGNING_PROPERTIES") }
val uploadSigning = runCatching {
    readSigning("OCTAVE_UPLOAD_SIGNING_PROPERTIES")?.also { key ->
        requireKeyOpens(key)
        require(versionCodeGiven.isPresent) {
            "no version code is given; build the bundle with app-tv/scripts/build-play-bundle.sh"
        }
    }
}

android {
    fun signingConfigFor(name: String, signing: Result<Map<String, String>?>) = signing.getOrNull()?.let { values ->
        signingConfigs.create(name) {
            storeFile = File(values.getValue("storeFile"))
            storePassword = values.getValue("storePassword")
            keyAlias = values.getValue("keyAlias")
            keyPassword = values.getValue("keyPassword")
        }
    }

    // Given to the release variant alone, above: set on the release build type, the build types made from it would
    // take it too.
    signingConfigFor("upload", uploadSigning)
    val labKey = signingConfigFor("lab", labSigning)
    buildTypes.create("lab") {
        // Only until finalizeDsl below: the lab is not debuggable, so it installs on a physical TV.
        isDebuggable = true
        applicationIdSuffix = ".lab"
        matchingFallbacks += "release"
        signingConfig = labKey
    }
    buildTypes.create("dogfood") {
        initWith(buildTypes.getByName("release"))
        // Only until finalizeDsl below, as the lab.
        isDebuggable = true
        matchingFallbacks += "release"
    }
    // A Baseline Profile generated for release is dogfood's too.
    sourceSets.getByName("dogfood").baselineProfiles.srcDir("src/release/generated/baselineProfiles")
}

// A named key that cannot be used stops its own signing tasks only, even when their output is up to date. With no key
// named the output is unsigned.
fun stopWhenUnusable(signing: Result<*>, what: String, vararg signingTasks: String) {
    val problem = signing.exceptionOrNull()?.message
    tasks.matching { it.name in signingTasks }.configureEach {
        outputs.upToDateWhen { problem == null }
        doFirst { check(problem == null) { "$what: $problem" } }
    }
}

stopWhenUnusable(labSigning, "The lab cannot be signed", "packageLab", "signLabBundle")
stopWhenUnusable(
    uploadSigning, "Release cannot be signed", "packageRelease", "signReleaseBundle", "packageReleaseUniversalApk",
)

// It writes the passwords to a file under build/, for test and feature modules; neither the lab nor release has one.
tasks.matching { it.name == "signingConfigWriterLab" || it.name == "signingConfigWriterRelease" }
    .configureEach { enabled = false }

// The baseline profile plugin derives build types and generate tasks from every build type that is not debuggable
// when its own finalizeDsl runs. This one runs after it, so the plugin never takes these two for ones to measure.
androidComponents.finalizeDsl { dsl ->
    listOf("lab", "dogfood").forEach { dsl.buildTypes.getByName(it).isDebuggable = false }
}
