pluginManagement {
    repositories {
        if (!providers.gradleProperty("coreOnly").isPresent) google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("org.jetbrains.kotlin.jvm") version "2.1.21"
        id("org.jetbrains.kotlin.android") version "2.1.21"
        id("com.android.application") version "8.10.1"
    }
}
dependencyResolutionManagement {
    repositories {
        if (!providers.gradleProperty("coreOnly").isPresent) google()
        mavenCentral()
    }
}
rootProject.name = "goal-tracker"
include(":core")
// The Android build tools come from Google's servers. Where those can't be reached (some cloud
// sessions), run with -PcoreOnly to work on the schedule and its tests alone.
if (!providers.gradleProperty("coreOnly").isPresent) include(":app")
