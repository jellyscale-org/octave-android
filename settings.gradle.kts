pluginManagement {
    buildscript {
        repositories {
            google()
            mavenCentral()
        }
        // AGP's bundled R8 predates Kotlin 2.5 metadata.
        dependencies {
            classpath("com.android.tools:r8:9.6.1")
        }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "octave-android"
include(":app-tv")
include(":app-tv:baselineprofile")
include(":catalog")
include(":contract")
include(":design")
include(":playback")
include(":player")
include(":session")
