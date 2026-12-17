pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The voice library (livekit-android) takes its audio-routing helper from JitPack, a fork of Twilio's AudioSwitch pinned
        // by commit. Nothing else comes from there: the group is the only one this repository may serve.
        maven("https://jitpack.io") { content { includeGroup("com.github.davidliu") } }
    }
}

rootProject.name = "antresol-android"

include(":core", ":ui-common", ":tv", ":mobile")
// Baseline Profile generators and Macrobenchmarks of the two apps (run on an emulator, see NOTES.md).
include(":mobile-baselineprofile", ":tv-baselineprofile")
