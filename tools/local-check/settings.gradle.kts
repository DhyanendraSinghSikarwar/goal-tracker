// Compiles the app and runs its tests without Google's Android build tools, for places that can't
// reach dl.google.com. It checks the code and draws the screens. It can't make an APK: GitHub does that.
pluginManagement {
    repositories { mavenCentral(); gradlePluginPortal() }
    plugins { id("org.jetbrains.kotlin.jvm") version "2.1.21" }
}
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "local-check"

// The real build has core as a module of its own. The compiler is stricter across modules, so it is one here too.
include("core")
project(":core").projectDir = file("../../core")
